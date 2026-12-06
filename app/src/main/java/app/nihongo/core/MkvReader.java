package app.nihongo.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Legge un file Matroska (.mkv / .webm) ed estrae le tracce di sottotitoli di testo
 * (SRT, ASS/SSA, WebVTT) con i loro tempi, in un solo passaggio sul file.
 * Video e audio non vengono letti: si salta da un blocco all'altro leggendo solo le intestazioni.
 */
public final class MkvReader {
    private MkvReader() {}

    /** Accesso al file per posizione (sul telefono: FileChannel; nei test: RandomAccessFile). */
    public interface Source {
        long size() throws IOException;

        /** Legge fino a len byte dalla posizione pos; restituisce quanti ne ha letti (-1 a fine file). */
        int read(long pos, byte[] b, int off, int len) throws IOException;
    }

    /** Avanzamento da 0 a 1; restituire false per interrompere. */
    public interface Progress {
        boolean onProgress(double fraction);
    }

    public static final class Track {
        public int number;
        public int type; // 1 video, 2 audio, 0x11 sottotitoli
        public String codec = "";
        public String language = "eng"; // valore predefinito della specifica
        public String languageBcp47 = "";
        public String name = "";
        public boolean isDefault = true;
        public boolean isForced = false;
        byte[] codecPrivate;
        int compAlgo = -1;
        byte[] compSettings;

        public boolean isTextSubtitle() {
            return type == 0x11 && (codec.equals("S_TEXT/UTF8") || codec.equals("S_TEXT/ASS")
                || codec.equals("S_TEXT/SSA") || codec.equals("S_TEXT/WEBVTT") || codec.equals("S_TEXT/ASCII"));
        }

        /** Lingua normalizzata: preferisce il codice BCP47 se c'e'. */
        public String lang() {
            String l = languageBcp47 != null && !languageBcp47.isEmpty() ? languageBcp47 : language;
            return l == null ? "" : l.toLowerCase(java.util.Locale.ROOT);
        }

        @Override
        public String toString() {
            return "#" + number + " type=" + type + " " + codec + " lang=" + lang() + " name=" + name;
        }
    }

    public static final class Result {
        public final List<Track> tracks = new ArrayList<Track>();
        /** Battute per numero di traccia (solo tracce di sottotitoli di testo). */
        public final Map<Integer, List<Cue>> cues = new HashMap<Integer, List<Cue>>();
        public long durationMs = -1;

        public List<Track> textSubtitleTracks() {
            List<Track> out = new ArrayList<Track>();
            for (Track t : tracks) if (t.isTextSubtitle()) out.add(t);
            return out;
        }

        public List<Track> audioTracks() {
            List<Track> out = new ArrayList<Track>();
            for (Track t : tracks) if (t.type == 2) out.add(t);
            return out;
        }
    }

    /** L'utente ha interrotto la lettura. */
    public static final class InterruptedReadException extends IOException {
        public InterruptedReadException() {
            super("Interrotto");
        }
    }

    public static final class NotMatroskaException extends IOException {
        public NotMatroskaException(String m) {
            super(m);
        }
    }

    // ID degli elementi (con i bit marcatori, come nella specifica)
    static final int EBML = 0x1A45DFA3, SEGMENT = 0x18538067, SEEK_HEAD = 0x114D9B74, INFO = 0x1549A966,
        TRACKS = 0x1654AE6B, CLUSTER = 0x1F43B675, CUES = 0x1C53BB6B, TAGS = 0x1254C367, CHAPTERS = 0x1043A770,
        ATTACHMENTS = 0x1941A469, TIMESTAMP_SCALE = 0x2AD7B1, DURATION = 0x4489, TRACK_ENTRY = 0xAE,
        TRACK_NUMBER = 0xD7, TRACK_TYPE = 0x83, CODEC_ID = 0x86, CODEC_PRIVATE = 0x63A2, LANGUAGE = 0x22B59C,
        LANGUAGE_BCP47 = 0x22B59D, NAME = 0x536E, FLAG_DEFAULT = 0x88, FLAG_FORCED = 0x55AA,
        CONTENT_ENCODINGS = 0x6D80, CONTENT_ENCODING = 0x6240, CONTENT_ENCODING_TYPE = 0x5033,
        CONTENT_COMPRESSION = 0x5034, CONTENT_COMP_ALGO = 0x4254, CONTENT_COMP_SETTINGS = 0x4255,
        CLUSTER_TIMESTAMP = 0xE7, SIMPLE_BLOCK = 0xA3, BLOCK_GROUP = 0xA0, BLOCK = 0xA1, BLOCK_DURATION = 0x9B,
        VOID = 0xEC, CRC32 = 0xBF;

    private static final Set<Integer> LEVEL1 = new HashSet<Integer>();

