package com.studio.jmeter.beautify;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Tolerant JSON parser that keeps character offsets and JSONPaths for every value.
 * It accepts JMeter expressions such as ${var} or ${__time()} as bare values / keys,
 * so request bodies containing variables can still be formatted and inspected.
 */
public final class Json {
    public enum Type { OBJECT, ARRAY, STRING, NUMBER, LITERAL, EXPR }

    public static final class Node {
        public Type type;
        public int start, end;            // value span [start,end)
        public int keyStart = -1, keyEnd = -1; // key span (object members only)
        public String key;                // member key (unquoted) or null
        public String path;               // JSONPath of this value
        public Node parent;
        public final List<Node> children = new ArrayList<Node>();

        public boolean isContainer() { return type == Type.OBJECT || type == Type.ARRAY; }
    }

    private static final Pattern NUM = Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?");
    private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final String DELIMS = ",]} \t\r\n:";

    private final String s;
    private int i;

    private Json(String s) { this.s = s; }

    public static Node parse(String text) throws FormatException {
        Json p = new Json(text);
        p.ws();
        Node root = p.value(null, "$");
        p.ws();
        if (p.i < text.length()) throw p.err("Unexpected content after JSON value");
        return root;
    }

    public static String beautify(String text, String indent) throws FormatException {
        Node r = parse(text);
        StringBuilder sb = new StringBuilder();
        write(r, text, sb, indent, 0, true);
        return sb.toString();
    }

    public static String minify(String text) throws FormatException {
        Node r = parse(text);
        StringBuilder sb = new StringBuilder();
        write(r, text, sb, "", 0, false);
        return sb.toString();
    }

    /** Finds the node that best matches the selection [a,b). */
    public static Node locate(Node root, int a, int b) {
        Node cur = root;
        while (cur.isContainer()) {
            Node hit = null;
            int overlaps = 0;
            for (Node ch : cur.children) {
                int s0 = ch.keyStart >= 0 ? ch.keyStart : ch.start;
                boolean overlap = (a == b) ? (a >= s0 && a <= ch.end) : (a < ch.end && b > s0);
                if (overlap) { overlaps++; hit = ch; }
            }
            if (overlaps != 1) break;
            if (hit.keyStart >= 0 && a >= hit.keyStart && b <= hit.keyEnd) return hit;
            if (a >= hit.start && b <= hit.end) { cur = hit; continue; }
            return hit;
        }
        return cur;
    }

    // ---------------------------------------------------------------- writer
    private static void write(Node n, String t, StringBuilder sb, String ind, int lvl, boolean pretty) {
        if (!n.isContainer()) { sb.append(t, n.start, n.end); return; }
        char o = n.type == Type.OBJECT ? '{' : '[';
        char c = n.type == Type.OBJECT ? '}' : ']';
        if (n.children.isEmpty()) { sb.append(o).append(c); return; }
        sb.append(o);
        for (int k = 0; k < n.children.size(); k++) {
            Node ch = n.children.get(k);
            if (k > 0) sb.append(',');
            if (pretty) { sb.append('\n'); rep(sb, ind, lvl + 1); }
            if (n.type == Type.OBJECT) sb.append(t, ch.keyStart, ch.keyEnd).append(pretty ? ": " : ":");
            write(ch, t, sb, ind, lvl + 1, pretty);
        }
        if (pretty) { sb.append('\n'); rep(sb, ind, lvl); }
        sb.append(c);
    }

    private static void rep(StringBuilder sb, String s, int n) { for (int k = 0; k < n; k++) sb.append(s); }

    // ---------------------------------------------------------------- parser
    private FormatException err(String m) {
        int line = 1, col = 1;
        for (int k = 0; k < Math.min(i, s.length()); k++) {
            if (s.charAt(k) == '\n') { line++; col = 1; } else col++;
        }
        return new FormatException(m + " (line " + line + ", column " + col + ")", Math.min(i, s.length()));
    }

    private void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }

    private boolean peek(char c) { return i < s.length() && s.charAt(i) == c; }

    private Node value(Node parent, String path) throws FormatException {
        ws();
        if (i >= s.length()) throw err("Unexpected end of input");
        char c = s.charAt(i);
        Node n = new Node();
        n.parent = parent;
        n.path = path;
        n.start = i;
        if (c == '{') {
            n.type = Type.OBJECT;
            i++;
            ws();
            if (peek('}')) {
                i++;
            } else {
                while (true) {
                    ws();
                    int ks = i;
                    String key;
                    if (peek('"')) {
                        int e = stringEnd();
                        key = s.substring(ks + 1, e - 1);
                        i = e;
                    } else if (s.startsWith("${", i)) {
                        int e = exprEnd(i);
                        key = s.substring(ks, e);
                        i = e;
                    } else {
                        throw err("Expected property name");
                    }
                    int ke = i;
                    ws();
                    if (!peek(':')) throw err("Expected ':' after property name");
                    i++;
                    Node ch = value(n, path + member(key));
                    ch.key = key;
                    ch.keyStart = ks;
                    ch.keyEnd = ke;
                    n.children.add(ch);
                    ws();
                    if (peek(',')) { i++; continue; }
                    if (peek('}')) { i++; break; }
                    throw err("Expected ',' or '}'");
                }
            }
        } else if (c == '[') {
            n.type = Type.ARRAY;
            i++;
            ws();
            if (peek(']')) {
                i++;
            } else {
                int idx = 0;
                while (true) {
                    Node ch = value(n, path + "[" + idx++ + "]");
                    n.children.add(ch);
                    ws();
                    if (peek(',')) { i++; continue; }
                    if (peek(']')) { i++; break; }
                    throw err("Expected ',' or ']'");
                }
            }
        } else if (c == '"') {
            n.type = Type.STRING;
            i = stringEnd();
        } else if (s.startsWith("${", i)) {
            n.type = Type.EXPR;
            i = exprEnd(i);
        } else {
            int st = i;
            while (i < s.length() && DELIMS.indexOf(s.charAt(i)) < 0) i++;
            String tok = s.substring(st, i);
            if (tok.isEmpty()) throw err("Unexpected character '" + c + "'");
            if (NUM.matcher(tok).matches()) n.type = Type.NUMBER;
            else if (tok.equals("true") || tok.equals("false") || tok.equals("null")) n.type = Type.LITERAL;
            else { i = st; throw err("Invalid value '" + tok + "'"); }
        }
        n.end = i;
        return n;
    }

    private int stringEnd() throws FormatException {
        int j = i + 1;
        while (j < s.length()) {
            char ch = s.charAt(j);
            if (ch == '\\') { j += 2; continue; }
            if (ch == '"') return j + 1;
            j++;
        }
        throw err("Unterminated string");
    }

    /** End of an unquoted JMeter expression like ${a}${b}text, honouring nested braces. */
    private int exprEnd(int from) throws FormatException {
        int j = from;
        while (j < s.length()) {
            if (s.startsWith("${", j)) {
                int d = 0;
                j++; // skip '$'
                do {
                    char x = s.charAt(j);
                    if (x == '{') d++; else if (x == '}') d--;
                    j++;
                } while (d > 0 && j < s.length());
                if (d > 0) { i = from; throw err("Unterminated ${ expression"); }
            } else if (DELIMS.indexOf(s.charAt(j)) >= 0) {
                break;
            } else {
                j++;
            }
        }
        return j;
    }

    private static String member(String key) {
        if (IDENT.matcher(key).matches()) return "." + key;
        return "['" + key.replace("\\", "\\\\").replace("'", "\\'") + "']";
    }
}
