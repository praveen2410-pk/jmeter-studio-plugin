package com.studio.jmeter.beautify;

/** One syntax problem (or style warning) with an optional automatic fix expressed as a text edit. */
public final class Issue {
    public final int start, end;          // range to highlight [start,end)
    public final String message;
    public final boolean warning;
    public final String fixLabel;         // null = no automatic fix
    public final int fixStart, fixEnd;
    public final String fixText;

    private Issue(int s, int e, String m, boolean w, String fl, int fs, int fe, String ft) {
        start = s; end = Math.max(e, s); message = m; warning = w; fixLabel = fl; fixStart = fs; fixEnd = fe; fixText = ft;
    }

    public static Issue error(int s, int e, String m) { return new Issue(s, e, m, false, null, 0, 0, null); }

    public static Issue warn(int s, int e, String m) { return new Issue(s, e, m, true, null, 0, 0, null); }

    public Issue withFix(String label, int fs, int fe, String text) { return new Issue(start, end, message, warning, label, fs, fe, text); }

    public boolean fixable() { return fixLabel != null; }

    public String apply(String text) { return text.substring(0, fixStart) + fixText + text.substring(fixEnd); }

    public static String where(String text, int offset) {
        int line = 1, col = 1;
        for (int i = 0; i < Math.min(offset, text.length()); i++) { if (text.charAt(i) == '\n') { line++; col = 1; } else col++; }
        return "line " + line + ", column " + col;
    }
}
