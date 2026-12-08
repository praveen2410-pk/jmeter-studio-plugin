package com.studio.jmeter.vars;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Column-oriented test-data CSV: row 1 = variable names, rows below = that variable's values.
 * Used for the CSV Data Set Config that the parameterization dialog maintains next to the script.
 */
public final class CsvColumns {
    private final Map<String, List<String>> cols = new LinkedHashMap<String, List<String>>();

    public List<String> names() { return new ArrayList<String>(cols.keySet()); }

    public List<String> values(String name) { List<String> v = cols.get(name); return v == null ? new ArrayList<String>() : v; }

    public boolean has(String name) { return cols.containsKey(name); }

    /** New variable: adds the column. Existing variable: overwrite=true replaces its values, else appends values not already present. */
    public void put(String name, List<String> values, boolean overwrite) {
        List<String> cur = cols.get(name);
        if (cur == null || overwrite) { cols.put(name, new ArrayList<String>(values)); return; }
        for (String v : values) if (!cur.contains(v)) cur.add(v);
    }

    public static CsvColumns load(File f) throws IOException {
        CsvColumns c = new CsvColumns();
        if (!f.exists()) return c;
        List<List<String>> rows = parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        if (rows.isEmpty()) return c;
        List<String> header = rows.get(0);
        for (String h : header) c.cols.put(h, new ArrayList<String>());
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            for (int k = 0; k < header.size() && k < row.size(); k++) c.cols.get(header.get(k)).add(row.get(k));
        }
        for (List<String> v : c.cols.values()) while (!v.isEmpty() && v.get(v.size() - 1).isEmpty()) v.remove(v.size() - 1);
        return c;
    }

    public void save(File f) throws IOException {
        int max = 0;
        for (List<String> v : cols.values()) max = Math.max(max, v.size());
        StringBuilder b = new StringBuilder();
        boolean first = true;
        for (String n : cols.keySet()) { if (!first) b.append(','); b.append(q(n)); first = false; }
        b.append('\n');
        for (int r = 0; r < max; r++) {
            first = true;
            for (List<String> v : cols.values()) { if (!first) b.append(','); b.append(r < v.size() ? q(v.get(r)) : ""); first = false; }
            b.append('\n');
        }
        Files.write(f.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** True when columns do not all hold the same number of values. */
    public boolean ragged() {
        int size = -1;
        for (List<String> v : cols.values()) { if (size < 0) size = v.size(); else if (v.size() != size) return true; }
        return false;
    }

    private static String q(String s) {
        return s.contains(",") || s.contains("\"") || s.contains("\n") || s.startsWith(" ") || s.endsWith(" ") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    static List<List<String>> parse(String t) {
        List<List<String>> rows = new ArrayList<List<String>>();
        List<String> row = new ArrayList<String>();
        StringBuilder f = new StringBuilder();
        boolean inQ = false;
        t = t.replace("\r\n", "\n");
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (inQ) {
                if (c == '"') { if (i + 1 < t.length() && t.charAt(i + 1) == '"') { f.append('"'); i++; } else inQ = false; }
                else f.append(c);
            } else if (c == '"') inQ = true;
            else if (c == ',') { row.add(f.toString()); f.setLength(0); }
            else if (c == '\n') { row.add(f.toString()); f.setLength(0); rows.add(row); row = new ArrayList<String>(); }
            else f.append(c);
        }
        if (f.length() > 0 || !row.isEmpty()) { row.add(f.toString()); rows.add(row); }
        return rows;
    }
}
