package com.studio.jmeter.beautify;

import java.util.List;
import java.util.regex.Pattern;

/** Recovering JSON checker: reports every fixable mistake (commas, quotes, brackets) it can still continue after. */
final class JsonLint {
    private static final Pattern NUM = Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?");
    private static final String DELIMS = ",]} \t\r\n:";
    private final String s;
    private final int n;
    private int i;
    private boolean stop;
    private final List<Issue> out;

    private JsonLint(String s, List<Issue> out) { this.s = s; this.n = s.length(); this.out = out; }

    static void lint(String s, List<Issue> out) { new JsonLint(s, out).run(); }

    private void run() {
        ws();
        if (i >= n) return;
        value();
        if (stop) return;
        ws();
        if (i < n) err(i, i + 1, "Unexpected content after the end of the JSON value");
    }

    private void err(int a, int b, String m) { out.add(Issue.error(a, b, m)); stop = true; }

    private void ws() { while (i < n && Character.isWhitespace(s.charAt(i))) i++; }

    private static boolean identStart(char c) { return Character.isLetter(c) || c == '_' || c == '$'; }

    private boolean valueStart(char c) { return c == '"' || c == '\'' || c == '{' || c == '[' || c == '-' || Character.isLetterOrDigit(c) || s.startsWith("${", i); }

    private int dq(int from) {
        for (int j = from + 1; j < n; j++) {
            char c = s.charAt(j);
            if (c == '\\') { j++; continue; }
            if (c == '"') return j + 1;
            if (c == '\n') return -1;
        }
        return -1;
    }

    private int sq(int from) {
        for (int j = from + 1; j < n; j++) {
            char c = s.charAt(j);
            if (c == '\\') { j++; continue; }
            if (c == '\'') return j + 1;
            if (c == '\n') return -1;
        }
        return -1;
    }

    private int exprEnd(int from) {
        int j = from;
        while (j < n) {
            if (s.startsWith("${", j)) {
                int d = 0;
                j++;
                do { char x = s.charAt(j); if (x == '{') d++; else if (x == '}') d--; j++; } while (d > 0 && j < n);
                if (d > 0) { out.add(Issue.error(from, from + 2, "'${' expression is never closed").withFix("Add '}'", n, n, "}")); stop = true; return n; }
            } else if (DELIMS.indexOf(s.charAt(j)) >= 0) break;
            else j++;
        }
        return j;
    }

    /** Position for "missing closing quote": end of the line, before a trailing comma/bracket. */
    private int lineEndFix(int from) {
        int e = s.indexOf('\n', from);
        if (e < 0) e = n;
        while (e > from && (s.charAt(e - 1) == ' ' || s.charAt(e - 1) == '\r' || s.charAt(e - 1) == '\t')) e--;
        if (e > from + 1 && (s.charAt(e - 1) == ',')) e--;
        return e;
    }

    private String doubleQuoted(String inner) { return "\"" + inner.replace("\\'", "'").replace("\"", "\\\"") + "\""; }

    private void value() {
        ws();
        if (i >= n) { err(n, n, "Unexpected end - a value is missing"); return; }
        char c = s.charAt(i);
        if (c == '{') object();
        else if (c == '[') array();
        else if (c == '"') {
            int e = dq(i);
            if (e < 0) {
                int at = lineEndFix(i);
                out.add(Issue.error(i, i + 1, "String is not closed (missing \")").withFix("Add \" at the end of the line", at, at, "\""));
                i = at;
            } else i = e;
        } else if (c == '\'') {
            int e = sq(i);
            if (e < 0) { err(i, i + 1, "Single-quoted string is not closed"); return; }
            out.add(Issue.error(i, e, "Single-quoted string - JSON requires double quotes").withFix("Use double quotes", i, e, doubleQuoted(s.substring(i + 1, e - 1))));
            i = e;
        } else if (s.startsWith("${", i)) {
            i = exprEnd(i);
        } else {
            int st = i;
            while (i < n && DELIMS.indexOf(s.charAt(i)) < 0) i++;
            String tok = s.substring(st, i);
            if (tok.isEmpty()) { err(st, st + 1, "Unexpected character '" + c + "'"); i = st + 1; return; }
            if (NUM.matcher(tok).matches() || tok.equals("true") || tok.equals("false") || tok.equals("null")) return;
            if (tok.equalsIgnoreCase("true") || tok.equalsIgnoreCase("false") || tok.equalsIgnoreCase("null"))
                out.add(Issue.error(st, i, "'" + tok + "' must be lower-case in JSON").withFix("Use lower-case", st, i, tok.toLowerCase()));
            else if (Character.isDigit(tok.charAt(0)) || tok.charAt(0) == '-' || tok.charAt(0) == '+' || tok.charAt(0) == '.')
                out.add(Issue.error(st, i, "'" + tok + "' is not a valid JSON number"));
            else out.add(Issue.error(st, i, "'" + tok + "' is not valid JSON - text values must be in double quotes").withFix("Put in double quotes", st, i, "\"" + tok + "\""));
        }
    }

