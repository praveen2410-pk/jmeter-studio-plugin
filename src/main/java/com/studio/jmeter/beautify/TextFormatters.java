package com.studio.jmeter.beautify;

import java.util.ArrayList;
import java.util.List;

/** YAML (whitespace hygiene), CSV and plain text helpers. */
final class TextFormatters {
    private TextFormatters() { }

    // ----------------------------------------------------------------- YAML
    static void validateYaml(String src) throws FormatException {
        String[] lines = src.replace("\r\n", "\n").split("\n", -1);
        int off = 0;
        for (String l : lines) {
            if (l.startsWith("\t") || l.matches("^ *\t.*")) throw new FormatException("Tabs are not allowed for YAML indentation", off);
            int q = 0;
            for (int i = 0; i < l.length(); i++) if (l.charAt(i) == '"' && (i == 0 || l.charAt(i - 1) != '\\')) q++;
            if (!l.trim().startsWith("#") && q % 2 == 1 && !l.contains("|") && !l.contains(">"))
                throw new FormatException("Unbalanced double quote", off);
            off += l.length() + 1;
        }
    }

    static String yaml(String src, boolean pretty) {
        StringBuilder o = new StringBuilder();
        int blank = 0;
        for (String l : src.replace("\r\n", "\n").split("\n", -1)) {
            String x = l.replaceAll("\\s+$", "");
            int k = 0;
            while (k < x.length() && x.charAt(k) == '\t') k++;
            if (k > 0) x = repeat("  ", k) + x.substring(k);
            if (x.trim().isEmpty()) { if (!pretty) continue; blank++; if (blank > 1) continue; }
            else blank = 0;
            if (!pretty && x.trim().startsWith("#")) continue;
            o.append(x).append('\n');
        }
        return o.toString().trim();
    }

    // ------------------------------------------------------------------ CSV
    static char delimiter(String src) {
        String first = src.split("\n", 2)[0];
        char best = ',';
        int max = -1;
        for (char c : new char[]{',', ';', '\t', '|'}) {
            int n = 0;
            for (int i = 0; i < first.length(); i++) if (first.charAt(i) == c) n++;
            if (n > max) { max = n; best = c; }
        }
        return best;
    }

    static List<List<String>> parseCsv(String src, char d, boolean[] quotedOut) throws FormatException {
        List<List<String>> rows = new ArrayList<List<String>>();
        List<String> row = new ArrayList<String>();
        StringBuilder f = new StringBuilder();
        boolean inQ = false, wasQuoted = false;
        String s = src.replace("\r\n", "\n");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inQ) {
                if (c == '"') { if (i + 1 < s.length() && s.charAt(i + 1) == '"') { f.append('"'); i++; } else inQ = false; }
                else f.append(c);
            } else if (c == '"' && f.toString().trim().isEmpty()) { inQ = true; wasQuoted = true; f.setLength(0); }
            else if (c == d) { row.add(wasQuoted ? "\u0000" + f : f.toString().trim()); f.setLength(0); wasQuoted = false; }
            else if (c == '\n') { row.add(wasQuoted ? "\u0000" + f : f.toString().trim()); f.setLength(0); wasQuoted = false; rows.add(row); row = new ArrayList<String>(); }
            else f.append(c);
        }
        if (inQ) throw new FormatException("Unterminated quoted CSV field", src.length());
        if (f.length() > 0 || !row.isEmpty() || wasQuoted) { row.add(wasQuoted ? "\u0000" + f : f.toString().trim()); rows.add(row); }
        while (!rows.isEmpty() && rows.get(rows.size() - 1).size() == 1 && rows.get(rows.size() - 1).get(0).isEmpty()) rows.remove(rows.size() - 1);
        return rows;
    }

    static void validateCsv(String src) throws FormatException {
        List<List<String>> rows = parseCsv(src, delimiter(src), null);
        if (rows.isEmpty()) return;
        int cols = rows.get(0).size();
        for (int r = 1; r < rows.size(); r++)
            if (rows.get(r).size() != cols)
                throw new FormatException("Row " + (r + 1) + " has " + rows.get(r).size() + " columns, expected " + cols, 0);
    }

    static String csv(String src) throws FormatException {
        char d = delimiter(src);
        StringBuilder o = new StringBuilder();
        for (List<String> row : parseCsv(src, d, null)) {
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) o.append(d);
                String v = row.get(i);
                boolean q = v.startsWith("\u0000");
                if (q) v = v.substring(1);
                if (q || v.indexOf(d) >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0) o.append('"').append(v.replace("\"", "\"\"")).append('"');
                else o.append(v);
            }
            o.append('\n');
        }
        return o.toString().trim();
    }

    // ----------------------------------------------------------- plain text
    static String text(String src, boolean pretty) {
        if (!pretty) return src.replaceAll("\\s+", " ").trim();
        StringBuilder o = new StringBuilder();
        for (String l : src.replace("\r\n", "\n").split("\n", -1)) o.append(l.replaceAll("\\s+$", "")).append('\n');
        return o.toString().replaceAll("\n{3,}", "\n\n").trim();
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(s);
        return b.toString();
    }
}
