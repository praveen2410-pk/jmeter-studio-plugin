package com.studio.jmeter.beautify;

import com.studio.jmeter.beautify.Beautifier.Language;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** Finds every syntax problem (with automatic fixes where they are safe) for all supported languages. */
public final class Linter {
    private Linter() { }

    public static List<Issue> lint(String text, Language lang) {
        List<Issue> out = new ArrayList<Issue>();
        switch (lang) {
            case JSON: JsonLint.lint(text, out); break;
            case XML:
                XmlLint.lint(text, false, out);
                if (out.isEmpty()) {
                    try { MarkupFormatter.validateXml(text); }
                    catch (FormatException e) { int o = Math.max(0, Math.min(text.length(), e.offset)); out.add(Issue.error(o, Math.min(text.length(), o + 1), e.getMessage())); }
                }
                break;
            case HTML: XmlLint.lint(text, true, out); break;
            case SQL: BracketScan.scan(text, BracketScan.SQL, out); break;
            case GRAPHQL: BracketScan.scan(text, BracketScan.GQL, out); break;
            case JAVASCRIPT: case GROOVY: {
                char[] masked = BracketScan.scan(text, BracketScan.CODE, out);
                semicolons(text, new String(masked), lang == Language.GROOVY, out);
                break;
            }
            case YAML: yaml(text, out); break;
            case CSV: csv(text, out); break;
            default: break;
        }
        Collections.sort(out, new Comparator<Issue>() { public int compare(Issue a, Issue b) { return a.start - b.start; } });
        return out;
    }

    /** One pass: applies every non-overlapping automatic fix (last position first so offsets stay valid). */
    public static String applyAll(String text, List<Issue> issues, boolean includeWarnings) {
        List<Issue> fx = new ArrayList<Issue>();
        for (Issue is : issues) if (is.fixable() && (includeWarnings || !is.warning)) fx.add(is);
        // same insertion point: the innermost construct (largest start) must be written first
        Collections.sort(fx, new Comparator<Issue>() {
            public int compare(Issue a, Issue b) { return a.fixStart != b.fixStart ? a.fixStart - b.fixStart : b.start - a.start; }
        });
        String t = text;
        int lastStart = Integer.MAX_VALUE;
        for (int k = fx.size() - 1; k >= 0; k--) {
            Issue is = fx.get(k);
            if (is.fixEnd > lastStart) continue;   // overlaps an edit already applied - handled by the next pass
            t = is.apply(t);
            lastStart = is.fixStart;
        }
        return t;
    }

    /** Repeats lint + applyAll until nothing fixable is left (max 8 passes). */
    public static String fixAll(String text, Language lang, boolean includeWarnings) {
        String t = text;
        for (int pass = 0; pass < 8; pass++) {
            List<Issue> is = lint(t, lang);
            String next = applyAll(t, is, includeWarnings);
            if (next.equals(t)) break;
            t = next;
        }
        return t;
    }

    // ------------------------------------------------------------ semicolons
    private static final Pattern HEADER = Pattern.compile("^(if|for|while|switch|catch|else|try|finally|do|case|default|class|interface|enum|import|package|@)\\b.*|^@.*");