    private void object() {
        int open = i;
        i++;
        while (true) {
            ws();
            if (i >= n) { out.add(Issue.error(open, open + 1, "'{' is never closed (missing '}')").withFix("Add '}' at the end", n, n, "}")); return; }
            char c = s.charAt(i);
            if (c == '}') { i++; return; }
            if (c == ']') { out.add(Issue.error(i, i + 1, "Expected '}' but found ']'").withFix("Replace with '}'", i, i + 1, "}")); i++; return; }
            int ks = i;
            if (c == '"') {
                int e = dq(i);
                if (e < 0) { err(i, i + 1, "Property name is not closed"); return; }
                i = e;
            } else if (c == '\'') {
                int e = sq(i);
                if (e < 0) { err(i, i + 1, "Property name is not closed"); return; }
                out.add(Issue.error(ks, e, "Single-quoted property name - use double quotes").withFix("Use double quotes", ks, e, doubleQuoted(s.substring(ks + 1, e - 1))));
                i = e;
            } else if (s.startsWith("${", i)) {
                i = exprEnd(i);
                if (stop) return;
            } else if (identStart(c)) {
                int e = i;
                while (e < n && (Character.isLetterOrDigit(s.charAt(e)) || s.charAt(e) == '_' || s.charAt(e) == '-' || s.charAt(e) == '.')) e++;
                String name = s.substring(i, e);
                out.add(Issue.error(ks, e, "Property name '" + name + "' must be in double quotes").withFix("Add double quotes", ks, e, "\"" + name + "\""));
                i = e;
            } else { err(i, i + 1, "Expected a property name"); return; }
            int keyEnd = i;
            ws();
            if (i < n && s.charAt(i) == ':') i++;
            else if (i < n && valueStart(s.charAt(i))) out.add(Issue.error(ks, keyEnd, "Missing ':' after the property name").withFix("Insert ':'", keyEnd, keyEnd, ":"));
            else { err(Math.min(i, n), Math.min(i + 1, n), "Expected ':' after the property name"); return; }
            value();
            if (stop) return;
            int lastEnd = i;
            ws();
            if (i >= n) { out.add(Issue.error(open, open + 1, "'{' is never closed (missing '}')").withFix("Add '}' at the end", n, n, "}")); return; }
            c = s.charAt(i);
            if (c == ',') {
                int comma = i;
                i++;
                ws();
                if (i < n && s.charAt(i) == '}') {
                    out.add(Issue.error(comma, comma + 1, "Trailing comma before '}'").withFix("Remove the comma", comma, comma + 1, ""));
                    i++;
                    return;
                }
            } else if (c == '}') { i++; return; }
            else if (c == ']') { out.add(Issue.error(i, i + 1, "Expected '}' but found ']'").withFix("Replace with '}'", i, i + 1, "}")); i++; return; }
            else if (c == '"' || c == '\'' || identStart(c) || s.startsWith("${", i))
                out.add(Issue.error(Math.max(0, lastEnd - 1), lastEnd, "Missing ',' between properties").withFix("Insert ','", lastEnd, lastEnd, ","));
            else { err(i, i + 1, "Expected ',' or '}'"); return; }
        }
    }

    private void array() {
        int open = i;
        i++;
        while (true) {
            ws();
            if (i >= n) { out.add(Issue.error(open, open + 1, "'[' is never closed (missing ']')").withFix("Add ']' at the end", n, n, "]")); return; }
            char c = s.charAt(i);
            if (c == ']') { i++; return; }
            if (c == '}') { out.add(Issue.error(i, i + 1, "Expected ']' but found '}'").withFix("Replace with ']'", i, i + 1, "]")); i++; return; }
            value();
            if (stop) return;
            int lastEnd = i;
            ws();
            if (i >= n) { out.add(Issue.error(open, open + 1, "'[' is never closed (missing ']')").withFix("Add ']' at the end", n, n, "]")); return; }
            c = s.charAt(i);
            if (c == ',') {
                int comma = i;
                i++;
                ws();
                if (i < n && s.charAt(i) == ']') {
                    out.add(Issue.error(comma, comma + 1, "Trailing comma before ']'").withFix("Remove the comma", comma, comma + 1, ""));
                    i++;
                    return;
                }
            } else if (c == ']') { i++; return; }
            else if (c == '}') { out.add(Issue.error(i, i + 1, "Expected ']' but found '}'").withFix("Replace with ']'", i, i + 1, "]")); i++; return; }
            else if (valueStart(c))
                out.add(Issue.error(Math.max(0, lastEnd - 1), lastEnd, "Missing ',' between array items").withFix("Insert ','", lastEnd, lastEnd, ","));
            else { err(i, i + 1, "Expected ',' or ']'"); return; }
        }
    }
}
