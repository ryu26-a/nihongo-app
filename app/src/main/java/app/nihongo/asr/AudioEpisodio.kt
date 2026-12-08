package app.nihongo.asr

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import app.nihongo.core.Ricampionatore
import app.nihongo.core.SubtitlePick
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

/**
 * L'audio di un episodio come lo vuole il modello: la traccia giapponese (o la prima), mono, 16 kHz,
 * float a 32 bit in ordine nativo, scritta in un file (un episodio di 24 minuti sono circa 90 MB).
 */
object AudioEpisodio {
    const val HZ = 16000
    /** Finestre di energia per scegliere dove tagliare i pezzi: 100 ms. */
    const val FINESTRA = HZ / 10

    class Esito(
        val campioni: Long,
        /** Energia (valore efficace) di ogni 100 ms. */
        val energie: FloatArray,
        /** Per i registri: "audio/mp4a-latm 48000 Hz 2 canali, jpn". */
        val descrizione: String,
    )

    /** [avanza] riceve 0..1 e restituisce false per fermare tutto (CancellationException). */
    fun decodifica(ctx: Context, uri: Uri, durataMs: Long, out: File, avanza: (Float) -> Boolean): Esito {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            val traccia = scegliTraccia(ex) ?: throw IOException("nel file non c'è una traccia audio")
            ex.selectTrack(traccia)
            val formato = ex.getTrackFormat(traccia)
            val mime = formato.getString(MediaFormat.KEY_MIME) ?: throw IOException("traccia audio senza formato")
            val lingua = if (formato.containsKey(MediaFormat.KEY_LANGUAGE)) formato.getString(MediaFormat.KEY_LANGUAGE) ?: "" else ""
            val durataUs = when {
                formato.containsKey(MediaFormat.KEY_DURATION) && formato.getLong(MediaFormat.KEY_DURATION) > 0 -> formato.getLong(MediaFormat.KEY_DURATION)
                else -> durataMs * 1000
            }
            val codec = try {
                MediaCodec.createDecoderByType(mime)
            } catch (e: Exception) {
                throw IOException("questo telefono non sa decodificare l'audio $mime", e)
            }
            try {
                try {
                    codec.configure(formato, null, null, 0)
                } catch (e: Exception) {
                    throw IOException("questo telefono non sa decodificare l'audio $mime (${e.message})", e)
                }
                codec.start()
                val esito = ciclo(ex, codec, formato, durataUs, out, avanza)
                val hz = if (formato.containsKey(MediaFormat.KEY_SAMPLE_RATE)) formato.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0
                val canali = if (formato.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) formato.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 0
                return Esito(esito.first, esito.second, "$mime $hz Hz $canali canali${if (lingua.isNotBlank()) ", $lingua" else ""}")
            } finally {
                try {
                    codec.stop()
                } catch (e: Exception) {
                    // gia' fermo
                }
                codec.release()
            }
        } finally {
            ex.release()
        }
    }

    private fun scegliTraccia(ex: MediaExtractor): Int? {
        var prima: Int? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (!mime.startsWith("audio/")) continue
            if (prima == null) prima = i
            val lingua = if (f.containsKey(MediaFormat.KEY_LANGUAGE)) f.getString(MediaFormat.KEY_LANGUAGE) ?: "" else ""
            if (SubtitlePick.labelledJapanese(lingua, "")) return i
        }
        return prima
    }

    private fun ciclo(
        ex: MediaExtractor, codec: MediaCodec, formato: MediaFormat, durataUs: Long, out: File,
        avanza: (Float) -> Boolean,
    ): Pair<Long, FloatArray> {
        val info = MediaCodec.BufferInfo()
        var hz = if (formato.containsKey(MediaFormat.KEY_SAMPLE_RATE)) formato.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 48000
        var canali = if (formato.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) formato.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
        var inFloat = false
        var ric: Ricampionatore? = null
        var mono = FloatArray(8192)
        var uscita = FloatArray(8192)
        val scrivi = ByteBuffer.allocateDirect(1 shl 16).order(ByteOrder.nativeOrder())
        val energie = ArrayList<Float>(20000)
        var somma = 0.0
        var nelFinestra = 0
        var totale = 0L
        var primo = true
        var fineIngresso = false
        var fineUscita = false
        var ultimoAvanzamento = -1

        FileOutputStream(out).channel.use { ch ->
            fun emetti(campioni: FloatArray, n: Int) {
                var i = 0
                while (i < n) {
                    scrivi.clear()
                    val k = minOf(n - i, scrivi.capacity() / 4)
                    for (j in 0 until k) {
                        val v = campioni[i + j]
                        scrivi.putFloat(v)
                        somma += v * v
                        if (++nelFinestra == FINESTRA) {
                            energie.add(Math.sqrt(somma / FINESTRA).toFloat())
                            somma = 0.0
                            nelFinestra = 0
                        }
                    }
                    scrivi.flip()
                    while (scrivi.hasRemaining()) ch.write(scrivi)
                    i += k
                }
                totale += n
            }

            while (!fineUscita) {
                if (!fineIngresso) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i) ?: throw IOException("decoder senza buffer d'ingresso")
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fineIngresso = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    val nuovoHz = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    canali = maxOf(1, f.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                    inFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    if (ric != null && nuovoHz != hz) {
                        // cambia la frequenza a meta' (rarissimo): si svuota il vecchio ricampionatore
                        val r = ric!!
                        if (uscita.size < r.massimoUscita(0)) uscita = FloatArray(r.massimoUscita(0))
                        emetti(uscita, r.fine(uscita))
                        ric = null
                    }
                    hz = nuovoHz
                    continue
                }
                if (o < 0) continue
                val buf = codec.getOutputBuffer(o)
                if (buf != null && info.size > 0) {
                    if (primo) {
                        primo = false
                        // se l'audio comincia un po' dopo lo zero del file, si mette silenzio davanti:
                        // cosi' i tempi dei sottotitoli restano allineati al video
                        val ritardo = info.presentationTimeUs
                        if (ritardo in 1L..10_000_000L) {
                            val zeri = (ritardo * HZ / 1_000_000).toInt()
                            emetti(FloatArray(zeri), zeri)
                        }
                    }
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val b = buf.order(ByteOrder.nativeOrder())
                    val fotogrammi = if (inFloat) info.size / 4 / canali else info.size / 2 / canali
                    if (mono.size < fotogrammi) mono = FloatArray(fotogrammi)
                    // 5.1 e 7.1 (ordine di Android: FL FR FC LFE ...): la voce sta nel canale centrale, quindi
                    // conta di piu'; i bassi e i canali dietro (musica, effetti) restano fuori
                    val pesi = FloatArray(canali) { 1f / canali }
                    if (canali >= 6) {
                        pesi.fill(0f)
                        pesi[0] = 0.2f
                        pesi[1] = 0.2f
                        pesi[2] = 0.6f
                    }
                    if (inFloat) {
                        val fb = b.asFloatBuffer()
                        for (f in 0 until fotogrammi) {
                            var s = 0f
                            for (c in 0 until canali) s += fb.get(f * canali + c) * pesi[c]
                            mono[f] = s
                        }
                    } else {
                        val sb = b.asShortBuffer()
                        for (f in 0 until fotogrammi) {
                            var s = 0f
                            for (c in 0 until canali) s += sb.get(f * canali + c) * pesi[c]
                            mono[f] = s / 32768f
                        }
                    }
                    val r = ric ?: Ricampionatore(hz, HZ).also { ric = it }
                    val serve = r.massimoUscita(fotogrammi)
                    if (uscita.size < serve) uscita = FloatArray(serve)
                    emetti(uscita, r.aggiungi(mono, 0, fotogrammi, uscita))
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) fineUscita = true
                if (durataUs > 0) {
                    val pc = (1000L * info.presentationTimeUs / durataUs).toInt().coerceIn(0, 1000)
                    if (pc != ultimoAvanzamento) {
                        ultimoAvanzamento = pc
                        if (!avanza(pc / 1000f)) throw CancellationException("annullato")
                    }
                }
            }
            ric?.let { r ->
                if (uscita.size < r.massimoUscita(0)) uscita = FloatArray(r.massimoUscita(0))
                emetti(uscita, r.fine(uscita))
            }
            if (nelFinestra > 0) energie.add(Math.sqrt(somma / nelFinestra).toFloat())
        }
        return totale to energie.toFloatArray()
    }
}
