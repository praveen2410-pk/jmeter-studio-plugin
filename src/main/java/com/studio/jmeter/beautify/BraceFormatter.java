package com.studio.jmeter.beautify;

/** Indentation based formatter for brace languages (JavaScript, Groovy). Keeps existing line breaks. */
final class BraceFormatter {
    private final String s;
    private final StringBuilder o = new StringBuilder();
    private int ind, paren, nl;
    private boolean space;

    private BraceFormatter(String s) { this.s = s; }

    static String beautify(String src) throws FormatException {
        validate(src);
        return new BraceFormatter(src.replace("\r\n", "\n")).run().trim();
    }

    /** Removes comments and blank lines, trims lines. Line breaks stay (they are significant in Groovy). */
    static String minify(String src) throws FormatException {
        validate(src);
        String t = src.replace("\r\n", "\n");
        StringBuilder b = new StringBuilder();
        int n = t.length(), i = 0;
        while (i < n) {
            char c = t.charAt(i);
            if (c == '/' && i + 1 < n && t.charAt(i + 1) == '/') {
                while (i < n && t.charAt(i) != '\n') i++;
            } else if (c == '/' && i + 1 < n && t.charAt(i + 1) == '*') {
                int e = t.indexOf("*/", i + 2);
                i = e < 0 ? n : e + 2;
                b.append(' ');
            } else if (c == '"' || c == '\'' || c == '`') {
                int e = stringEnd(t, i);
                b.append(t, i, e);
                i = e;
            } else if (c == ' ' || c == '\t') {
                while (i < n && (t.charAt(i) == ' ' || t.charAt(i) == '\t')) i++;
                b.append(' ');
            } else {
                b.append(c);
                i++;
            }
        }
        StringBuilder r = new StringBuilder();
        for (String line : b.toString().split("\n")) {
            String x = line.trim();
            if (!x.isEmpty()) r.append(x).append('\n');
        }
        return r.toString().trim();
    }

    /** Checks bracket balance and string termination, ignoring comments. */
    static void validate(String t) throws FormatException {
        java.util.ArrayDeque<int[]> st = new java.util.ArrayDeque<int[]>();
        int n = t.length(), i = 0;
        while (i < n) {
            char c = t.charAt(i);
            if (c == '/' && i + 1 < n && t.charAt(i + 1) == '/') {
                while (i < n && t.charAt(i) != '\n') i++;
            } else if (c == '/' && i + 1 < n && t.charAt(i + 1) == '*') {
                int e = t.indexOf("*/", i + 2);
                if (e < 0) throw new FormatException("Unterminated /* comment", i);
                i = e + 2;
            } else if (c == '"' || c == '\'' || c == '`') {
                int e = stringEnd(t, i);
                if (e > n || t.charAt(e - 1) != c && !t.startsWith("" + c + c + c, i))
                    throw new FormatException("Unterminated string", i);
                i = e;
            } else {
                if (c == '(' || c == '[' || c == '{') st.push(new int[]{c, i});
                else if (c == ')' || c == ']' || c == '}') {
                    int[] top = st.peek();
                    char want = c == ')' ? '(' : c == ']' ? '[' : '{';
                    if (top == null || top[0] != want) throw new FormatException("Unexpected '" + c + "'", i);
                    st.pop();
                }
                i++;
            }
        }
        if (!st.isEmpty()) throw new FormatException("Unclosed '" + (char) st.peek()[0] + "'", st.peek()[1]);
    }

    static int stringEnd(String t, int i) {
        char q = t.charAt(i);
        if ((q == '"' || q == '\'') && t.startsWith("" + q + q + q, i)) {
            int e = t.indexOf("" + q + q + q, i + 3);
            return e < 0 ? t.length() : e + 3;
        }
        int j = i + 1;
        while (j < t.length()) {
            char c = t.charAt(j);
            if (c == '\\') { j += 2; continue; }
            if (c == q) return j + 1;
            if (c == '\n' && q != '`') return j;      // lenient: unterminated at EOL
            j++;
        }
        return t.length();
    }

    private char nextNonWs(int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i < s.length() ? s.charAt(i) : 0;
    }

    private void put(String tok) {
        boolean atStart = o.length() == 0 || o.charAt(o.length() - 1) == '\n';
        if (nl > 0 && o.length() > 0) {
            while (o.length() > 0 && o.charAt(o.length() - 1) == ' ') o.setLength(o.length() - 1);
            if (!atStart) o.append('\n');
            if (nl > 1 && !(o.length() >= 2 && o.charAt(o.length() - 2) == '\n')) o.append('\n');
            atStart = true;
        }
        if (atStart) {
            int lvl = ind + (paren > 0 ? 1 : 0);
            for (int k = 0; k < lvl; k++) o.append("  ");
        } else if (space) {
            char l = o.charAt(o.length() - 1);
            if (l != ' ' && l != '(' && l != '[') o.append(' ');
        }
        o.append(tok);
        nl = 0;
        space = false;
    }

    private String run() {
        int n = s.length(), i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\n') { nl++; i++; continue; }
            if (c == '\r') { i++; continue; }
            if (c == ' ' || c == '\t') { space = true; i++; continue; }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                int e = s.indexOf('\n', i); if (e < 0) e = n;
                put(s.substring(i, e).trim()); i = e; nl = 1; continue;
            }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int e = s.indexOf("*/", i + 2); e = e < 0 ? n : e + 2;
                put(s.substring(i, e)); i = e; continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                int e = stringEnd(s, i); put(s.substring(i, e)); i = e; continue;
            }
            if (c == '{') {
                if (nextNonWs(i + 1) == '}') {
                    int j = i + 1; while (s.charAt(j) != '}') j++;
                    if (o.length() > 0 && " \n(".indexOf(o.charAt(o.length() - 1)) < 0) space = true;
                    put("{}"); i = j + 1; continue;
                }
                if (o.length() > 0 && " \n([".indexOf(o.charAt(o.length() - 1)) < 0) space = true;
                put("{"); ind++; nl = 1; i++; continue;
            }
            if (c == '}') {
                ind = Math.max(0, ind - 1); nl = 1; space = false; put("}"); i++;
                char nx = nextNonWs(i);
                String rest = s.substring(i).trim();
                if (nx == ')' || nx == ',' || nx == ';' || nx == '.' || nx == ']'
                        || rest.startsWith("else") || rest.startsWith("catch") || rest.startsWith("finally")) {
                    nl = 0; space = nx != ')' && nx != ',' && nx != ';' && nx != '.' && nx != ']';
                } else nl = 1;
                continue;
            }
            if (c == ';') {
                space = false; nl = 0; put(";"); i++;
                if (paren == 0) nl = 1;
                continue;
            }
            if (c == ',') { space = false; nl = 0; put(","); space = true; i++; continue; }
            if (c == '(') { paren++; put("("); i++; continue; }
            if (c == ')') { paren = Math.max(0, paren - 1); space = false; nl = 0; put(")"); i++; continue; }
            int j = i;
            while (j < n) {
                char d = s.charAt(j);
                if (" \t\r\n{}();,\"'`".indexOf(d) >= 0) break;
                if (d == '/' && j + 1 < n && (s.charAt(j + 1) == '/' || s.charAt(j + 1) == '*')) break;
                j++;
            }
            if (j == i) j = i + 1;
            put(s.substring(i, j));
            i = j;
        }
        return o.toString();
    }
}
