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
 * Column-oriented test-data CSV: row 1 = variable names (when headerRow=true), rows below = values.
 * Also supports existing CSV files where variable names live only on the CSV Data Set Config element.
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
        return load(f, ',', null);
    }

    /**
     * Loads a CSV file with the given delimiter.
     * When {@code explicitHeaders} is non-null (ignoreFirstRow=false), row 0 is treated as data
     * using {@code explicitHeaders} as the column names.
     */
    public static CsvColumns load(File f, char delim, List<String> explicitHeaders) throws IOException {
        CsvColumns c = new CsvColumns();
        if (explicitHeaders != null) {
            for (String h : explicitHeaders) {
                String t = h.trim();
                if (!t.isEmpty()) c.cols.put(t, new ArrayList<String>());
            }
        }
        if (!f.exists()) return c;
        List<List<String>> rows = parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), delim);
        if (rows.isEmpty()) return c;

        List<String> header;
        int startRow;
        if (explicitHeaders != null && !explicitHeaders.isEmpty()) {
            header = c.names();
            startRow = 0;
        } else {
            header = rows.get(0);
            for (String h : header) c.cols.put(h.trim(), new ArrayList<String>());
            startRow = 1;
        }

        for (int r = startRow; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            for (int k = 0; k < header.size() && k < row.size(); k++) {
                String colName = header.get(k).trim();
                List<String> list = c.cols.get(colName);
                if (list != null) list.add(row.get(k));
            }
        }
        for (List<String> v : c.cols.values()) while (!v.isEmpty() && v.get(v.size() - 1).isEmpty()) v.remove(v.size() - 1);
        return c;
    }

    public void save(File f) throws IOException {
        save(f, ',', true);
    }

    public void save(File f, char delim, boolean writeHeader) throws IOException {
        int max = 0;
        for (List<String> v : cols.values()) max = Math.max(max, v.size());
        StringBuilder b = new StringBuilder();
        if (writeHeader) {
            boolean first = true;
            for (String n : cols.keySet()) { if (!first) b.append(delim); b.append(q(n, delim)); first = false; }
            b.append('\n');
        }
        for (int r = 0; r < max; r++) {
            boolean first = true;
            for (List<String> v : cols.values()) { if (!first) b.append(delim); b.append(r < v.size() ? q(v.get(r), delim) : ""); first = false; }
            b.append('\n');
        }
        if (f.getParentFile() != null && !f.getParentFile().exists()) f.getParentFile().mkdirs();
        Files.write(f.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** True when columns do not all hold the same number of values. */
    public boolean ragged() {
        int size = -1;
        for (List<String> v : cols.values()) { if (size < 0) size = v.size(); else if (v.size() != size) return true; }
        return false;
    }

    private static String q(String s, char delim) {
        return s.indexOf(delim) >= 0 || s.contains("\"") || s.contains("\n") || s.startsWith(" ") || s.endsWith(" ")
                ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    static List<List<String>> parse(String t) {
        return parse(t, ',');
    }

    static List<List<String>> parse(String t, char delim) {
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
            else if (c == delim) { row.add(f.toString()); f.setLength(0); }
            else if (c == '\n') { row.add(f.toString()); f.setLength(0); rows.add(row); row = new ArrayList<String>(); }
            else f.append(c);
        }
        if (f.length() > 0 || !row.isEmpty()) { row.add(f.toString()); rows.add(row); }
        return rows;
    }
}
