package com.studio.jmeter.beautify;

import java.util.ArrayList;
import java.util.List;

/** GraphQL document formatter: one selection per line, nested selection sets indented. */
final class GraphQlFormatter {
    private static final class Tok { String t; boolean ws; }

    private static List<Tok> lex(String s) throws FormatException {
        List<Tok> out = new ArrayList<Tok>();
        int n = s.length(), i = 0;
        boolean ws = false;
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == ',') { ws = true; if (c == ',') { Tok t = new Tok(); t.t = ","; t.ws = false; out.add(t); } i++; continue; }
            Tok t = new Tok();
            t.ws = ws; ws = false;
            if (c == '#') { int e = s.indexOf('\n', i); if (e < 0) e = n; t.t = s.substring(i, e).trim(); i = e; }
            else if (s.startsWith("\"\"\"", i)) {
                int e = s.indexOf("\"\"\"", i + 3);
                if (e < 0) throw new FormatException("Unterminated block string", i);
                t.t = s.substring(i, e + 3); i = e + 3;
            } else if (c == '"') {
                int j = i + 1;
                while (j < n && s.charAt(j) != '"') { if (s.charAt(j) == '\\') j++; j++; }
                if (j >= n) throw new FormatException("Unterminated string", i);
                t.t = s.substring(i, j + 1); i = j + 1;
            } else if (s.startsWith("...", i)) { t.t = "..."; i += 3; }
            else if ("{}()[]:=!@|&$".indexOf(c) >= 0) { t.t = String.valueOf(c); i++; }
            else {
                int j = i;
                while (j < n && !Character.isWhitespace(s.charAt(j)) && ",{}()[]:=!@|&$\"#".indexOf(s.charAt(j)) < 0
                        && !s.startsWith("...", j)) j++;
                if (j == i) j = i + 1;
                t.t = s.substring(i, j); i = j;
            }
            out.add(t);
        }
        return out;
    }

    static String beautify(String src) throws FormatException {
        List<Tok> toks = lex(src);
        int brace = 0, paren = 0, inlineObj = 0;
        StringBuilder o = new StringBuilder();
        String prev = null, prev2 = null;
        boolean atStart = true;
        for (int k = 0; k < toks.size(); k++) {
            Tok tk = toks.get(k);
            String t = tk.t;
            boolean inSel = brace > 0 && paren == 0 && inlineObj == 0;
            if (t.equals(",")) { if (paren > 0 || inlineObj > 0) { o.append(", "); } continue; }
            if (t.startsWith("#")) {
                if (!atStart) o.append(' ');
                else indent(o, brace);
                o.append(t).append('\n'); atStart = true; prev2 = prev; prev = t; continue;
            }
            if (t.equals("{")) {
                if (paren > 0 || inlineObj > 0) { o.append(o.length() > 0 && o.charAt(o.length() - 1) != '(' && o.charAt(o.length() - 1) != ' ' && o.charAt(o.length() - 1) != '[' ? " {" : "{").append(' '); inlineObj++; }
                else { if (!atStart) o.append(' '); else indent(o, brace); o.append("{\n"); brace++; atStart = true; }
            } else if (t.equals("}")) {
                if (inlineObj > 0) { trimSpace(o); o.append(" }"); inlineObj--; }
                else {
                    if (brace == 0) throw new FormatException("Unexpected '}'", 0);
                    brace--;
                    if (!atStart) o.append('\n');
                    indent(o, brace); o.append("}\n"); atStart = true;
                }
            } else if (t.equals("(")) { paren++; trimSpace(o); o.append('('); atStart = false; }
            else if (t.equals(")")) { paren = Math.max(0, paren - 1); trimSpace(o); o.append(')'); atStart = false; }
            else if (t.equals("[")) { if (!atStart && prev != null && (prev.equals(":") || prev.equals("="))) o.append(' '); o.append('['); atStart = false; }
            else if (t.equals("]")) { trimSpace(o); o.append(']'); atStart = false; }
            else if (t.equals(":")) { trimSpace(o); o.append(": "); atStart = false; }
            else if (t.equals("!")) { trimSpace(o); o.append('!'); atStart = false; }
            else if (t.equals("=")) { trimSpace(o); o.append(" = "); atStart = false; }
            else if (t.equals("$") || t.equals("@") || t.equals("...")) {
                boolean cont = prev != null && (prev.equals(":") || prev.equals("=") || prev.equals("(") || prev.equals("[")
                        || prev.equals("$") || (prev.equals("{") && (inlineObj > 0)));
                boolean newSel = inSel && !cont && prev != null && !t.equals("@") && !isOpener(prev);
                if (t.equals("@") && inSel && !atStart) o.append(' ');
                else if (newSel && !atStart) o.append('\n');
                if (newSel || atStart) { if (o.length() == 0 || o.charAt(o.length() - 1) == '\n') indent(o, brace); }
                else if (!cont && !t.equals("@")) { if (o.length() > 0 && " (\n[".indexOf(o.charAt(o.length() - 1)) < 0) o.append(' '); }
                o.append(t); atStart = false;
            } else {
                boolean cont = prev != null && (prev.equals(":") || prev.equals("$") || prev.equals("@") || prev.equals("...")
                        || prev.equals("=") || (prev.equals("on") && "...".equals(prev2)));
                boolean newSel = inSel && !cont && prev != null && !isOpener(prev);
                if (newSel) {
                    if (!atStart) o.append('\n');
                    indent(o, brace);
                } else if (atStart) {
                    indent(o, brace);
                } else if (!cont && o.length() > 0 && " (\n[".indexOf(o.charAt(o.length() - 1)) < 0) {
                    o.append(' ');
                }
                o.append(t); atStart = false;
            }
            prev2 = prev; prev = t;
        }
        if (brace != 0 || paren != 0) throw new FormatException("Unbalanced braces/parentheses", src.length());
        return o.toString().trim();
    }

    private static boolean isOpener(String p) { return p.equals("{") || p.equals("(") || p.equals("["); }

    private static void indent(StringBuilder o, int lvl) { for (int k = 0; k < lvl; k++) o.append("  "); }

    private static void trimSpace(StringBuilder o) { while (o.length() > 0 && o.charAt(o.length() - 1) == ' ') o.setLength(o.length() - 1); }

    static String minify(String src) throws FormatException {
        List<Tok> toks = lex(src);
        StringBuilder o = new StringBuilder();
        String prev = null;
        for (Tok tk : toks) {
            if (tk.t.startsWith("#") || tk.t.equals(",")) continue;
            boolean word = Character.isLetterOrDigit(tk.t.charAt(0)) || tk.t.charAt(0) == '_' || tk.t.charAt(0) == '"';
            boolean prevWord = prev != null && (Character.isLetterOrDigit(prev.charAt(prev.length() - 1)) || prev.charAt(prev.length() - 1) == '_' || prev.endsWith("\""));
            if (word && prevWord) o.append(' ');
            o.append(tk.t);
            prev = tk.t;
        }
        return o.toString();
    }

    static void validate(String src) throws FormatException {
        List<Tok> toks = lex(src);
        int b = 0, p = 0, br = 0;
        for (Tok t : toks) {
            if (t.t.equals("{")) b++; else if (t.t.equals("}")) b--;
            else if (t.t.equals("(")) p++; else if (t.t.equals(")")) p--;
            else if (t.t.equals("[")) br++; else if (t.t.equals("]")) br--;
            if (b < 0 || p < 0 || br < 0) throw new FormatException("Unbalanced '" + t.t + "'", 0);
        }
        if (b != 0 || p != 0 || br != 0) throw new FormatException("Unbalanced braces/parentheses/brackets", src.length());
    }
}
