package app.nihongo.core;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;

/**
 * Legge un file di sottotitoli qualunque sia la codifica: UTF-8 e UTF-16 (con o senza BOM),
 * altrimenti le codifiche giapponesi piu' comuni (Shift_JIS / CP932, EUC-JP).
 */
public final class TextDecoder {
    private TextDecoder() {}

    public static String decode(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
            return new String(b, 3, b.length - 3, Charset.forName("UTF-8"));
        }
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) {
            return new String(b, 2, b.length - 2, Charset.forName("UTF-16LE"));
        }
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) {
            return new String(b, 2, b.length - 2, Charset.forName("UTF-16BE"));
        }
        // UTF-16 senza BOM: tanti zeri in posizioni alterne
        if (b.length >= 64) {
            int evenZero = 0, oddZero = 0;
            int n = Math.min(b.length, 4096) & ~1;
            for (int i = 0; i < n; i += 2) {
                if (b[i] == 0) evenZero++;
                if (b[i + 1] == 0) oddZero++;
            }
            if (oddZero > n / 6 && evenZero < n / 50) return new String(b, Charset.forName("UTF-16LE"));
            if (evenZero > n / 6 && oddZero < n / 50) return new String(b, Charset.forName("UTF-16BE"));
        }
        String s = strict(b, "UTF-8");
        if (s != null) return s;
        for (String cs : new String[] {"windows-31j", "Shift_JIS", "EUC-JP"}) {
            s = strict(b, cs);
            if (s != null) return s;
        }
        return new String(b, Charset.forName("UTF-8"));
    }

    private static String strict(byte[] b, String charset) {
        try {
            CharsetDecoder d = Charset.forName(charset).newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
            CharBuffer cb = d.decode(ByteBuffer.wrap(b));
            return cb.toString();
        } catch (CharacterCodingException e) {
            return null;
        } catch (RuntimeException e) { // codifica non disponibile sul dispositivo
            return null;
        }
    }
}
