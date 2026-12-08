package app.nihongo.asr;

import java.nio.ByteBuffer;

/** Copia per il computer delle funzioni native di WhisperNativo.kt (stessi nomi e firme), per provare il JNI. */
public final class WhisperNativo {
    public static native long apri(String modello, String vad);
    public static native byte[] erroreApertura();
    public static native byte[] registro();
    public static native byte[] info(long h);
    public static native byte[] trascrivi(long h, ByteBuffer pcm, int n, int threads, int beam, float sogliaVad,
                                          int silenzioMs, float maxParlatoS, int unisciMs, float maxGruppoS);
    public static native byte[] ascolta(long h, ByteBuffer pcm, int n, int threads, String lingue, String preferita);
    public static native int progresso(long h);
    public static native void annulla(long h);
    public static native byte[] errore(long h);
    public static native void chiudi(long h);
}
