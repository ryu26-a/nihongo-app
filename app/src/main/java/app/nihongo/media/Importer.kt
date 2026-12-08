package app.nihongo.media

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import app.nihongo.core.Cue
import app.nihongo.core.JapaneseText
import app.nihongo.core.MkvReader
import app.nihongo.core.SubtitleParser
import app.nihongo.core.SubtitlePick
import app.nihongo.core.TextDecoder
import app.nihongo.data.Episodio
import app.nihongo.data.Libreria
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.UUID

/** Aggiunge episodi alla libreria e ne ricava i sottotitoli. Tutto da chiamare fuori dal thread principale. */
object Importer {

    private class ChannelSource(private val ch: FileChannel) : MkvReader.Source {
        override fun size(): Long = ch.size()
        override fun read(pos: Long, b: ByteArray, off: Int, len: Int): Int = ch.read(ByteBuffer.wrap(b, off, len), pos)
    }

    private fun nome(ctx: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment ?: "episodio"
        var size = -1L
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    if (!c.isNull(0)) name = c.getString(0)
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        } catch (e: Exception) {
            // alcuni fornitori di file non rispondono: si tiene il nome dall'indirizzo
        }
        return name to size
    }

    private fun senzaEstensione(n: String): String {
        val i = n.lastIndexOf('.')
        return if (i > 0) n.substring(0, i) else n
    }

    /** Primo passo, veloce: permesso permanente di lettura, nome, durata. */
    fun nuovoEpisodio(ctx: Context, uri: Uri): Episodio {
        try {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // non tutti i fornitori lo concedono: funzionera' finche' il permesso temporaneo resta valido
        }
        val (name, size) = nome(ctx, uri)
        var durata = 0L
        try {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(ctx, uri)
                durata = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                mmr.release()
            }
        } catch (e: Exception) {
            // la durata la ricava anche l'analisi del file
        }
        return Episodio(
            id = UUID.randomUUID().toString(),
            uri = uri.toString(),
            titolo = senzaEstensione(name),
            nomeFile = name,
            dimensione = size,
            durataMs = durata,
            aggiunto = System.currentTimeMillis(),
            stato = "analisi",
        )
    }

    private fun isMatroska(ctx: Context, uri: Uri): Boolean {
        return try {
            ctx.contentResolver.openInputStream(uri)?.use { s ->
                val b = ByteArray(4)
                s.read(b) == 4 && (b[0].toInt() and 0xFF) == 0x1A && (b[1].toInt() and 0xFF) == 0x45 &&
                    (b[2].toInt() and 0xFF) == 0xDF && (b[3].toInt() and 0xFF) == 0xA3
            } ?: false
        } catch (e: Exception) {
            false
        }
    }

    private fun lingueAudioMp4(ctx: Context, uri: Uri): List<String> {
        val out = mutableListOf<String>()
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) out.add((if (f.containsKey(MediaFormat.KEY_LANGUAGE)) f.getString(MediaFormat.KEY_LANGUAGE) else null) ?: "und")
            }
        } catch (e: Exception) {
            // file non leggibile qui: lo dira' il player
        } finally {
            ex.release()
        }
        return out
    }

    private fun audioGiapponese(lingue: List<String>): Boolean? {
        if (lingue.isEmpty()) return null
        if (lingue.any { SubtitlePick.labelledJapanese(it, "") }) return true
        if (lingue.all { it.isBlank() || it == "und" }) return null
        return false
    }

    /**
     * Legge il file e sceglie i sottotitoli giapponesi e la traduzione. [progress] riceve valori da 0 a 1
     * e puo' restituire false per interrompere.
     */
    fun analizza(ctx: Context, ep: Episodio, progress: (Float) -> Boolean): Episodio {
        val uri = Uri.parse(ep.uri)
        if (!isMatroska(ctx, uri)) {
            val audio = audioGiapponese(lingueAudioMp4(ctx, uri))
            return conGenerati(
                ctx, ep,
                ep.copy(
                    stato = "senza_sub",
                    audioJa = audio,
                    nota = "Nei file .mp4 l'app non legge i sottotitoli interni: scegli un file .srt / .ass / .vtt a parte, " +
                        "oppure generali dall'audio.",
                ),
            )
        }
        val res: MkvReader.Result = ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { fis ->
                MkvReader.read(ChannelSource(fis.channel)) { f -> progress(f.toFloat()) }
            }
        } ?: throw IllegalStateException("Non riesco ad aprire il file")

        val testo = res.textSubtitleTracks()
        val candidati = testo.map { t ->
            SubtitlePick.Candidate(t.lang(), t.name, SubtitleParser.tidy(res.cues[t.number] ?: emptyList()))
        }
        val iJa = SubtitlePick.pickJapanese(candidati)
        val iTr = SubtitlePick.pickTranslation(candidati, iJa)
        val audio = audioGiapponese(res.audioTracks().map { it.lang() })
        val durata = if (ep.durataMs > 0) ep.durataMs else maxOf(0L, res.durationMs)
        val immagine = res.tracks.filter { it.type == 0x11 && !it.isTextSubtitle() }.map { it.codec }

        var trDesc = ""
        if (iTr >= 0) {
            Libreria.salvaBattute(ctx, ep.id, "tr", candidati[iTr].cues)
            trDesc = descrivi(testo[iTr].lang(), testo[iTr].name)
        }
        if (iJa < 0) {
            val nota = when {
                testo.isNotEmpty() -> "Ci sono sottotitoli nel file (" + testo.joinToString(", ") { descrivi(it.lang(), it.name) } +
                    ") ma nessuno in giapponese."
                immagine.isNotEmpty() -> "Il file ha solo sottotitoli in immagine (" + immagine.distinct().joinToString(", ") +
                    "): non si possono leggere come testo."
                else -> "Il file non contiene sottotitoli."
            }
            return conGenerati(ctx, ep, ep.copy(stato = "senza_sub", durataMs = durata, audioJa = audio, traduzione = trDesc, nota = nota))
        }
        val ja = candidati[iJa].cues
        Libreria.salvaBattute(ctx, ep.id, "ja", ja)
        return ep.copy(
            stato = "pronto",
            durataMs = durata,
            subOrigine = "dentro il file",
            subDettaglio = descrivi(testo[iJa].lang(), testo[iJa].name),
            battute = ja.size,
            traduzione = trDesc,
            audioJa = audio,
            nota = "",
        )
    }

    /** Rileggendo il file, i sottotitoli gia' generati dall'audio restano (il file non ne ha di suoi). */
    private fun conGenerati(ctx: Context, ep: Episodio, nuovo: Episodio): Episodio {
        if (ep.subOrigine != "generati") return nuovo
        val n = Libreria.battute(ctx, ep.id, "ja").size
        if (n == 0) return nuovo
        return nuovo.copy(stato = "pronto", subOrigine = ep.subOrigine, subDettaglio = ep.subDettaglio, battute = n, nota = ep.nota)
    }

    private fun descrivi(lang: String, name: String): String {
        val l = when {
            SubtitlePick.labelledJapanese(lang, "") -> "giapponese"
            lang.startsWith("it") -> "italiano"
            lang.startsWith("en") -> "inglese"
            lang.isBlank() || lang == "und" -> "lingua non indicata"
            else -> lang
        }
        return if (name.isNotBlank()) "«$name», $l" else l
    }

    /** Copertina: un fotogramma al 10% dell'episodio, piccola, salvata nell'app. */
    fun copertina(ctx: Context, ep: Episodio) {
        val out = Libreria.thumb(ctx, ep.id)
        if (out.exists()) return
        try {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(ctx, Uri.parse(ep.uri))
                val t = if (ep.durataMs > 0) ep.durataMs / 10 * 1000 else 60_000_000L
                val bmp = mmr.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return
                val w = 320
                val h = (bmp.height * w / bmp.width.coerceAtLeast(1)).coerceAtLeast(1)
                val small = Bitmap.createScaledBitmap(bmp, w, h, true)
                FileOutputStream(out).use { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }
                if (small != bmp) small.recycle()
                bmp.recycle()
            } finally {
                mmr.release()
            }
        } catch (e: Exception) {
            // nessuna copertina: si mostra un riquadro grigio
        }
    }

    /**
     * Sottotitoli da un file a parte (.srt / .ass / .vtt). tipo = "ja" o "tr".
     * Restituisce l'episodio aggiornato e un messaggio per Giuseppe.
     */
    fun sottotitoliDaFile(ctx: Context, ep: Episodio, uri: Uri, tipo: String): Pair<Episodio, String> {
        val (name, size) = nome(ctx, uri)
        if (size > 15L * 1024 * 1024) return ep to "Il file è troppo grande per essere un sottotitolo."
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return ep to "Non riesco a leggere il file."
        val cues: List<Cue> = SubtitleParser.parse(name, TextDecoder.decode(bytes))
        if (cues.isEmpty()) return ep to "Nel file «$name» non ho trovato battute con i tempi: è un .srt, .ass o .vtt?"
        return if (tipo == "ja") {
            val ratio = JapaneseText.kanaRatio(cues)
            if (ratio < 0.3) {
                ep to "«$name» non sembra giapponese: solo ${(ratio * 100).toInt()}% delle battute ha caratteri giapponesi."
            } else {
                Libreria.salvaBattute(ctx, ep.id, "ja", cues)
                ep.copy(stato = "pronto", subOrigine = "file a parte", subDettaglio = name, battute = cues.size, nota = "") to
                    "Sottotitoli giapponesi caricati: ${cues.size} battute."
            }
        } else {
            Libreria.salvaBattute(ctx, ep.id, "tr", cues)
            ep.copy(traduzione = "file a parte: $name") to "Traduzione caricata: ${cues.size} battute."
        }
    }
}
