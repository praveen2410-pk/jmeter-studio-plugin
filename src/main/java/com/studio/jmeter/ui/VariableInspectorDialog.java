package com.studio.jmeter.ui;

import com.studio.jmeter.vars.Refactor;
import com.studio.jmeter.vars.VariableIndex;
import com.studio.jmeter.vars.VariableIndex.Def;
import com.studio.jmeter.vars.VariableIndex.Ref;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.DefaultListModel;
import com.studio.jmeter.mapper.DependencyModel;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.table.DefaultTableModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;

/** JMX Variable Inspector: occurrences, locations, rename / replace everywhere, undefined / unused / typo detection. */
public final class VariableInspectorDialog extends JDialog {
    private static VariableInspectorDialog instance;

    private final DefaultTableModel varModel = ro(new String[]{"Variable", "Occurrences", "Defined by", "Status"});
    private final DefaultTableModel locModel = ro(new String[]{"Location", "Property", "Kind"});
    private final DefaultTableModel typoModel = ro(new String[]{"Location", "Property", "Problem", "Text found"});
    private final DefaultTableModel missModel = ro(new String[]{"Variable", "Used", "First used in", "Looks like"});
    private final JTable varTable = new JTable(varModel), locTable = new JTable(locModel), typoTable = new JTable(typoModel), missTable = new JTable(missModel);
    private final DefaultListModel<DependencyModel.Suggestion> hintModel = new DefaultListModel<DependencyModel.Suggestion>();
    private final JList<DependencyModel.Suggestion> hintList = new JList<DependencyModel.Suggestion>(hintModel);
    private List<String> missNames = new ArrayList<String>();
    private List<JMeterTreeNode> missNodes = new ArrayList<JMeterTreeNode>();
    private final JTextField filter = new JTextField(18);
    private final JCheckBox onlyUndefined = new JCheckBox("Only undefined"), onlyUnused = new JCheckBox("Only unused");
    private final JLabel summary = new JLabel(" ");
    private VariableIndex ix;
    private List<Ref> shownTypos = new ArrayList<Ref>();
    private List<JMeterTreeNode> locNodes = new ArrayList<JMeterTreeNode>();
    private int cycle;

    public static void open() {
        if (instance == null || !instance.isDisplayable()) instance = new VariableInspectorDialog();
        instance.load();
        instance.setVisible(true);
        instance.toFront();
    }

    private static DefaultTableModel ro(String[] cols) {
        return new DefaultTableModel(cols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
            @Override public Class<?> getColumnClass(int c) { return c == 1 ? Integer.class : String.class; }
        };
    }

