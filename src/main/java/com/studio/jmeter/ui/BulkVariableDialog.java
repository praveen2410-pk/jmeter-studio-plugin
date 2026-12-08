package com.studio.jmeter.ui;

import com.studio.jmeter.vars.VariableIndex;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.JTextComponent;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;

/**
 * Bulk Variable Creator. Input: one name per line, or "name TAB value" (copied from two Excel columns).
 * Each storage destination has different scope and lifetime, so they are not interchangeable.
 */
public final class BulkVariableDialog extends JDialog {
    private static final String[] DEST = {
        "User Defined Variables", "CSV Data Set Config", "JSR223 PreProcessor (vars.put)", "JMeter properties (user.properties)", "Extractors (from responses)"};
    private static final String[] SCOPE = {
        "Static values. Defined once at test start, shared by ALL threads, evaluated before the test runs.",
        "Test-data records. Each thread reads its own row per iteration (names become the CSV column variables).",
        "Runtime values. Set per thread each time the script runs - use for generated/computed values.",
        "Global JVM settings shared by all threads. Referenced as ${__P(name)}, not ${name}.",
        "Dynamic response values - create them from a response with the JSON Path picker (right-click > Studio > JSON Path)."};

    private final JTextArea input = new JTextArea(10, 28);
    private final JTextField prefix = new JTextField(10);
    private final JCheckBox sanitize = new JCheckBox("Sanitize names", true);
    private final JComboBox<String> dest = new JComboBox<String>(DEST);
    private final JLabel scope = new JLabel(" ");
    private final DefaultTableModel model = new DefaultTableModel(new String[]{"Name", "Expression", "Value", "Check"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTextComponent source;
    private final List<String[]> rows = new ArrayList<String[]>(); // name, value, check

    public static void open(String text, JTextComponent source) {
        BulkVariableDialog d = new BulkVariableDialog(text, source);
        d.setVisible(true);
    }

    private BulkVariableDialog(String text, JTextComponent src) {
        super(Gui.frame(), "Studio - Bulk Variable Creator", false);
        this.source = src;
        input.setText(text == null ? "" : text);
        input.setToolTipText("One name per line - or name<TAB>value (paste two Excel columns)");

        JPanel opts = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 3, 3, 3); g.anchor = GridBagConstraints.WEST; g.gridx = 0; g.gridy = 0;
        opts.add(new JLabel("Optional prefix:"), g); g.gridx = 1; opts.add(prefix, g);
        g.gridx = 0; g.gridy = 1; opts.add(new JLabel("Store in:"), g); g.gridx = 1; opts.add(dest, g);
        g.gridx = 0; g.gridy = 2; g.gridwidth = 2; opts.add(sanitize, g);
        g.gridy = 3; opts.add(scope, g);

        JPanel left = new JPanel(new BorderLayout(4, 4));
        left.add(new JLabel("Paste variable names (or name + value):"), BorderLayout.NORTH);
        left.add(new JScrollPane(input), BorderLayout.CENTER);
        left.add(opts, BorderLayout.SOUTH);

        JTable table = new JTable(model);
        JPanel right = new JPanel(new BorderLayout(4, 4));
        right.add(new JLabel("Preview:"), BorderLayout.NORTH);
        right.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT));
        btns.add(btn("Create", new Runnable() { public void run() { create(); } }));
        btns.add(btn("Copy all expressions", new Runnable() { public void run() { Gui.copy(expressions()); } }));
        btns.add(btn("Replace values in editor", new Runnable() { public void run() { replaceInEditor(); } }));
        btns.add(btn("Import CSV...", new Runnable() { public void run() { importCsv(); } }));
        btns.add(btn("Export CSV...", new Runnable() { public void run() { exportCsv(); } }));
        btns.add(btn("Close", new Runnable() { public void run() { dispose(); } }));

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));
        javax.swing.JSplitPane sp = new javax.swing.JSplitPane(javax.swing.JSplitPane.HORIZONTAL_SPLIT, left, right);
        sp.setResizeWeight(0.42);
        root.add(sp, BorderLayout.CENTER);
        root.add(btns, BorderLayout.SOUTH);
        setContentPane(root);
        setSize(920, 520);
        setLocationRelativeTo(Gui.frame());

        DocumentListener dl = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { refresh(); }
            public void removeUpdate(DocumentEvent e) { refresh(); }
            public void changedUpdate(DocumentEvent e) { refresh(); }
        };
        input.getDocument().addDocumentListener(dl);
        prefix.getDocument().addDocumentListener(dl);
        ActionListener al = new ActionListener() { public void actionPerformed(ActionEvent e) { refresh(); } };
        sanitize.addActionListener(al);
        dest.addActionListener(al);
        refresh();
    }

    private static JButton btn(String t, final Runnable r) {
        JButton b = new JButton(t);
        b.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { r.run(); } });
        return b;
    }

    private boolean isProps() { return dest.getSelectedIndex() == 3; }

    private String expr(String name) { return isProps() ? "${__P(" + name + ")}" : "${" + name + "}"; }

    private void refresh() {
        scope.setText("<html><body style='width:300px'>" + SCOPE[dest.getSelectedIndex()] + "</body></html>");
        rows.clear();
        model.setRowCount(0);
        VariableIndex ix = VariableIndex.scan();
        Set<String> existing = new HashSet<String>(ix.variableNames());
        Set<String> seen = new HashSet<String>();
        for (String line : input.getText().split("\\r?\\n")) {
            if (line.trim().isEmpty()) continue;
            String name = line, value = "";
            int tab = line.indexOf('\t');
            if (tab >= 0) { name = line.substring(0, tab); value = line.substring(tab + 1).trim(); }
            name = prefix.getText().trim() + name.trim();
            if (sanitize.isSelected()) name = name.replaceAll("\\s+", "_").replaceAll("[^A-Za-z0-9_.\\-]", "_");
            String check = "OK";
            if (!name.matches("[A-Za-z_0-9][A-Za-z_0-9.\\-]*")) check = "Invalid name";
            else if (!seen.add(name)) check = "Duplicate in list";
            else if (existing.contains(name)) check = "Already defined in plan";
            rows.add(new String[]{name, value, check});
            model.addRow(new Object[]{name, expr(name), value, check});
        }
    }

    private String expressions() {
        StringBuilder b = new StringBuilder();
        for (String[] r : rows) b.append(expr(r[0])).append('\n');
        return b.toString().trim();
    }

    private List<String[]> usable() {
        List<String[]> out = new ArrayList<String[]>();
        for (String[] r : rows) if (r[2].equals("OK") || r[2].startsWith("Already")) out.add(r);
        return out;
    }

    private static String esc(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\""); }

    private void create() {
        List<String[]> v = usable();
        if (v.isEmpty()) { Gui.error(this, "Nothing valid to create."); return; }
        try {
            int d = dest.getSelectedIndex();
            JMeterTreeNode parent = Gui.target();
            if (d == 0) {
                Arguments a = (Arguments) Gui.create("org.apache.jmeter.config.Arguments", "org.apache.jmeter.config.gui.ArgumentsPanel", "Studio Variables");
                for (String[] r : v) a.addArgument(new Argument(r[0], r[1], "="));
                Gui.add(a, parent);
            } else if (d == 1) {
                TestElement ds = Gui.create("org.apache.jmeter.config.CSVDataSet", "org.apache.jmeter.testbeans.gui.TestBeanGUI", "Studio CSV Data Set");
                StringBuilder names = new StringBuilder();
                for (String[] r : v) { if (names.length() > 0) names.append(','); names.append(r[0]); }
                ds.setProperty("filename", "data.csv");
                ds.setProperty("variableNames", names.toString());
                ds.setProperty("delimiter", ",");
                ds.setProperty("fileEncoding", "");
                ds.setProperty("ignoreFirstRow", false);
                ds.setProperty("quotedData", false);
                ds.setProperty("recycle", true);
                ds.setProperty("stopThread", false);
                ds.setProperty("shareMode", "shareMode.all");
                Gui.add(ds, parent);
            } else if (d == 2) {
                TestElement pre = Gui.create("org.apache.jmeter.modifiers.JSR223PreProcessor", "org.apache.jmeter.testbeans.gui.TestBeanGUI", "Studio vars.put");
                StringBuilder sc = new StringBuilder();
                for (String[] r : v) sc.append("vars.put(\"").append(esc(r[0])).append("\", \"").append(esc(r[1])).append("\")\n");
                pre.setProperty("scriptLanguage", "groovy");
                pre.setProperty("parameters", "");
                pre.setProperty("filename", "");
                pre.setProperty("cacheKey", "true");
                pre.setProperty("script", sc.toString());
                Gui.add(pre, parent);
            } else if (d == 3) {
                StringBuilder sb = new StringBuilder();
                for (String[] r : v) sb.append(r[0]).append('=').append(r[1]).append('\n');
                Gui.copy(sb.toString());
                Gui.info(this, "Copied " + v.size() + " property line(s) to the clipboard.\nPaste them into bin/user.properties (or pass -J" + v.get(0)[0] + "=...).\nReference them as ${__P(name)}.");
                return;
            } else {
                Gui.info(this, "Extractor variables come from real responses.\nOpen View Results Tree, select a value in the response body, then right-click > Studio > JSON Path > Create JSON Extractor.");
                return;
            }
            Gui.refreshAfterModel();
            Gui.info(this, "Created " + v.size() + " variable(s) in '" + DEST[d] + "'.");
        } catch (Exception ex) {
            Gui.error(this, "Could not create the element: " + ex);
        }
    }

    /** Bulk replace: every "value" found in the source editor selection (or whole text) becomes ${name}. */
    private void replaceInEditor() {
        if (source == null || !source.isEditable()) { Gui.info(this, "Open this dialog from an editable field to replace values there."); return; }
        List<String[]> v = new ArrayList<String[]>();
        for (String[] r : usable()) if (!r[1].isEmpty()) v.add(r);
        if (v.isEmpty()) { Gui.info(this, "Provide 'name<TAB>value' lines - values are what gets replaced."); return; }
        Collections.sort(v, new Comparator<String[]>() { public int compare(String[] a, String[] b) { return b[1].length() - a[1].length(); } });
        int s = source.getSelectionStart(), e = source.getSelectionEnd();
        if (e <= s) { s = 0; e = source.getDocument().getLength(); }
        String text;
        try { text = source.getText(s, e - s); } catch (javax.swing.text.BadLocationException ex) { return; }
        int count = 0;
        for (String[] r : v) {
            int idx = 0;
            while ((idx = text.indexOf(r[1], idx)) >= 0) { count++; text = text.substring(0, idx) + expr(r[0]) + text.substring(idx + r[1].length()); idx += expr(r[0]).length(); }
        }
        TextComponentDecorator.replace(source, s, e, text);
        Gui.info(this, count + " value(s) replaced by variable expressions.");
    }

    private void importCsv() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        StringBuilder b = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new FileReader(fc.getSelectedFile()))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.trim().isEmpty()) continue;
                int c = l.indexOf(',');
                String n = c < 0 ? l : l.substring(0, c), val = c < 0 ? "" : l.substring(c + 1);
                b.append(unq(n)).append(val.isEmpty() ? "" : "\t" + unq(val)).append('\n');
            }
        } catch (IOException ex) { Gui.error(this, ex.getMessage()); return; }
        input.setText(b.toString());
    }

    private static String unq(String s) {
        s = s.trim();
        return s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"") ? s.substring(1, s.length() - 1).replace("\"\"", "\"") : s;
    }

    private void exportCsv() {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("variables.csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try (FileWriter w = new FileWriter(fc.getSelectedFile())) {
            for (String[] r : rows) w.write("\"" + r[0].replace("\"", "\"\"") + "\",\"" + r[1].replace("\"", "\"\"") + "\"\n");
        } catch (IOException ex) { Gui.error(this, ex.getMessage()); }
    }
}
