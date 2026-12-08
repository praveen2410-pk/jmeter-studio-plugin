package com.studio.jmeter.beautify;

import java.util.regex.Pattern;

/** Facade: beautify / minify / validate / auto-detect for all supported payload languages. */
public final class Beautifier {
    public enum Language {
        JSON("JSON", "text/json"), XML("XML", "text/xml"), SQL("SQL", "text/sql"),
        GRAPHQL("GraphQL", "text/javascript"), JAVASCRIPT("JavaScript", "text/javascript"),
        HTML("HTML", "text/html"), YAML("YAML", "text/yaml"), CSV("CSV", "text/csv"),
        GROOVY("Groovy", "text/groovy"), TEXT("Plain text", "text/plain");

        public final String label, syntax;
        Language(String label, String syntax) { this.label = label; this.syntax = syntax; }
        @Override public String toString() { return label; }
    }

    private static final Pattern SQL_START = Pattern.compile("(?is)^\\s*(select|insert\\s+into|update|delete\\s+from|with|create|alter|drop|merge|truncate)\\b.*");
    private static final Pattern SQL_BODY = Pattern.compile("(?is).*\\b(from|set|values|table|into|;)\\b?.*");
    private static final Pattern GQL_START = Pattern.compile("(?s)^\\s*(query|mutation|subscription|fragment)\\b[^{]*\\{.*");
    private static final Pattern GQL_ANON = Pattern.compile("(?s)^\\{\\s*[A-Za-z_]\\w*\\s*[({\\w@].*");
    private static final Pattern GROOVY = Pattern.compile("(?m)\\b(def\\s+\\w+|println|vars\\.|props\\.|prev\\.|ctx\\.|sampler\\.|log\\.(info|warn|debug|error))");
    private static final Pattern JS = Pattern.compile("(?m)(\\bfunction\\b|=>|\\bconst\\s+\\w|\\blet\\s+\\w|\\bvar\\s+\\w|console\\.|;\\s*$)");
    private static final Pattern YAML_LINE = Pattern.compile("^\\s*(-\\s+)?[\\w.\"'/-]+:(\\s.*)?$|^\\s*-\\s+.*$|^\\s*#.*$");

    private Beautifier() { }

    public static Language detect(String s) {
        String t = s == null ? "" : s.trim();
        if (t.isEmpty()) return Language.TEXT;
        char c = t.charAt(0);
        if (c == '{' || c == '[') {
            try { Json.parse(t); return Language.JSON; } catch (FormatException ignore) { }
            if (GQL_ANON.matcher(t).matches() && !t.contains("\":")) return Language.GRAPHQL;
            if (t.contains("\"") && t.contains(":")) return Language.JSON; // malformed JSON is still JSON
        }
        if (c == '<') {
            if (t.startsWith("<?xml")) return Language.XML;
            if (Pattern.compile("(?is)^<(!doctype\\s+html|html)\\b").matcher(t).find()) return Language.HTML;
            try { MarkupFormatter.validateXml(t); return Language.XML; } catch (FormatException ignore) { }
            return Language.HTML;
        }
        if (SQL_START.matcher(t).matches() && SQL_BODY.matcher(t).matches()) return Language.SQL;
        if (GQL_START.matcher(t).matches()) return Language.GRAPHQL;
        if (GROOVY.matcher(t).find()) return Language.GROOVY;
        if (JS.matcher(t).find() && (t.contains("{") || t.contains("=>") || t.contains(";"))) return Language.JAVASCRIPT;
        String[] lines = t.split("\\r?\\n");
        int nonEmpty = 0, yamlLike = 0;
        for (String l : lines) {
            if (l.trim().isEmpty()) continue;
            nonEmpty++;
            if (YAML_LINE.matcher(l).matches()) yamlLike++;
        }
        if (nonEmpty >= 2 && yamlLike == nonEmpty && !t.contains("{") && lines[0].contains(":")) return Language.YAML;
        if (lines.length >= 2) {
            for (char d : new char[]{',', ';', '\t', '|'}) {
                int first = count(lines[0], d);
                if (first == 0) continue;
                boolean same = true;
                for (String l : lines) if (!l.trim().isEmpty() && count(l, d) != first) { same = false; break; }
                if (same) return Language.CSV;
            }
        }
        return Language.TEXT;
    }

    private static int count(String s, char c) { int n = 0; for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++; return n; }

    public static String beautify(String text, Language l) throws FormatException {
        switch (l) {
            case JSON: return Json.beautify(text, "  ");
            case XML: return MarkupFormatter.xml(text, true);
            case HTML: return MarkupFormatter.html(text, true);
            case SQL: return SqlFormatter.beautify(text);
            case GRAPHQL: return GraphQlFormatter.beautify(text);
            case JAVASCRIPT: case GROOVY: return BraceFormatter.beautify(text);
            case YAML: return TextFormatters.yaml(text, true);
            case CSV: return TextFormatters.csv(text);
            default: return TextFormatters.text(text, true);
        }
    }

    public static String minify(String text, Language l) throws FormatException {
        switch (l) {
            case JSON: return Json.minify(text);
            case XML: return MarkupFormatter.xml(text, false);
            case HTML: return MarkupFormatter.html(text, false);
            case SQL: return SqlFormatter.minify(text);
            case GRAPHQL: return GraphQlFormatter.minify(text);
            case JAVASCRIPT: case GROOVY: return BraceFormatter.minify(text);
            case YAML: return TextFormatters.yaml(text, false);
            case CSV: return TextFormatters.csv(text);
            default: return TextFormatters.text(text, false);
        }
    }

    /** Throws {@link FormatException} describing the first syntax problem; returns normally when valid. */
    public static void validate(String text, Language l) throws FormatException {
        switch (l) {
            case JSON: Json.parse(text); break;
            case XML: MarkupFormatter.validateXml(text); break;
            case HTML: MarkupFormatter.validateHtml(text); break;
            case SQL: SqlFormatter.validate(text); break;
            case GRAPHQL: GraphQlFormatter.validate(text); break;
            case JAVASCRIPT: case GROOVY: BraceFormatter.validate(text); break;
            case YAML: TextFormatters.validateYaml(text); break;
            case CSV: TextFormatters.validateCsv(text); break;
            default: break;
        }
    }
}