    private VariableInspectorDialog() {
        super(Gui.frame(), "Studio - JMX Variable Inspector", false);
        setSize(980, 640);
        setLocationRelativeTo(Gui.frame());
        varTable.setAutoCreateRowSorter(true);
        varTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        locTable.setAutoCreateRowSorter(false);
        typoTable.setAutoCreateRowSorter(true);

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(new JLabel("Filter:")); top.add(filter); top.add(onlyUndefined); top.add(onlyUnused); top.add(summary);
        DocumentListener dl = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { fillVars(); }
            public void removeUpdate(DocumentEvent e) { fillVars(); }
            public void changedUpdate(DocumentEvent e) { fillVars(); }
        };
        filter.getDocument().addDocumentListener(dl);
        ActionListener re = new ActionListener() { public void actionPerformed(ActionEvent e) { fillVars(); } };
        onlyUndefined.addActionListener(re);
        onlyUnused.addActionListener(re);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(varTable), new JScrollPane(locTable));
        split.setResizeWeight(0.6);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Variables", split);
        JPanel missPanel = new JPanel(new BorderLayout(4, 4));
        missPanel.add(new JLabel("  Variables used in the script but never defined (typical for an imported or old script). Select rows and create them."), BorderLayout.NORTH);
        missPanel.add(new JScrollPane(missTable), BorderLayout.CENTER);
        JPanel missBtn = new JPanel(new FlowLayout(FlowLayout.LEFT));
        missBtn.add(button("Select all", new Runnable() { public void run() { missTable.selectAll(); } }));
        missBtn.add(button("Create selected variables...", new Runnable() { public void run() { createMissing(); } }));
        missPanel.add(missBtn, BorderLayout.SOUTH);
        tabs.addTab("Missing variables", missPanel);
        JPanel hintPanel = new JPanel(new BorderLayout(4, 4));
        hintPanel.add(new JLabel("  Correlation / parameterization hints - double-click to jump to the request"), BorderLayout.NORTH);
        hintPanel.add(new JScrollPane(hintList), BorderLayout.CENTER);
        tabs.addTab("Correlation hints", hintPanel);
        tabs.addTab("Possible typos", new JScrollPane(typoTable));
        hintList.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                DependencyModel.Suggestion sg = hintList.getSelectedValue();
                if (e.getClickCount() == 2 && sg != null && sg.node != null) Gui.select(sg.node);
            }
        });

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT));
        btns.add(button("Find all / next", new Runnable() { public void run() { findNext(); } }));
        btns.add(button("Replace everywhere...", new Runnable() { public void run() { replaceEverywhere(); } }));
        btns.add(button("Rename everywhere...", new Runnable() { public void run() { renameEverywhere(); } }));
        btns.add(button("Detect undefined", new Runnable() { public void run() { onlyUnused.setSelected(false); onlyUndefined.setSelected(true); fillVars(); } }));
        btns.add(button("Find unused", new Runnable() { public void run() { onlyUndefined.setSelected(false); onlyUnused.setSelected(true); fillVars(); } }));
        btns.add(button("Copy expressions", new Runnable() { public void run() { copyExpressions(); } }));
        btns.add(button("Export CSV...", new Runnable() { public void run() { exportCsv(); } }));
        btns.add(button("Fix selected typo", new Runnable() { public void run() { fixTypo(); } }));
        btns.add(button("Refresh", new Runnable() { public void run() { load(); } }));

        JPanel root = new JPanel(new BorderLayout(6, 6));
        root.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(top, BorderLayout.NORTH); root.add(tabs, BorderLayout.CENTER); root.add(btns, BorderLayout.SOUTH);
        setContentPane(root);

        varTable.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            public void valueChanged(ListSelectionEvent e) { if (!e.getValueIsAdjusting()) fillLocations(); }
        });
        locTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int r = locTable.getSelectedRow();
                if (e.getClickCount() == 2 && r >= 0 && r < locNodes.size()) Gui.select(locNodes.get(r));
            }
        });
        typoTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int r = typoTable.getSelectedRow();
                if (e.getClickCount() == 2 && r >= 0) Gui.select(shownTypos.get(typoTable.convertRowIndexToModel(r)).node);
            }
        });
    }

    private static JButton button(String t, final Runnable r) {
        JButton b = new JButton(t);
        b.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { r.run(); } });
        return b;
    }

    // ---------------------------------------------------------------- data
    private void load() {
        ix = VariableIndex.scan();
        fillVars();
        fillTypos();
        fillMissing();
        fillHints();
    }

    private void fillVars() {
        if (ix == null) return;
        String f = filter.getText().trim().toLowerCase();
        Map<String, List<Def>> defs = ix.defsByName();
        Map<String, List<Ref>> refs = ix.refsByName();
        Set<String> names = new LinkedHashSet<String>();
        for (Def d : ix.defs) if (d.source != VariableIndex.Source.PROPERTY) names.add(d.name);
        names.addAll(refs.keySet());
        List<String> unused = ix.unused();
        varModel.setRowCount(0);
        int undefined = 0;
        for (String n : names) {
            if (!f.isEmpty() && !n.toLowerCase().contains(f)) continue;
            List<Ref> r = refs.get(n);
            int occ = r == null ? 0 : r.size();
            boolean def = ix.isDefined(n);
            boolean isUnused = unused.contains(n);
            if (onlyUndefined.isSelected() && def) continue;
            if (onlyUnused.isSelected() && !isUnused) continue;
            Set<String> src = new LinkedHashSet<String>();
            List<Def> dl = defs.get(n);
            if (dl != null) for (Def d : dl) src.add(d.describe());
            String status = !def ? "UNDEFINED" : isUnused ? "Unused" : "OK";
            if (!def) undefined++;
            varModel.addRow(new Object[]{"${" + n + "}", occ, src.isEmpty() ? "-" : join(src), status});
        }
        summary.setText("   " + varModel.getRowCount() + " variables, " + undefined + " undefined, " + ix.typos().size() + " possible typos");
        locModel.setRowCount(0);
        locNodes.clear();
    }

    private void fillTypos() {
        typoModel.setRowCount(0);
        shownTypos = ix.typos();
        for (Ref r : shownTypos) typoModel.addRow(new Object[]{Gui.path(r.node), r.property, r.describe(), r.raw});
    }

    private String selectedName() {
        int r = varTable.getSelectedRow();
        if (r < 0) return null;
        String v = (String) varModel.getValueAt(varTable.convertRowIndexToModel(r), 0);
        return v.substring(2, v.length() - 1);
    }

    private void fillLocations() {
        locModel.setRowCount(0);
        locNodes.clear();
        String n = selectedName();
        if (n == null || ix == null) return;
        Map<String, List<Def>> defs = ix.defsByName();
        if (defs.containsKey(n)) for (Def d : defs.get(n)) { locModel.addRow(new Object[]{Gui.path(d.node), "(definition)", d.describe()}); locNodes.add(d.node); }
        List<Ref> r = ix.refsByName().get(n);
        if (r != null) for (Ref x : r) {
            locModel.addRow(new Object[]{Gui.path(x.node), x.property, x.kind == VariableIndex.Kind.SCRIPT_USE ? "vars.get()" : "Reference"});
            locNodes.add(x.node);
        }
        cycle = 0;
    }

    private void fillMissing() {
        missModel.setRowCount(0);
        missNames = new ArrayList<String>();
        missNodes = new ArrayList<JMeterTreeNode>();
        Map<String, List<Ref>> refs = ix.refsByName();
        for (String n : ix.undefined()) {
            List<Ref> r = refs.get(n);
            boolean tokenish = n.toLowerCase().matches(".*(token|auth|jwt|session|csrf|bearer|cookie|sid|secret|nonce|_id$|^id$|id$).*");
            missNames.add(n);
            missNodes.add(r.get(0).node);
            missModel.addRow(new Object[]{"${" + n + "}", r.size() + "x", Gui.path(r.get(0).node),
                tokenish ? "Correlation - extract from a response (right-click the response > Studio > Correlation)" : "Parameter - create as User Defined Variable / CSV / property"});
        }
    }

    private void fillHints() {
        hintModel.clear();
        try {
            DependencyModel m = DependencyModel.build();
            for (DependencyModel.Suggestion sg : m.suggestions) hintModel.addElement(sg);
        } catch (RuntimeException ex) { hintModel.addElement(new DependencyModel.Suggestion("Could not analyse the plan: " + ex, null)); }
        if (hintModel.isEmpty()) hintModel.addElement(new DependencyModel.Suggestion("No hard-coded tokens/IDs or unused extractor variables found.", null));
    }

    private void createMissing() {
        int[] rows = missTable.getSelectedRows();
        if (rows.length == 0) { Gui.info(this, "Select one or more variables first."); return; }
        List<String> names = new ArrayList<String>();
        for (int r : rows) names.add(missNames.get(missTable.convertRowIndexToModel(r)));
        JMeterTreeNode where = missNodes.get(missTable.convertRowIndexToModel(rows[0]));
        ParameterizeDialog.openForNames(names, where);
        load();
    }

    // ------------------------------------------------------------- actions
    private void findNext() {
        if (locNodes.isEmpty()) { Gui.info(this, "Select a variable first."); return; }
        locTable.setRowSelectionInterval(cycle % locNodes.size(), cycle % locNodes.size());
        Gui.select(locNodes.get(cycle % locNodes.size()));
        cycle++;
    }

    private void replaceEverywhere() {
        String n = selectedName();
        JTextField f = new JTextField(n == null ? "" : "${" + n + "}"), r = new JTextField();
        Object[] msg = {"Find (exact text):", f, "Replace with:", r};
        if (JOptionPane.showConfirmDialog(this, msg, "Replace everywhere", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        int c = Refactor.replaceText(f.getText(), r.getText());
        Gui.refreshAfterModel();
        Gui.info(this, c + " value(s) changed across the test plan.");
        load();
    }

    private void renameEverywhere() {
        String n = selectedName();
        if (n == null) { Gui.info(this, "Select a variable first."); return; }
        String nn = JOptionPane.showInputDialog(this, "Rename ${" + n + "} to (name only, no ${ }):", n);
        if (nn == null || nn.trim().equals(n)) return;
        nn = nn.trim();
        if (!nn.matches("[A-Za-z_0-9][A-Za-z_0-9.\\-]*")) { Gui.error(this, "Invalid variable name. Use letters, digits, _ . -"); return; }
        if (ix.isDefined(nn) && JOptionPane.showConfirmDialog(this, "${" + nn + "} already exists. Merge both variables?", "Rename", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        int c = Refactor.rename(n, nn, true, true);
        Gui.refreshAfterModel();
        Gui.info(this, "Renamed in " + c + " value(s): definitions, ${} references and vars.get/put() strings.");
        load();
    }

    private void copyExpressions() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < varTable.getRowCount(); i++) b.append(varTable.getValueAt(i, 0)).append('\n');
        Gui.copy(b.toString().trim());
    }

    private void exportCsv() {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("variables.csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try (FileWriter w = new FileWriter(fc.getSelectedFile())) {
            w.write("variable,occurrences,defined_by,status\n");
            for (int i = 0; i < varModel.getRowCount(); i++) {
                w.write(csv(varModel.getValueAt(i, 0)) + "," + varModel.getValueAt(i, 1) + "," + csv(varModel.getValueAt(i, 2)) + "," + csv(varModel.getValueAt(i, 3)) + "\n");
            }
        } catch (IOException ex) { Gui.error(this, ex.getMessage()); }
    }

    private void fixTypo() {
        int r = typoTable.getSelectedRow();
        if (r < 0) { Gui.info(this, "Select a row on the 'Possible typos' tab first."); return; }
        Ref t = shownTypos.get(typoTable.convertRowIndexToModel(r));
        Matcher m = Pattern.compile("[A-Za-z_0-9][A-Za-z_0-9.\\-]*").matcher(t.raw.replace("$", ""));
        if (t.kind == VariableIndex.Kind.TYPO_UNCLOSED || !m.find()) { Gui.info(this, "This one needs a manual fix - open the element and close the expression."); return; }
        String fixed = "${" + m.group() + "}";
        if (JOptionPane.showConfirmDialog(this, "Replace every '" + t.raw + "' with '" + fixed + "'?", "Fix typo", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        int c = Refactor.replaceText(t.raw, fixed);
        Gui.refreshAfterModel();
        Gui.info(this, c + " value(s) fixed.");
        load();
    }

    private static String csv(Object o) { return "\"" + String.valueOf(o).replace("\"", "\"\"") + "\""; }

    private static String join(Set<String> s) {
        StringBuilder b = new StringBuilder();
        for (String x : s) { if (b.length() > 0) b.append(", "); b.append(x); }
        return b.toString();
    }
}
