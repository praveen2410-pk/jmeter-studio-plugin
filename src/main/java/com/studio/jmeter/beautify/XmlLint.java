package com.studio.jmeter.beautify;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Tag-stack checker for XML and (leniently) HTML. */
final class XmlLint {
    private static final Pattern ENT = Pattern.compile("&(#\\d+|#x[0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]*);");
    private static final Set<String> VOID = new HashSet<String>(Arrays.asList("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr"));
    private final String s;
    private final int n;
    private final boolean html;
    private final List<Issue> out;
    private final ArrayDeque<String[]> stack = new ArrayDeque<String[]>(); // name, start

    private XmlLint(String s, boolean html, List<Issue> out) { this.s = s; this.n = s.length(); this.html = html; this.out = out; }

    static void lint(String s, boolean html, List<Issue> out) { new XmlLint(s, html, out).run(); }

    private static boolean nameStart(char c) { return Character.isLetter(c) || c == '_' || c == ':'; }

    private static boolean nameChar(char c) { return Character.isLetterOrDigit(c) || c == '_' || c == ':' || c == '-' || c == '.'; }

    private String norm(String name) { return html ? name.toLowerCase() : name; }

    private void run() {
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '<') {
                if (s.startsWith("<!--", i)) {
                    int e = s.indexOf("-->", i + 4);
                    if (e < 0) { out.add(Issue.error(i, i + 4, "Comment is never closed").withFix("Add '-->' at the end", n, n, "-->")); return; }
                    i = e + 3; continue;
                }
                if (s.startsWith("<![CDATA[", i)) {
                    int e = s.indexOf("]]>", i);
                    if (e < 0) { out.add(Issue.error(i, i + 9, "CDATA section is never closed").withFix("Add ']]>' at the end", n, n, "]]>")); return; }
                    i = e + 3; continue;
                }
                if (s.startsWith("<?", i)) {
                    int e = s.indexOf("?>", i);
                    if (e < 0) { out.add(Issue.error(i, i + 2, "Processing instruction is never closed").withFix("Add '?>'", n, n, "?>")); return; }
                    i = e + 2; continue;
                }
                if (s.startsWith("<!", i)) { int e = s.indexOf('>', i); if (e < 0) return; i = e + 1; continue; }
                if (i + 1 < n && s.charAt(i + 1) == '/') {
                    int e = s.indexOf('>', i);
                    if (e < 0) { out.add(Issue.error(i, i + 2, "Closing tag is not finished").withFix("Add '>'", n, n, ">")); return; }
                    close(s.substring(i + 2, e).trim(), i, e + 1);
                    i = e + 1; continue;
                }
                if (i + 1 < n && nameStart(s.charAt(i + 1))) { i = open(i); if (i < 0) return; continue; }
                if (!html) out.add(Issue.error(i, i + 1, "Unescaped '<' inside text").withFix("Replace with &lt;", i, i + 1, "&lt;"));
                i++; continue;
            }
            if (c == '&' && !html) {
                java.util.regex.Matcher m = ENT.matcher(s);
                m.region(i, n);
                if (!m.lookingAt()) out.add(Issue.error(i, i + 1, "Unescaped '&' - use &amp;").withFix("Replace with &amp;", i, i + 1, "&amp;"));
            }
            i++;
        }
        while (!stack.isEmpty()) {
            String[] t = stack.pop();
            int st = Integer.parseInt(t[1]);
            out.add(Issue.error(st, Math.min(n, st + t[0].length() + 1), "<" + t[0] + "> is never closed").withFix("Add </" + t[0] + "> at the end", n, n, "</" + t[0] + ">"));
        }
    }

    private int open(int start) {
        int i = start + 1, ns = i;
        while (i < n && nameChar(s.charAt(i))) i++;
        String name = norm(s.substring(ns, i));
        boolean selfClose = false;
        while (true) {
            while (i < n && Character.isWhitespace(s.charAt(i))) i++;
            if (i >= n) { out.add(Issue.error(start, start + 1 + name.length(), "Tag <" + name + "> is not finished").withFix("Add '>' at the end", n, n, ">")); return -1; }
            char c = s.charAt(i);
            if (c == '>') { i++; break; }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '>') { selfClose = true; i += 2; break; }
            if (c == '<') { out.add(Issue.error(start, start + 1 + name.length(), "Tag <" + name + "> is missing its closing '>'").withFix("Insert '>'", i, i, ">")); break; }
            int as = i;
            while (i < n && nameChar(s.charAt(i))) i++;
            if (i == as) { out.add(Issue.error(i, i + 1, "Unexpected character '" + c + "' inside tag <" + name + ">")); return -1; }
            String attr = s.substring(as, i);
            int save = i;
            while (i < n && Character.isWhitespace(s.charAt(i))) i++;
            if (i < n && s.charAt(i) == '=') {
                i++;
                while (i < n && Character.isWhitespace(s.charAt(i))) i++;
                if (i < n && (s.charAt(i) == '"' || s.charAt(i) == '\'')) {
                    char q = s.charAt(i);
                    int e = s.indexOf(q, i + 1);
                    if (e < 0) { out.add(Issue.error(i, i + 1, "Attribute value of '" + attr + "' is not closed")); return -1; }
                    i = e + 1;
                } else {
                    int vs = i;
                    while (i < n && !Character.isWhitespace(s.charAt(i)) && s.charAt(i) != '>' && !(s.charAt(i) == '/' && i + 1 < n && s.charAt(i + 1) == '>')) i++;
                    if (!html && i > vs) out.add(Issue.error(vs, i, "Attribute '" + attr + "' value must be in quotes").withFix("Add quotes", vs, i, "\"" + s.substring(vs, i) + "\""));
                }
            } else i = save;
        }
        if (selfClose || (html && VOID.contains(name))) return i;
        if (html && (name.equals("script") || name.equals("style"))) {
            int e = s.toLowerCase().indexOf("</" + name, i);
            return e < 0 ? n : e;
        }
        stack.push(new String[]{name, String.valueOf(start)});
        return i;
    }

    private void close(String rawName, int start, int end) {
        String name = norm(rawName);
        if (stack.isEmpty()) {
            out.add(Issue.error(start, end, "Unexpected closing tag </" + rawName + "> - nothing is open").withFix("Remove this tag", start, end, ""));
            return;
        }
        if (stack.peek()[0].equals(name)) { stack.pop(); return; }
        boolean deeper = false;
        for (String[] t : stack) if (t[0].equals(name)) { deeper = true; break; }
        if (deeper) {
            while (!stack.peek()[0].equals(name)) {
                String miss = stack.pop()[0];
                out.add(Issue.error(start, end, "Missing closing tag </" + miss + "> before </" + rawName + ">").withFix("Insert </" + miss + ">", start, start, "</" + miss + ">"));
            }
            stack.pop();
        } else {
            String top = stack.pop()[0];
            out.add(Issue.error(start, end, "Closing tag </" + rawName + "> does not match <" + top + ">").withFix("Change to </" + top + ">", start, end, "</" + top + ">"));
        }
    }
}
