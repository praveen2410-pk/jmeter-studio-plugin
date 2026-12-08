package com.studio.jmeter.ui;

import com.studio.jmeter.beautify.Json;
import com.studio.jmeter.ui.VariableStore.Store;
import com.studio.jmeter.ui.VariableStore.Var;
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
import javax.swing.JButton;
import javax.swing.JCheckBox;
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
import org.apache.jmeter.gui.tree.JMeterTreeNode;

/**
 * Parameterization: turn a selected value (or a name you type) into a variable, store it where it belongs
 * (User Defined Variables / CSV Data Set / JMeter properties) and replace the selected text with the expression.
 * Name and expression are always in sync; values are entered per variable.
 */
final class ParameterizeDialog extends JDialog {
    private static final String[] SCOPE = {
        "One fixed value shared by all threads. Stored in a User Defined Variables element at the top of the Thread Group (updated, not duplicated).",
        "Test data: each thread takes the next value per iteration. A CSV file is kept next to the script (row 1 = variable names, rows below = values) and one CSV Data Set Config reads it.",
        "A global setting for the whole JVM, saved in bin/user.properties. Used as ${__P(name)}."};

    private final List<String[]> rows = new ArrayList<String[]>();   // {name, values (one per line)}
    private final JComboBox<Store> store = new JComboBox<Store>(Store.values());
    private final JLabel scope = new JLabel(" "), target = new JLabel(" "), valuesLabel = new JLabel(" ");
    private final JComboBox<String> csvMode = new JComboBox<String>(new String[]{
        "If the variable already exists: add the new values below the existing ones", "If the variable already exists: overwrite its values"});
    private final JCheckBox replace = new JCheckBox("Replace the selected text with the expression", true);
    private final JTextArea values = new JTextArea(6, 30);
    private final JTextComponent source;
    private final int s, e;
    private final JMeterTreeNode anchor;
    private boolean syncing;

    private final AbstractTableModel model = new AbstractTableModel() {
        public int getRowCount() { return rows.size(); }
        public int getColumnCount() { return 3; }
        @Override public String getColumnName(int c) { return c == 0 ? "Variable name" : c == 1 ? "Expression (automatic)" : "Value(s)"; }
        @Override public boolean isCellEditable(int r, int c) { return c == 0; }
        public Object getValueAt(int r, int c) {
            String[] row = rows.get(r);
            if (c == 0) return row[0];
            if (c == 1) return VariableStore.expression((Store) store.getSelectedItem(), row[0]);
            List<String> v = lines(row[1]);
            if (v.isEmpty()) return "";
            return v.size() > 1 && store.getSelectedItem() == Store.CSV ? v.get(0) + "   (+" + (v.size() - 1) + " more)" : v.get(0);
        }
        @Override public void setValueAt(Object v, int r, int c) { if (c == 0) { rows.get(r)[0] = String.valueOf(v).trim(); fireTableRowsUpdated(r, r); } }
    };
    private final JTable table = new JTable(model);

    /** Opens from an editor: the selection becomes the value; the name is guessed (JSON key, or the selected word). */
    static void openFor(JTextComponent c, int s, int e, String selText) {
        List<String> names = new ArrayList<String>();
        names.add(e > s ? guessName(c.getText(), s, e, selText) : "");
        new ParameterizeDialog(names, selText, c, s, e, null).setVisible(true);
    }

    /** Opens with a fixed list of names (e.g. undefined variables found by the inspector). */
    static void openForNames(List<String> names, JMeterTreeNode anchorNode) {
        new ParameterizeDialog(names, "", null, 0, 0, anchorNode).setVisible(true);
    }

    static String guessName(String text, int s, int e, String sel) {
        try {
            Json.Node n = Json.locate(Json.parse(text), s, e);
            if (n != null && n.key != null && !n.key.contains("${")) return sanitize(n.key);
        } catch (Exception ignore) { }
        String w = sel.trim();
        return w.length() > 0 && w.length() <= 40 ? sanitize(w) : "variable";
    }

    private static String sanitize(String s) {
        String r = s.trim().replaceAll("\\s+", "_").replaceAll("[^A-Za-z0-9_.\\-]", "_");
        return r.isEmpty() ? "variable" : r;
    }

