package com.studio.jmeter.beautify;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Lightweight, dialect-neutral SQL formatter. */
final class SqlFormatter {
    private static final class Tok { String t; boolean ws; boolean word; boolean comment; }

    private static final Set<String> KW = new HashSet<String>(Arrays.asList(
            "SELECT", "FROM", "WHERE", "GROUP", "BY", "ORDER", "HAVING", "LIMIT", "OFFSET", "UNION", "ALL", "INTERSECT",
            "EXCEPT", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE", "WITH", "RETURNING", "JOIN", "INNER", "LEFT",
            "RIGHT", "FULL", "OUTER", "CROSS", "NATURAL", "ON", "AS", "AND", "OR", "NOT", "IN", "LIKE", "BETWEEN", "IS",
            "NULL", "DISTINCT", "CASE", "WHEN", "THEN", "ELSE", "END", "ASC", "DESC", "EXISTS", "CREATE", "TABLE", "ALTER",
            "DROP", "TOP", "USING", "OVER", "PARTITION"));
    private static final Set<String> SINGLE_MAJOR = new HashSet<String>(Arrays.asList(
            "SELECT", "FROM", "WHERE", "HAVING", "LIMIT", "OFFSET", "VALUES", "UPDATE", "SET", "WITH", "RETURNING",
            "INTERSECT", "EXCEPT"));

