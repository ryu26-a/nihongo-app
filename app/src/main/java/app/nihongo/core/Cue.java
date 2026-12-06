package app.nihongo.core;

/** Una battuta dei sottotitoli: da quando a quando (millisecondi) e il testo. */
public final class Cue implements Comparable<Cue> {
    public final long start;
    public final long end;
    public final String text;
    /** Stile ASS e nome del personaggio, se c'erano (servono solo a scartare cartelli e sigle). */
    public final String style;

    public Cue(long start, long end, String text) {
        this(start, end, text, "");
    }

    public Cue(long start, long end, String text, String style) {
        this.start = start;
        this.end = end;
        this.text = text;
        this.style = style == null ? "" : style;
    }

    public Cue withEnd(long newEnd) {
        return new Cue(start, newEnd, text, style);
    }

    public Cue withText(String newText) {
        return new Cue(start, end, newText, style);
    }

    @Override
    public int compareTo(Cue o) {
        if (start != o.start) return start < o.start ? -1 : 1;
        if (end != o.end) return end < o.end ? -1 : 1;
        return 0;
    }

    @Override
    public String toString() {
        return start + "-" + end + " " + text.replace("\n", " / ");
    }
}
