package com.studio.jmeter.ui;

import com.studio.jmeter.ui.VariableStore.Store;
import com.studio.jmeter.ui.VariableStore.Var;
import com.studio.jmeter.vars.VariableIndex;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;

/**
 * Create / parameterize variables (User Defined Variables, CSV Data Set, JMeter properties).
 * Generates unique default names (value1, value2, ...) so selected literals stay as values.
 */
final class ParameterizeDialog extends JDialog {

    private final List<String[]> rows = new ArrayList<String[]>();   // {name, values (one per line)}
    private final JComboBox<Store> store = new JComboBox<Store>(Store.values());
    private final JLabel valuesLabel = new JLabel(" ");
    private final JTextArea values = new JTextArea(6, 30);
    private final JTextComponent source;
    private final int s, e;
    private final JMeterTreeNode anchor;
    private final JMeterTreeNode fromNode;
    private boolean syncing;

    private final AbstractTableModel model = new AbstractTableModel() {
        public int getRowCount() { return rows.size(); }
        public int getColumnCount() { return 3; }
        @Override public String getColumnName(int c) { return c == 0 ? "Variable name" : c == 1 ? "Expression" : "Value(s)"; }
        @Override public boolean isCellEditable(int r, int c) { return c == 0 || c == 1; }
        public Object getValueAt(int r, int c) {
            String[] row = rows.get(r);
            if (c == 0) return row[0];
            if (c == 1) return "${" + row[0] + "}";
            List<String> v = lines(row[1]);
            if (v.isEmpty()) return "";
            return v.size() > 1 && store.getSelectedItem() == Store.CSV ? v.get(0) + "   (+" + (v.size() - 1) + " more)" : v.get(0);
        }
        @Override public void setValueAt(Object v, int r, int c) {
            String clean = stripExpressionSyntax(v == null ? "" : v.toString());
            if ((c == 0 || c == 1) && !clean.isEmpty()) {
                rows.get(r)[0] = clean;
                fireTableRowsUpdated(r, r);
            }
        }
    };
    private final JTable table = new JTable(model);