    static {
        int[] ids = {SEEK_HEAD, INFO, TRACKS, CLUSTER, CUES, TAGS, CHAPTERS, ATTACHMENTS};
        for (int id : ids) LEVEL1.add(id);
    }

    private static final Charset UTF8 = Charset.forName("UTF-8");

    public static Result read(Source src, Progress progress) throws IOException {
        Reader r = new Reader(src);
        Result res = new Result();
        long size = src.size();
        // Intestazione EBML
        int id = r.readId();
        if (id != EBML) throw new NotMatroskaException("Non e' un file Matroska");
        long hsize = r.readSize();
        r.pos += hsize;
        // Segment (puo' avere dimensione sconosciuta)
        while (r.pos < size) {
            id = r.readId();
            long s = r.readSize();
            if (id == SEGMENT) {
                long end = s < 0 ? size : Math.min(size, r.pos + s);
                readSegment(r, end, res, progress, size);
                break;
            } else {
                if (s < 0) break;
                r.pos += s;
            }
        }
        // Battute di sottotitoli senza durata (SimpleBlock): fino alla successiva, massimo 5 secondi
        for (Map.Entry<Integer, List<Cue>> e : res.cues.entrySet()) {
            List<Cue> list = e.getValue();
            Collections.sort(list);
            for (int i = 0; i < list.size(); i++) {
                Cue c = list.get(i);
                if (c.end <= c.start) {
                    long next = i + 1 < list.size() ? list.get(i + 1).start : c.start + 5000;
                    long end = Math.min(next, c.start + 5000);
                    if (end <= c.start) end = c.start + 1500;
                    list.set(i, c.withEnd(end));
                }
            }
        }
        if (progress != null) progress.onProgress(1.0);
        return res;
    }

    private static void readSegment(Reader r, long end, Result res, Progress progress, long size) throws IOException {
        long scale = 1000000L;
        double duration = -1;
        Map<Integer, Track> textTracks = new HashMap<Integer, Track>();
        long lastReport = 0;
        while (r.pos < end - 1) {
            long elemStart = r.pos;
            int id;
            long s;
            try {
                id = r.readId();
                s = r.readSize();
            } catch (IOException ex) {
                break; // file troncato: teniamo quello che abbiamo letto
            }
            long dataStart = r.pos;
            long dataEnd = s < 0 ? end : Math.min(end, dataStart + s);
            if (id == INFO) {
                while (r.pos < dataEnd) {
                    int cid = r.readId();
                    long cs = r.readSize();
                    long cEnd = r.pos + cs;
                    if (cid == TIMESTAMP_SCALE) scale = r.readUInt(cs);
                    else if (cid == DURATION) duration = r.readFloat(cs);
                    r.pos = cEnd;
                }
            } else if (id == TRACKS) {
                while (r.pos < dataEnd) {
                    int cid = r.readId();
                    long cs = r.readSize();
                    long cEnd = r.pos + cs;
                    if (cid == TRACK_ENTRY) {
                        Track t = readTrack(r, cEnd);
                        res.tracks.add(t);
                        if (t.isTextSubtitle()) {
                            textTracks.put(t.number, t);
                            res.cues.put(t.number, new ArrayList<Cue>());
                        }
                    }
                    r.pos = cEnd;
                }
            } else if (id == CLUSTER) {
                if (textTracks.isEmpty() && !res.tracks.isEmpty()) break; // nessun sottotitolo di testo: inutile leggere il resto
                if (!textTracks.isEmpty()) {
                    try {
                        readCluster(r, dataEnd, s < 0, scale, textTracks, res);
                    } catch (InterruptedReadException ex) {
                        throw ex;
                    } catch (IOException ex) {
                        break; // file troncato o rovinato: teniamo le battute lette fin qui
                    }
                    if (s >= 0) r.pos = dataEnd;
                } else if (s >= 0) {
                    r.pos = dataEnd;
                } else {
                    break;
                }
                if (progress != null && r.pos - lastReport > size / 200) {
                    lastReport = r.pos;
                    if (!progress.onProgress((double) r.pos / size)) throw new InterruptedReadException();
                }
                continue;
            } else {
                if (s < 0) break;
                r.pos = dataEnd;
            }
            if (r.pos <= elemStart) break; // protezione da cicli infiniti su file corrotti
        }
        if (duration > 0) res.durationMs = Math.round(duration * scale / 1000000.0);
    }

