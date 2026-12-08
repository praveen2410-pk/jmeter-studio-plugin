package com.studio.jmeter.ui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.JTextComponent;

/** Lists saved versions of the payload of the current element and restores one into the editor. */
final class HistoryDialog extends JDialog {
    private final JTextComponent target;
    private final String path;
    private final int ordinal;
    private final DefaultTableModel model = new DefaultTableModel(new String[]{"When", "Action", "Field #", "Size"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable table = new JTable(model);
    private final JTextArea preview = new JTextArea();
    private final JCheckBox thisField = new JCheckBox("Only this field", true);
    private List<History.Entry> entries = new ArrayList<History.Entry>();

    static void open(JTextComponent c) { new HistoryDialog(c).setVisible(true); }

    private HistoryDialog(JTextComponent c) {
        super(SwingUtilities.getWindowAncestor(c), "Studio - Payload History", ModalityType.MODELESS);
        this.target = c;
        this.path = History.nodePath();
        this.ordinal = History.ordinal(c);
        preview.setEditable(false);
        preview.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 12));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(new JLabel("Versions saved before each Studio change of: " + path));
        top.add(thisField);
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), new JScrollPane(preview));
        sp.setResizeWeight(0.35);
        JButton restore = new JButton("Restore selected version"), close = new JButton("Close");
        JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        b.add(restore); b.add(close);
        JPanel root = new JPanel(new BorderLayout(6, 6));
        root.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(top, BorderLayout.NORTH); root.add(sp, BorderLayout.CENTER); root.add(b, BorderLayout.SOUTH);
        setContentPane(root);
        setSize(820, 560);
        setLocationRelativeTo(c);
        table.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            public void valueChanged(ListSelectionEvent e) {
                int r = table.getSelectedRow();
                preview.setText(r < 0 ? "" : entries.get(r).text());
                preview.setCaretPosition(0);
            }
        });
        thisField.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { load(); } });
        restore.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { restore(); } });
        close.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { dispose(); } });
        load();
    }

    private void load() {
        entries = History.list(path, thisField.isSelected() ? ordinal : -1);
        model.setRowCount(0);
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        for (History.Entry e : entries) model.addRow(new Object[]{f.format(new Date(e.time)), e.label, e.ordinal, e.size + " chars"});
        if (!entries.isEmpty()) table.setRowSelectionInterval(0, 0);
        else preview.setText("No saved versions yet. A version is saved automatically the first time Studio changes this payload.");
    }

    private void restore() {
        int r = table.getSelectedRow();
        if (r < 0) { Gui.info(this, "Select a version first."); return; }
        if (!target.isEditable()) { Gui.error(this, "This field is read-only."); return; }
        String text = entries.get(r).text();
        TextComponentDecorator.replace(target, 0, target.getDocument().getLength(), text, "Before restore");
        dispose();
    }
}