    static String stripExpressionSyntax(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.startsWith("${") && s.endsWith("}") && s.length() > 3) {
            s = s.substring(2, s.length() - 1).trim();
        }
        return s;
    }

    /** Opens from an editor: the selection becomes the value; name defaults to unique value1, value2, ... */
    static void openFor(JTextComponent c, int s, int e, String selText) {
        List<String> names = new ArrayList<String>();
        names.add(nextUniqueName(existingPlanNames()));
        new ParameterizeDialog(names, selText, c, s, e, null, Store.USER_DEFINED).setVisible(true);
    }

    /** Opens from Variable Inspector for a specific Store section. */
    static void openForStore(Store initialStore) {
        List<String> names = new ArrayList<String>();
        names.add(nextUniqueName(existingPlanNames()));
        new ParameterizeDialog(names, "", null, 0, 0, null, initialStore).setVisible(true);
    }

    /** Opens with a fixed list of names (e.g. undefined variables). */
    static void openForNames(List<String> names, JMeterTreeNode anchorNode) {
        new ParameterizeDialog(names, "", null, 0, 0, anchorNode, Store.USER_DEFINED).setVisible(true);
    }

    private static Set<String> existingPlanNames() {
        Set<String> used = new HashSet<String>();
        try {
            VariableIndex ix = VariableIndex.scan();
            for (String n : ix.variableNames()) used.add(n.toLowerCase());
            for (VariableIndex.Def d : ix.defs) used.add(d.name.toLowerCase());
        } catch (Exception ignore) { }
        return used;
    }

    static String nextUniqueName(Set<String> usedLower) {
        int i = 1;
        while (usedLower.contains("value" + i)) i++;
        return "value" + i;
    }

    private static List<String> lines(String v) {
        List<String> out = new ArrayList<String>();
        if (v == null) return out;
        for (String l : v.split("\\r?\\n")) if (!l.isEmpty()) out.add(l);
        return out;
    }

    private ParameterizeDialog(List<String> names, String initialValue, JTextComponent src, int s, int e,
            JMeterTreeNode anchorNode, Store initialStore) {
        super(src != null ? SwingUtilities.getWindowAncestor(src) : Gui.frame(), "Studio - Create Variable", ModalityType.APPLICATION_MODAL);
        this.source = src; this.s = s; this.e = e;
        GuiPackage gp = GuiPackage.getInstance();
        this.fromNode = anchorNode != null ? anchorNode : (src != null && gp != null ? gp.getCurrentNode() : null);
        this.anchor = VariableStore.anchor(this.fromNode);
        for (String n : names) rows.add(new String[]{n, rows.isEmpty() ? initialValue : ""});
        if (rows.isEmpty()) rows.add(new String[]{nextUniqueName(existingPlanNames()), ""});
        if (initialStore != null) store.setSelectedItem(initialStore);

        JPanel top = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL;
        g.gridx = 0; g.gridy = 0; g.weightx = 0; top.add(new JLabel("Store in:"), g);
        g.gridx = 1; g.weightx = 1; top.add(store, g);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        StudioUi.styleTable(table);
        table.setDefaultRenderer(Object.class, StudioUi.paddedCellRenderer());
        table.getColumnModel().getColumn(1).setPreferredWidth(200);
        values.setLineWrap(false);
        values.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        JPanel mid = new JPanel(new BorderLayout(StudioUi.GAP, StudioUi.GAP));
        mid.setOpaque(false);
        mid.add(StudioUi.smoothScroll(table), BorderLayout.CENTER);
        JPanel vp = new JPanel(new BorderLayout(4, 4));
        vp.setOpaque(false);
        vp.add(valuesLabel, BorderLayout.NORTH);
        vp.add(StudioUi.smoothScroll(values), BorderLayout.CENTER);
        mid.add(vp, BorderLayout.SOUTH);

        JButton addVar = StudioUi.primaryButton("Add variable");
        JPanel btn = new JPanel(new FlowLayout(FlowLayout.RIGHT, StudioUi.GAP, 2));
        btn.setOpaque(false);
        btn.add(addVar);

        JPanel root = new JPanel(new BorderLayout(StudioUi.GAP, StudioUi.GAP));
        root.setBorder(StudioUi.outerBorder());
        root.add(top, BorderLayout.NORTH); root.add(mid, BorderLayout.CENTER); root.add(btn, BorderLayout.SOUTH);
        setContentPane(root);
        setSize(680, 410);
        setLocationRelativeTo(src != null ? src : Gui.frame());

        store.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { storeChanged(); } });
        addVar.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { doStore(); } });

        table.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            public void valueChanged(ListSelectionEvent ev) {
                int r = table.getSelectedRow();
                syncing = true;
                values.setText(r < 0 ? "" : rows.get(r)[1]);
                values.setCaretPosition(0);
                syncing = false;
            }
        });
        values.getDocument().addDocumentListener(new DocumentListener() {
            private void upd() {
                int r = table.getSelectedRow();
                if (syncing || r < 0) return;
                rows.get(r)[1] = values.getText();
                model.fireTableRowsUpdated(r, r);
            }
            public void insertUpdate(DocumentEvent ev) { upd(); }
            public void removeUpdate(DocumentEvent ev) { upd(); }
            public void changedUpdate(DocumentEvent ev) { }
        });
        storeChanged();
        table.setRowSelectionInterval(0, 0);
    }

    private void storeChanged() {
        Store st = (Store) store.getSelectedItem();
        valuesLabel.setText(st == Store.CSV
                ? "Values (one per line):"
                : "Value:");
        model.fireTableDataChanged();
        if (!rows.isEmpty() && table.getRowCount() > 0 && table.getSelectedRow() < 0) table.setRowSelectionInterval(0, 0);
    }

    private void doStore() {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
        Store st = (Store) store.getSelectedItem();
        Set<String> seen = new HashSet<String>();
        List<Var> vars = new ArrayList<Var>();
        boolean noValues = false;
        for (String[] r : rows) {
            String n = r[0].trim();
            if (!n.matches("[A-Za-z_0-9][A-Za-z_0-9.\\-]*")) { Gui.error(this, "'" + n + "' is not a valid variable name (letters, digits, _ . - only)."); return; }
            if (!seen.add(n)) { Gui.error(this, "Variable '" + n + "' is listed twice."); return; }
            Var v = new Var(n);
            v.values = lines(r[1]);
            if (v.values.isEmpty()) noValues = true;
            vars.add(v);
        }
        if (noValues && st == Store.CSV && JOptionPane.showConfirmDialog(this, "No values entered for CSV column. Continue?", "Studio", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            // CSV automatically appends values below matching variable column, or creates a new column if new
            String msg = VariableStore.store(st, vars, false, anchor, fromNode);
            if (msg == null) return; // user cancelled CSV selection popup
            if (source != null && source.isEditable() && e > s) {
                String expr = "${" + vars.get(0).name + "}";
                int from = s, to = e;
                try { if (e > source.getDocument().getLength() || source.getText(s, e - s).trim().isEmpty()) { from = source.getSelectionStart(); to = source.getSelectionEnd(); } }
                catch (BadLocationException ex) { from = source.getSelectionStart(); to = source.getSelectionEnd(); }
                if (to > from) TextComponentDecorator.replace(source, from, to, expr, "Before parameterize");
            }
            dispose();
            Gui.info(Gui.frame(), msg);
        } catch (Exception ex) {
            Gui.error(this, ex.getMessage() == null ? ex.toString() : ex.getMessage());
        }
    }
}