    private static Track readTrack(Reader r, long end) throws IOException {
        Track t = new Track();
        while (r.pos < end) {
            int id = r.readId();
            long s = r.readSize();
            long cEnd = r.pos + s;
            switch (id) {
                case TRACK_NUMBER: t.number = (int) r.readUInt(s); break;
                case TRACK_TYPE: t.type = (int) r.readUInt(s); break;
                case CODEC_ID: t.codec = r.readString(s); break;
                case CODEC_PRIVATE: t.codecPrivate = r.readBytes(s); break;
                case LANGUAGE: t.language = r.readString(s); break;
                case LANGUAGE_BCP47: t.languageBcp47 = r.readString(s); break;
                case NAME: t.name = r.readString(s); break;
                case FLAG_DEFAULT: t.isDefault = r.readUInt(s) != 0; break;
                case FLAG_FORCED: t.isForced = r.readUInt(s) != 0; break;
                case CONTENT_ENCODINGS: readEncodings(r, cEnd, t); break;
                default: break;
            }
            r.pos = cEnd;
        }
        return t;
    }

    private static void readEncodings(Reader r, long end, Track t) throws IOException {
        while (r.pos < end) {
            int id = r.readId();
            long s = r.readSize();
            long cEnd = r.pos + s;
            if (id == CONTENT_ENCODING) {
                int type = 0;
                int algo = -1;
                byte[] settings = null;
                while (r.pos < cEnd) {
                    int eid = r.readId();
                    long es = r.readSize();
                    long eEnd = r.pos + es;
                    if (eid == CONTENT_ENCODING_TYPE) {
                        type = (int) r.readUInt(es);
                    } else if (eid == CONTENT_COMPRESSION) {
                        algo = 0; // zlib e' il valore predefinito
                        while (r.pos < eEnd) {
                            int ccid = r.readId();
                            long ccs = r.readSize();
                            long ccEnd = r.pos + ccs;
                            if (ccid == CONTENT_COMP_ALGO) algo = (int) r.readUInt(ccs);
                            else if (ccid == CONTENT_COMP_SETTINGS) settings = r.readBytes(ccs);
                            r.pos = ccEnd;
                        }
                    }
                    r.pos = eEnd;
                }
                if (type == 0 && algo >= 0) {
                    t.compAlgo = algo;
                    t.compSettings = settings;
                } else if (type == 1) {
                    t.compAlgo = 99; // cifrata: non leggibile
                }
            }
            r.pos = cEnd;
        }
    }

    private static void readCluster(Reader r, long end, boolean unknownSize, long scale,
                                    Map<Integer, Track> textTracks, Result res) throws IOException {
        long clusterTs = 0;
        while (r.pos < end) {
            long elemStart = r.pos;
            int id = r.readId();
            if (unknownSize && LEVEL1.contains(id)) {
                r.pos = elemStart; // inizia l'elemento successivo di primo livello
                return;
            }
            long s = r.readSize();
            if (s < 0) return;
            long cEnd = r.pos + s;
            if (id == CLUSTER_TIMESTAMP) {
                clusterTs = r.readUInt(s);
            } else if (id == SIMPLE_BLOCK) {
                readBlock(r, cEnd, clusterTs, -1, scale, textTracks, res);
            } else if (id == BLOCK_GROUP) {
                long blockPos = -1, blockEnd = -1, duration = -1;
                while (r.pos < cEnd) {
                    int gid = r.readId();
                    long gs = r.readSize();
                    long gEnd = r.pos + gs;
                    if (gid == BLOCK) {
                        blockPos = r.pos;
                        blockEnd = gEnd;
                    } else if (gid == BLOCK_DURATION) {
                        duration = r.readUInt(gs);
                    }
                    r.pos = gEnd;
                }
                if (blockPos >= 0) {
                    r.pos = blockPos;
                    readBlock(r, blockEnd, clusterTs, duration, scale, textTracks, res);
                }
            }
            r.pos = cEnd;
            if (r.pos <= elemStart) return;
        }
    }

    private static void readBlock(Reader r, long end, long clusterTs, long duration, long scale,
                                  Map<Integer, Track> textTracks, Result res) throws IOException {
        int track = (int) r.readSize(); // il numero di traccia e' codificato come una dimensione EBML
        Track t = textTracks.get(track);
        if (t == null || t.compAlgo == 99) return; // video, audio o traccia illeggibile: si salta
        int hi = r.readByte();
        int lo = r.readByte();
        short rel = (short) ((hi << 8) | lo);
        int flags = r.readByte();
        int lacing = (flags >> 1) & 3;
        if (lacing != 0) return; // i sottotitoli non usano il lacing
        long len = end - r.pos;
        if (len <= 0 || len > 1 << 20) return;
        byte[] data = r.readBytes(len);
        data = decode(t, data);
        if (data == null) return;
        String text = new String(data, UTF8);
        String style = "";
        if (t.codec.equals("S_TEXT/ASS") || t.codec.equals("S_TEXT/SSA")) {
            // ReadOrder, Layer, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            String[] f = text.split(",", 9);
            if (f.length < 9) return;
            style = f[2].trim() + "|" + f[3].trim();
            text = SubtitleParser.cleanAss(f[8]);
            if (text == null) return;
        } else {
            text = SubtitleParser.cleanMarkup(text);
        }
        if (text.isEmpty()) return;
        long startMs = Math.round((clusterTs + rel) * (double) scale / 1000000.0);
        long endMs = duration >= 0 ? startMs + Math.round(duration * (double) scale / 1000000.0) : startMs;
        res.cues.get(track).add(new Cue(startMs, endMs, text, style));
    }

