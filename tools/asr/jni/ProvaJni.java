import app.nihongo.asr.WhisperNativo;
import app.nihongo.core.SottotitoliAudio;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Prova del ponte JNI sul computer: java -Djava.library.path=build/jni ProvaJni modello vad audio.wav */
public class ProvaJni {
    static int fails = 0;

    static void check(boolean c, String w) {
        System.out.println((c ? "ok  " : "NO  ") + w);
        if (!c) fails++;
    }

    static String s(byte[] b) {
        return b == null ? null : new String(b, StandardCharsets.UTF_8);
    }

    public static void main(String[] a) throws Exception {
        System.loadLibrary("nihongo_asr");
        check(WhisperNativo.apri("/non/esiste.bin", a[1]) == 0, "modello mancante: maniglia 0");
        check(s(WhisperNativo.erroreApertura()).contains("modello"), "modello mancante: messaggio (" + s(WhisperNativo.erroreApertura()) + ")");
        check(WhisperNativo.apri(a[0], "/non/esiste/vad.bin") == 0, "VAD mancante: maniglia 0");
        long h = WhisperNativo.apri(a[0], a[1]);
        check(h != 0, "apri");
        System.out.println("info: " + s(WhisperNativo.info(h)).substring(0, 60));

        byte[] wav = Files.readAllBytes(new File(a[2]).toPath());
        int n = (wav.length - 44) / 2;
        final ByteBuffer pcm = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder());
        ByteBuffer w = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < n; i++) pcm.putFloat(i * 4, w.getShort(44 + 2 * i) / 32768f);

        final int[] visti = {0};
        Thread guarda = new Thread(new Runnable() {
            public void run() {
                int ultimo = -1;
                while (!Thread.currentThread().isInterrupted()) {
                    int p = WhisperNativo.progresso(h);
                    if (p != ultimo) { visti[0]++; ultimo = p; }
                    try { Thread.sleep(50); } catch (InterruptedException e) { return; }
                }
            }
        });
        guarda.start();
        byte[] r = WhisperNativo.trascrivi(h, pcm, n, 2, 0, 0.5f, 100, 15f, 300, 10f);
        guarda.interrupt();
        check(r != null, "trascrivi");
        SottotitoliAudio.Risultato ris = SottotitoliAudio.leggi(s(r));
        check(ris.voci.size() > 20, "voci del VAD: " + ris.voci.size());
        check(ris.misure.startsWith("audio_s=129.5"), "misure: " + ris.misure);
        check(visti[0] >= 2, "progresso letto mentre lavora (" + visti[0] + " valori)");
        check(WhisperNativo.progresso(h) == 1000, "progresso finale 1000");
        check(WhisperNativo.trascrivi(h, ByteBuffer.allocate(16), 4, 2, 0, 0.5f, 100, 15f, 300, 10f) == null, "buffer non diretto rifiutato");
        check(s(WhisperNativo.errore(h)).contains("buffer"), "messaggio buffer: " + s(WhisperNativo.errore(h)));

        // annullamento a meta' (tante passate)
        Thread ferma = new Thread(new Runnable() {
            public void run() {
                try { Thread.sleep(1500); } catch (InterruptedException e) { return; }
                WhisperNativo.annulla(h);
            }
        });
        ferma.start();
        long t0 = System.currentTimeMillis();
        byte[] r2 = WhisperNativo.trascrivi(h, pcm, n, 2, 0, 0.5f, 100, 15f, 300, 10f);
        long dt = System.currentTimeMillis() - t0;
        check(r2 == null, "annullato: niente risultato");
        check("annullato".equals(s(WhisperNativo.errore(h))), "annullato: messaggio (" + s(WhisperNativo.errore(h)) + ")");
        check(dt < 6000, "annullato in fretta (" + dt + " ms)");
        // dopo un annullamento si puo' ripartire
        byte[] r3 = WhisperNativo.trascrivi(h, pcm, 16000 * 5, 2, 0, 0.5f, 100, 15f, 300, 10f);
        check(r3 != null, "si riparte dopo l'annullamento");
        check(s(WhisperNativo.registro()).length() > 100, "registro di whisper.cpp raccolto");

        // microfono: italiano e giapponese (con un modello multilingue; i modelli "for-tests" non dicono nulla di sensato)
        byte[] v = WhisperNativo.ascolta(h, pcm, Math.min(n, 16000 * 20), 2, "it,ja", "ja");
        check(v != null && s(v).startsWith("# audio_s="), "ascolta: risultato (" + (v == null ? s(WhisperNativo.errore(h)) : s(v).split("\n")[0]) + ")");
        check(WhisperNativo.ascolta(h, ByteBuffer.allocate(16), 4, 2, "it,ja", "") == null, "ascolta: buffer non diretto rifiutato");
        check(WhisperNativo.ascolta(h, pcm, 16000, 2, "xx,yy", "") == null && s(WhisperNativo.errore(h)).contains("lingua"),
              "ascolta: lingue sconosciute rifiutate (" + s(WhisperNativo.errore(h)) + ")");
        final ByteBuffer muto = ByteBuffer.allocateDirect(16000 * 3 * 4).order(ByteOrder.nativeOrder());
        byte[] v2 = WhisperNativo.ascolta(h, muto, 16000 * 3, 2, "it,ja", "");
        check(v2 != null && s(v2).contains("passate=0") && !s(v2).contains("\nD\t"), "ascolta: silenzio = niente detto, nessuna passata");
        WhisperNativo.chiudi(h);
        WhisperNativo.chiudi(0);
        System.out.println(fails == 0 ? "JNI: tutto bene" : "JNI: " + fails + " problemi");
        if (fails > 0) System.exit(1);
    }
}