    private static List<String> lines(String v) {
        List<String> out = new ArrayList<String>();
        for (String l : v.split("\\r?\\n")) if (!l.isEmpty()) out.add(l);
        return out;
    }

    private ParameterizeDialog(List<String> names, String initialValue, JTextComponent src, int s, int e, JMeterTreeNode anchorNode) {
        super(src != null ? SwingUtilities.getWindowAncestor(src) : Gui.frame(), "Studio - Parameterize / Create Variable", ModalityType.APPLICATION_MODAL);
        this.source = src; this.s = s; this.e = e;
        this.anchor = VariableStore.anchor(anchorNode);
        for (String n : names) rows.add(new String[]{n, rows.isEmpty() ? initialValue : ""});
        if (rows.isEmpty()) rows.add(new String[]{"", ""});
        replace.setEnabled(src != null && e > s);
        replace.setSelected(src != null && e > s);

        JPanel top = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 3, 3, 3); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1;
        g.gridx = 0; g.gridy = 0; top.add(new JLabel("Store in:"), g);
        g.gridx = 1; top.add(store, g);
        g.gridx = 0; g.gridy = 1; g.gridwidth = 2; top.add(scope, g);
        g.gridy = 2; top.add(target, g);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(1).setPreferredWidth(200);
        values.setLineWrap(false);
        JPanel mid = new JPanel(new BorderLayout(4, 4));
        mid.add(new JScrollPane(table), BorderLayout.CENTER);
        JPanel vp = new JPanel(new BorderLayout(4, 4));
        vp.add(valuesLabel, BorderLayout.NORTH);
        vp.add(new JScrollPane(values), BorderLayout.CENTER);
        JPanel bottomOpts = new JPanel(new BorderLayout());
        bottomOpts.add(csvMode, BorderLayout.NORTH);
        bottomOpts.add(replace, BorderLayout.SOUTH);
        vp.add(bottomOpts, BorderLayout.SOUTH);
        mid.add(vp, BorderLayout.SOUTH);

        JButton add = new JButton("Add variable"), remove = new JButton("Remove"), ok = new JButton("Store"), cancel = new JButton("Cancel");
        JPanel btn = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        btn.add(add); btn.add(remove); btn.add(ok); btn.add(cancel);

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(top, BorderLayout.NORTH); root.add(mid, BorderLayout.CENTER); root.add(btn, BorderLayout.SOUTH);
        setContentPane(root);
        setSize(720, 560);
        setLocationRelativeTo(src != null ? src : Gui.frame());

        store.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { storeChanged(); } });
        add.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { rows.add(new String[]{"", ""}); model.fireTableDataChanged(); table.setRowSelectionInterval(rows.size() - 1, rows.size() - 1); } });
        remove.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent ev) {
                int r = table.getSelectedRow();
                if (r >= 0 && rows.size() > 1) { rows.remove(r); model.fireTableDataChanged(); table.setRowSelectionInterval(Math.max(0, r - 1), Math.max(0, r - 1)); }
            }
        });
        ok.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { doStore(); } });
        cancel.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { dispose(); } });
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
        scope.setText("<html><body style='width:620px'>" + SCOPE[st.ordinal()] + "</body></html>");
        target.setText(st == Store.PROPERTIES ? "Saved to: JMeter bin/user.properties" : "Stored in: " + VariableStore.describe(anchor) + " (element added at the top)");
        valuesLabel.setText(st == Store.CSV ? "Values for the selected variable - one per line (each line = one row in the CSV file):"
                : "Value for the selected variable:");
        csvMode.setEnabled(st == Store.CSV);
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
        if (noValues && st == Store.CSV && JOptionPane.showConfirmDialog(this, "Some variables have no values. The CSV file will only get their column headers, and JMeter stops a thread when the file has no data rows.\n\nContinue?", "Studio", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            String msg = VariableStore.store(st, vars, csvMode.getSelectedIndex() == 1, anchor);
            if (replace.isSelected() && source != null && source.isEditable() && e > s) {
                String expr = VariableStore.expression(st, vars.get(0).name);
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