    static byte[] decode(Track t, byte[] data) {
        if (t.compAlgo == 3) { // header stripping: i byte tolti vanno rimessi davanti
            if (t.compSettings == null) return data;
            byte[] out = new byte[t.compSettings.length + data.length];
            System.arraycopy(t.compSettings, 0, out, 0, t.compSettings.length);
            System.arraycopy(data, 0, out, t.compSettings.length, data.length);
            return out;
        }
        if (t.compAlgo == 0) { // zlib
            Inflater inf = new Inflater();
            try {
                inf.setInput(data);
                ByteArrayOutputStream bos = new ByteArrayOutputStream(data.length * 3);
                byte[] buf = new byte[4096];
                int idle = 0;
                while (!inf.finished()) {
                    int n = inf.inflate(buf);
                    if (n == 0) {
                        if (inf.needsInput() || inf.needsDictionary() || ++idle > 3) break;
                        continue;
                    }
                    bos.write(buf, 0, n);
                    if (bos.size() > (4 << 20)) return null;
                }
                return bos.toByteArray();
            } catch (DataFormatException e) {
                return null;
            } finally {
                inf.end();
            }
        }
        if (t.compAlgo == -1) return data;
        return null; // bzlib / lzo: non supportati
    }

    /** Lettore con una finestra di 64 KB: legge solo le intestazioni e salta i dati che non servono. */
    static final class Reader {
        private final Source src;
        private final byte[] buf = new byte[1 << 16];
        private long bufStart = -1;
        private int bufLen = 0;
        long pos = 0;

        Reader(Source src) {
            this.src = src;
        }

        int readByte() throws IOException {
            if (bufStart < 0 || pos < bufStart || pos >= bufStart + bufLen) fill();
            int b = buf[(int) (pos - bufStart)] & 0xFF;
            pos++;
            return b;
        }

        private void fill() throws IOException {
            int n = src.read(pos, buf, 0, buf.length);
            if (n <= 0) throw new IOException("Fine del file");
            bufStart = pos;
            bufLen = n;
        }

        int readId() throws IOException {
            int first = readByte();
            int len;
            if ((first & 0x80) != 0) len = 1;
            else if ((first & 0x40) != 0) len = 2;
            else if ((first & 0x20) != 0) len = 3;
            else if ((first & 0x10) != 0) len = 4;
            else throw new IOException("ID non valido");
            int v = first;
            for (int i = 1; i < len; i++) v = (v << 8) | readByte();
            return v;
        }

        /** Dimensione EBML; -1 se "sconosciuta" (tutti i bit a 1). */
        long readSize() throws IOException {
            int first = readByte();
            int len = 1;
            int mask = 0x80;
            while (len <= 8 && (first & mask) == 0) {
                len++;
                mask >>= 1;
            }
            if (len > 8) throw new IOException("Dimensione non valida");
            long v = first & (mask - 1);
            boolean allOnes = v == (mask - 1);
            for (int i = 1; i < len; i++) {
                int b = readByte();
                v = (v << 8) | b;
                if (b != 0xFF) allOnes = false;
            }
            return allOnes ? -1 : v;
        }

        long readUInt(long len) throws IOException {
            long v = 0;
            for (int i = 0; i < len; i++) v = (v << 8) | readByte();
            return v;
        }

        double readFloat(long len) throws IOException {
            if (len == 4) return Float.intBitsToFloat((int) readUInt(4));
            if (len == 8) return Double.longBitsToDouble(readUInt(8));
            pos += len;
            return -1;
        }

        String readString(long len) throws IOException {
            byte[] b = readBytes(len);
            int n = b.length;
            while (n > 0 && b[n - 1] == 0) n--;
            return new String(b, 0, n, UTF8);
        }

        byte[] readBytes(long len) throws IOException {
            if (len < 0 || len > (64L << 20)) throw new IOException("Elemento troppo grande");
            byte[] out = new byte[(int) len];
            int off = 0;
            while (off < out.length) {
                if (bufStart >= 0 && pos >= bufStart && pos < bufStart + bufLen) {
                    int avail = (int) (bufStart + bufLen - pos);
                    int n = Math.min(avail, out.length - off);
                    System.arraycopy(buf, (int) (pos - bufStart), out, off, n);
                    off += n;
                    pos += n;
                } else {
                    fill();
                }
            }
            return out;
        }
    }
}
