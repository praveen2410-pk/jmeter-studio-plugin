package com.studio.jmeter.beautify;

import java.util.ArrayDeque;
import java.util.List;

/** String/comment aware bracket checker. Produces a "masked" copy of the text (strings -> '_', comments -> spaces). */
final class BracketScan {
    static final class Opts {
        String lineComment; boolean cBlock, backslash, triple; String quotes = "\"'"; String multiLineQuotes = ""; boolean doubled;
        Opts(String lc, boolean cb, boolean bs, boolean tr, String q, String ml, boolean dbl) { lineComment = lc; cBlock = cb; backslash = bs; triple = tr; quotes = q; multiLineQuotes = ml; doubled = dbl; }
    }

    static final Opts CODE = new Opts("//", true, true, true, "\"'`", "`", false);
    static final Opts SQL = new Opts("--", true, false, false, "'\"`", "'\"`", true);
    static final Opts GQL = new Opts("#", false, true, true, "\"", "", false);

    static char[] scan(String t, Opts o, List<Issue> out) {
        char[] m = t.toCharArray();
        int n = t.length(), i = 0;
        ArrayDeque<int[]> st = new ArrayDeque<int[]>();
        while (i < n) {
            char c = t.charAt(i);
            if (o.lineComment != null && t.startsWith(o.lineComment, i)) {
                while (i < n && t.charAt(i) != '\n') { m[i] = ' '; i++; }
            } else if (o.cBlock && t.startsWith("/*", i)) {
                int e = t.indexOf("*/", i + 2);
                if (e < 0) { out.add(Issue.error(i, i + 2, "Comment '/*' is never closed").withFix("Add '*/' at the end", n, n, "*/")); blank(m, i, n); return m; }
                blank(m, i, e + 2); i = e + 2;
            } else if (o.quotes.indexOf(c) >= 0) {
                String tq = "" + c + c + c;
                if (o.triple && t.startsWith(tq, i)) {
                    int e = t.indexOf(tq, i + 3);
                    if (e < 0) { out.add(Issue.error(i, i + 3, "Triple-quoted string is never closed").withFix("Add closing quotes at the end", n, n, tq)); fill(m, i, n); return m; }
                    fill(m, i, e + 3); i = e + 3; continue;
                }
                boolean multi = o.multiLineQuotes.indexOf(c) >= 0;
                int j = i + 1;
                boolean closed = false;
                while (j < n) {
                    char d = t.charAt(j);
                    if (o.backslash && d == '\\') { j += 2; continue; }
                    if (d == c) {
                        if (o.doubled && j + 1 < n && t.charAt(j + 1) == c) { j += 2; continue; }
                        closed = true; break;
                    }
                    if (d == '\n' && !multi) break;
                    j++;
                }
                if (closed) { fill(m, i, j + 1); i = j + 1; }
                else {
                    int eol = Math.min(j, n);
                    int at = eol;
                    while (at > i + 1 && (t.charAt(at - 1) == ' ' || t.charAt(at - 1) == '\r' || t.charAt(at - 1) == '\t')) at--;
                    out.add(Issue.error(i, i + 1, "String starting here is not closed (missing " + c + ")").withFix("Add " + c + " at the end of the line", at, at, String.valueOf(c)));
                    fill(m, i, eol); i = eol;
                }
            } else {
                if (c == '(' || c == '[' || c == '{') st.push(new int[]{c, i});
                else if (c == ')' || c == ']' || c == '}') {
                    int[] top = st.peek();
                    char want = c == ')' ? '(' : c == ']' ? '[' : '{';
                    if (top == null) {
                        out.add(Issue.error(i, i + 1, "Unexpected '" + c + "' - nothing is open").withFix("Remove '" + c + "'", i, i + 1, ""));
                    } else if (top[0] != want) {
                        char exp = close((char) top[0]);
                        out.add(Issue.error(i, i + 1, "Expected '" + exp + "' (to close '" + (char) top[0] + "' at " + Issue.where(t, top[1]) + ") but found '" + c + "'")
                                .withFix("Insert '" + exp + "' before this", i, i, String.valueOf(exp)));
                        st.pop();
                        if (!st.isEmpty() && st.peek()[0] == want) st.pop();
                    } else st.pop();
                }
                i++;
            }
        }
        while (!st.isEmpty()) {
            int[] top = st.pop();
            char exp = close((char) top[0]);
            out.add(Issue.error(top[1], top[1] + 1, "'" + (char) top[0] + "' is never closed (missing '" + exp + "')").withFix("Add '" + exp + "' at the end", n, n, String.valueOf(exp)));
        }
        return m;
    }

    private static char close(char c) { return c == '(' ? ')' : c == '[' ? ']' : '}'; }

    private static void blank(char[] m, int a, int b) { for (int k = a; k < b && k < m.length; k++) if (m[k] != '\n') m[k] = ' '; }

    private static void fill(char[] m, int a, int b) { for (int k = a; k < b && k < m.length; k++) if (m[k] != '\n') m[k] = '_'; }
}