    private static void semicolons(String text, String masked, boolean groovy, List<Issue> out) {
        String[] lines = masked.split("\n", -1);
        int[] offs = new int[lines.length];
        int pos = 0;
        for (int k = 0; k < lines.length; k++) { offs[k] = pos; pos += lines[k].length() + 1; }
        int depth = 0;
        for (int k = 0; k < lines.length; k++) {
            String raw = lines[k];
            int before = depth;
            for (int q = 0; q < raw.length(); q++) { char c = raw.charAt(q); if (c == '(' || c == '[') depth++; else if (c == ')' || c == ']') depth = Math.max(0, depth - 1); }
            String t = raw.trim();
            if (t.isEmpty() || depth > 0 || before > 0) continue;
            char last = t.charAt(t.length() - 1);
            if ("{},;([:+-*/=&|?.<>!%^~\\".indexOf(last) >= 0) continue;
            if (t.startsWith("}") && !t.matches("^\\}\\s*(else|catch|finally).*")) { if (!t.endsWith(")")) continue; else continue; }
            String next = "";
            for (int j = k + 1; j < lines.length; j++) if (!lines[j].trim().isEmpty()) { next = lines[j].trim(); break; }
            if (HEADER.matcher(t).matches() && (last == ')' || t.matches("^(else|try|finally|do)$") || t.startsWith("import") || t.startsWith("package") || t.startsWith("@")
                    || t.startsWith("class") || t.startsWith("interface") || t.startsWith("enum") || t.matches("^(case|default)\\b.*"))) continue;
            if (last == ')' && next.startsWith("{")) continue;
            if (next.startsWith(".") || next.startsWith("&&") || next.startsWith("||") || next.startsWith("?") || next.startsWith(":") || next.startsWith(")")
                    || next.startsWith("]") || next.startsWith(",") || next.startsWith("+ ") || next.startsWith("*")) continue;
            int lastIdx = raw.length() - 1;
            while (lastIdx >= 0 && Character.isWhitespace(raw.charAt(lastIdx))) lastIdx--;
            int at = offs[k] + lastIdx + 1;
            out.add(Issue.warn(at - 1, at, groovy ? "Missing ';' at the end of the statement (optional in Groovy - skip it if you do not use semicolons)" : "Missing ';' at the end of the statement")
                    .withFix("Add ';'", at, at, ";"));
        }
    }

    // ----------------------------------------------------------------- YAML
    private static void yaml(String text, List<Issue> out) {
        int off = 0;
        for (String l : text.split("\n", -1)) {
            int k = 0;
            while (k < l.length() && (l.charAt(k) == ' ' || l.charAt(k) == '\t')) k++;
            if (l.substring(0, k).indexOf('\t') >= 0)
                out.add(Issue.error(off, off + k, "Tab used for indentation - YAML only allows spaces").withFix("Replace tabs with spaces", off, off + k, l.substring(0, k).replace("\t", "  ")));
            String body = l.trim();
            if (!body.startsWith("#")) {
                int q = 0;
                for (int i = 0; i < body.length(); i++) if (body.charAt(i) == '"' && (i == 0 || body.charAt(i - 1) != '\\')) q++;
                if (q % 2 == 1 && !body.endsWith("|") && !body.endsWith(">")) out.add(Issue.error(off + k, off + l.length(), "Double quote is not closed on this line"));
                if (body.matches("^[\\w.-]+:[^\\s/].*") && !body.matches("^\\w+://.*"))
                    out.add(Issue.warn(off + k, off + l.length(), "Missing space after ':' (key:value is read as one text value)")
                            .withFix("Add a space after ':'", off + k + body.indexOf(':') + 1, off + k + body.indexOf(':') + 1, " "));
            }
            off += l.length() + 1;
        }
    }

    // ------------------------------------------------------------------ CSV
    private static void csv(String text, List<Issue> out) {
        char d = TextFormatters.delimiter(text);
        int n = text.length(), i = 0, rowStart = 0, fields = 1, expected = -1, rowNo = 0;
        boolean inQ = false;
        while (i <= n) {
            char c = i < n ? text.charAt(i) : '\n';
            if (inQ) {
                if (c == '"' && i < n) { if (i + 1 < n && text.charAt(i + 1) == '"') i++; else inQ = false; }
                else if (i >= n) { out.add(Issue.error(rowStart, Math.min(n, rowStart + 1), "Quoted field is never closed").withFix("Add \" at the end", n, n, "\"")); return; }
            } else if (c == '"') inQ = true;
            else if (c == d) fields++;
            else if (c == '\n') {
                int end = i;
                if (end > rowStart && text.charAt(end - 1) == '\r') end--;
                if (end > rowStart || i < n) {
                    if (end > rowStart) {
                        rowNo++;
                        if (expected < 0) expected = fields;
                        else if (fields != expected) {
                            Issue is = Issue.error(rowStart, end, "Row " + rowNo + " has " + fields + " columns but the header row has " + expected);
                            if (fields < expected) {
                                StringBuilder pad = new StringBuilder();
                                for (int p = fields; p < expected; p++) pad.append(d);
                                is = is.withFix("Add " + (expected - fields) + " empty column(s)", end, end, pad.toString());
                            }
                            out.add(is);
                        }
                    }
                }
                rowStart = i + 1; fields = 1;
            }
            i++;
        }
    }
}