    private static List<Tok> lex(String s) throws FormatException {
        List<Tok> out = new ArrayList<Tok>();
        int n = s.length(), i = 0;
        boolean ws = false;
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) { ws = true; i++; continue; }
            Tok t = new Tok();
            t.ws = ws; ws = false;
            if (c == '-' && i + 1 < n && s.charAt(i + 1) == '-') {
                int e = s.indexOf('\n', i); if (e < 0) e = n;
                t.t = s.substring(i, e).trim(); t.comment = true; i = e;
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int e = s.indexOf("*/", i + 2);
                if (e < 0) throw new FormatException("Unterminated /* comment", i);
                t.t = s.substring(i, e + 2); t.comment = true; i = e + 2;
            } else if (c == '\'' || c == '"' || c == '`') {
                int j = i + 1;
                while (true) {
                    if (j >= n) throw new FormatException("Unterminated quoted text", i);
                    if (s.charAt(j) == c) { if (j + 1 < n && s.charAt(j + 1) == c) { j += 2; continue; } break; }
                    j++;
                }
                t.t = s.substring(i, j + 1); i = j + 1; t.word = true;
            } else if (c == '$' && i + 1 < n && s.charAt(i + 1) == '{') {
                int d = 0, j = i + 1;
                do { char x = s.charAt(j); if (x == '{') d++; else if (x == '}') d--; j++; } while (d > 0 && j < n);
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_' || s.charAt(j) == '.')) j++;
                t.t = s.substring(i, j); i = j; t.word = true;
            } else if (Character.isLetterOrDigit(c) || c == '_' || c == '#' || c == '@' || c == '?') {
                int j = i;
                while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || "_.$#@?".indexOf(s.charAt(j)) >= 0)) {
                    if (s.charAt(j) == '$' && j + 1 < n && s.charAt(j + 1) == '{') break;
                    j++;
                }
                t.t = s.substring(i, j); i = j; t.word = true;
            } else {
                String two = i + 1 < n ? s.substring(i, i + 2) : "";
                if (two.equals("<=") || two.equals(">=") || two.equals("<>") || two.equals("!=") || two.equals("||") || two.equals("::")) {
                    t.t = two; i += 2;
                } else { t.t = String.valueOf(c); i++; }
            }
            out.add(t);
        }
        return out;
    }

    static void validate(String src) throws FormatException {
        List<Tok> toks = lex(src);
        int p = 0;
        for (Tok t : toks) {
            if (t.t.equals("(")) p++;
            else if (t.t.equals(")") && --p < 0) throw new FormatException("Unexpected ')'", 0);
        }
        if (p != 0) throw new FormatException("Unbalanced parentheses", src.length());
    }

    static String minify(String src) throws FormatException {
        StringBuilder o = new StringBuilder();
        Tok prev = null;
        for (Tok t : lex(src)) {
            if (t.comment) continue;
            if (prev != null && t.ws && !prev.t.equals("(") && !prev.t.equals(",") && !t.t.equals(")")
                    && !t.t.equals(",") && !t.t.equals(";")) o.append(' ');
            o.append(KW.contains(t.t.toUpperCase()) && t.word ? t.t.toUpperCase() : t.t);
            prev = t;
        }
        return o.toString();
    }

    static String beautify(String src) throws FormatException {
        List<Tok> toks = lex(src);
        StringBuilder o = new StringBuilder();
        ArrayDeque<Boolean> stack = new ArrayDeque<Boolean>();
        int sub = 0;
        String clause = "";
        boolean between = false, forceNl = false, forceSpace = false;
        for (int k = 0; k < toks.size(); k++) {
            Tok t = toks.get(k);
            String up = t.word ? t.t.toUpperCase() : "";
            boolean plainParen = !stack.isEmpty() && !stack.peek();
            if (t.comment) {
                if (t.t.startsWith("--")) {
                    if (o.length() > 0 && o.charAt(o.length() - 1) != '\n') o.append(' ');
                    o.append(t.t); forceNl = true;
                } else { space(o, t.ws || forceSpace); o.append(t.t); }
                forceSpace = false;
                continue;
            }
            if (forceNl) { nl(o, sub * 4); forceNl = false; }
            if (!plainParen && !t.t.startsWith("'")) {
                String kw = major(toks, k);
                if (kw != null) {
                    nl(o, sub * 4);
                    o.append(kw); clause = kw;
                    k += kw.split(" ").length - 1;
                    forceSpace = true; between = false;
                    continue;
                }
                if ((up.equals("AND") || up.equals("OR")) && (clause.equals("WHERE") || clause.equals("HAVING") || clause.endsWith("JOIN"))) {
                    if (up.equals("AND") && between) { between = false; space(o, true); o.append("AND"); continue; }
                    nl(o, sub * 4 + 2); o.append(up); forceSpace = true; continue;
                }
            }
            if (up.equals("BETWEEN")) between = true;
            if (t.t.equals(",")) {
                o.append(',');
                if (!plainParen && !clause.equals("VALUES") || (!plainParen && stack.isEmpty() && clause.equals("VALUES"))) nl(o, sub * 4 + 4);
                else forceSpace = true;
                continue;
            }
            if (t.t.equals(";")) {
                o.append(';'); o.append("\n\n"); stack.clear(); sub = 0; clause = ""; continue;
            }
            if (t.t.equals("(")) {
                boolean isSub = k + 1 < toks.size() && ("SELECT".equalsIgnoreCase(toks.get(k + 1).t) || "WITH".equalsIgnoreCase(toks.get(k + 1).t));
                if (!(o.length() == 0 || o.charAt(o.length() - 1) == '\n') && (t.ws || forceSpace)) space(o, true);
                o.append('(');
                stack.push(isSub);
                if (isSub) sub++;
                forceSpace = false;
                continue;
            }
            if (t.t.equals(")")) {
                boolean isSub = !stack.isEmpty() && stack.pop();
                if (isSub) { sub = Math.max(0, sub - 1); nl(o, sub * 4); }
                o.append(')');
                forceSpace = false;
                continue;
            }
            space(o, t.ws || forceSpace);
            forceSpace = false;
            o.append(t.word && KW.contains(up) ? up : t.t);
        }
        return o.toString().trim();
    }

    private static void space(StringBuilder o, boolean want) {
        if (!want || o.length() == 0) return;
        char l = o.charAt(o.length() - 1);
        if (l != ' ' && l != '\n' && l != '(') o.append(' ');
    }

    private static void nl(StringBuilder o, int indent) {
        while (o.length() > 0 && o.charAt(o.length() - 1) == ' ') o.setLength(o.length() - 1);
        if (o.length() > 0 && o.charAt(o.length() - 1) != '\n') o.append('\n');
        for (int i = 0; i < indent; i++) o.append(' ');
    }

    private static String w(List<Tok> t, int i) { return i < t.size() && t.get(i).word ? t.get(i).t.toUpperCase() : ""; }

    /** Returns the (possibly multi-word) major keyword starting at k or null. */
    private static String major(List<Tok> t, int k) {
        String a = w(t, k);
        if (a.isEmpty()) return null;
        if (SINGLE_MAJOR.contains(a)) return a;
        if ((a.equals("GROUP") || a.equals("ORDER")) && w(t, k + 1).equals("BY")) return a + " BY";
        if (a.equals("UNION")) return w(t, k + 1).equals("ALL") ? "UNION ALL" : "UNION";
        if (a.equals("INSERT") && w(t, k + 1).equals("INTO")) return "INSERT INTO";
        if (a.equals("DELETE")) return w(t, k + 1).equals("FROM") ? "DELETE FROM" : "DELETE";
        if (a.equals("JOIN")) return "JOIN";
        if (a.equals("LEFT") || a.equals("RIGHT") || a.equals("FULL") || a.equals("INNER") || a.equals("CROSS") || a.equals("NATURAL")) {
            int j = k + 1;
            String x = w(t, j);
            if (x.equals("OUTER")) { j++; x = w(t, j); }
            if (x.equals("JOIN")) {
                StringBuilder b = new StringBuilder(a);
                for (int q = k + 1; q <= j; q++) b.append(' ').append(w(t, q));
                return b.toString();
            }
        }
        return null;
    }
}
