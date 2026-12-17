package com.studio.jmeter.remote;

import com.studio.jmeter.remote.RemoteHostStore.HealthResult;
import com.studio.jmeter.remote.RemoteHostStore.HostPort;
import com.studio.jmeter.remote.RemoteHostStore.ManagedHost;
import com.studio.jmeter.ui.Gui;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import org.apache.jmeter.gui.GuiPackage;

/**
 * Native JMeter-styled Remote Manager dialog for enabling/disabling, adding, editing,
 * removing, and checking slave IPs in {@code jmeter.properties}.
 */
public final class RemoteSystemManagerDialog extends JDialog {
    private static RemoteSystemManagerDialog instance;

    static final class SlaveRow {
        boolean enabled;
        String host;
        int port;
        String status;

        SlaveRow(boolean enabled, String host, int port, String status) {
            this.enabled = enabled;
            this.host = host;
            this.port = port;
            this.status = status;
        }

        String toEntry(int defaultPort) {
            return port == defaultPort ? host : host + ":" + port;
        }
    }

    private final List<SlaveRow> rows = new ArrayList<SlaveRow>();
    private final SlaveTableModel model = new SlaveTableModel();
    private final JTable table = new JTable(model);
    private final JLabel statusLabel = new JLabel(" ");

    private final JButton addBtn = new JButton("Add IP");
    private final JButton removeBtn = new JButton("Remove");
    private final JButton checkBtn = new JButton("Check Status");

    private boolean hostsModified;

    public static void open() {
        if (GuiPackage.getInstance() == null) return;
        if (instance == null || !instance.isDisplayable()) {
            instance = new RemoteSystemManagerDialog();
        }
        instance.reloadFromProperties(true);
        instance.setVisible(true);
        instance.toFront();
    }

    private RemoteSystemManagerDialog() {
        super(Gui.frame(), "Remote Manager", false);
        setSize(580, 340);
        setLocationRelativeTo(Gui.frame());

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.add(new JLabel("Master: " + RemoteHostStore.localMasterIp() + "  (double-click IP or Port to edit)"), BorderLayout.WEST);
        top.add(statusLabel, BorderLayout.EAST);

        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setRowHeight(24);
        table.getColumnModel().getColumn(0).setMaxWidth(50);
        table.getColumnModel().getColumn(1).setPreferredWidth(200);
        table.getColumnModel().getColumn(2).setMaxWidth(75);
        table.getColumnModel().getColumn(3).setPreferredWidth(220);
        table.getColumnModel().getColumn(3).setCellRenderer(new StatusRenderer());

        DefaultCellEditor dblClickEditor = new DefaultCellEditor(new JTextField());
        dblClickEditor.setClickCountToStart(2);
        table.getColumnModel().getColumn(1).setCellEditor(dblClickEditor);
        table.getColumnModel().getColumn(2).setCellEditor(dblClickEditor);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.add(addBtn);
        btns.add(removeBtn);
        btns.add(checkBtn);

        root.add(top, BorderLayout.NORTH);
        root.add(new JScrollPane(table), BorderLayout.CENTER);
        root.add(btns, BorderLayout.SOUTH);
        setContentPane(root);

        addBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { addIp(); }
        });
        removeBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { removeSelected(); }
        });
        checkBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { checkAllHosts(); }
        });
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                if (table.isEditing() && table.getCellEditor() != null) {
                    table.getCellEditor().stopCellEditing();
                }
                if (hostsModified) {
                    hostsModified = false;
                    int ans = JOptionPane.showConfirmDialog(
                            RemoteSystemManagerDialog.this,
                            "Remote hosts updated in jmeter.properties.\nRestart JMeter now?",
                            "Remote Manager",
                            JOptionPane.YES_NO_OPTION,
                            JOptionPane.QUESTION_MESSAGE);
                    if (ans == JOptionPane.YES_OPTION) {
                        setVisible(false);
                        RemoteManagerMenu.triggerSafeRestart(RemoteSystemManagerDialog.this);
                    }
                }
            }
        });
    }

    private void reloadFromProperties(boolean autoCheck) {
        int defPort = RemoteHostStore.defaultRmiPort();
        List<ManagedHost> managed = RemoteHostStore.loadManagedHosts();
        rows.clear();
        for (ManagedHost mh : managed) {
            HostPort hp = RemoteHostStore.parseHostPort(mh.entry, defPort);
            rows.add(new SlaveRow(mh.enabled, hp.host, hp.port, "Not checked"));
        }
        hostsModified = false;
        updateCountLabel();
        model.fireTableDataChanged();
        if (autoCheck && !rows.isEmpty()) checkAllHosts();
    }

    private void updateCountLabel() {
        int active = 0;
        for (SlaveRow r : rows) if (r.enabled) active++;
        statusLabel.setText(active + " / " + rows.size() + " enabled");
    }

    private void addIp() {
        String input = JOptionPane.showInputDialog(this,
                "Enter IPv4 Address (or IP:Port, e.g. 10.156.215.13):",
                "Add Slave IP", JOptionPane.PLAIN_MESSAGE);
        if (input == null) return;
        String trimmed = input.trim();
        if (!RemoteHostStore.isValidIpEntry(trimmed)) {
            JOptionPane.showMessageDialog(this,
                    "Invalid IP address. Enter a valid IPv4 address (e.g. 10.156.215.13 or 10.156.215.13:1099).",
                    "Invalid IP", JOptionPane.ERROR_MESSAGE);
            return;
        }
        int defPort = RemoteHostStore.defaultRmiPort();
        HostPort hp = RemoteHostStore.parseHostPort(trimmed, defPort);
        for (SlaveRow r : rows) {
            if (r.host.equals(hp.host) && r.port == hp.port) {
                JOptionPane.showMessageDialog(this, "IP '" + trimmed + "' is already in the list.",
                        "Remote Manager", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
        }
        SlaveRow added = new SlaveRow(true, hp.host, hp.port, "Checking...");
        rows.add(added);
        model.fireTableDataChanged();
        persistAndSync();
        checkSingleRow(added);
    }

    private void removeSelected() {
        if (table.isEditing() && table.getCellEditor() != null) {
            table.getCellEditor().cancelCellEditing();
        }
        int[] sel = table.getSelectedRows();
        if (sel.length == 0) {
            JOptionPane.showMessageDialog(this, "Select one or more IP rows to remove.",
                    "Remote Manager", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        for (int i = sel.length - 1; i >= 0; i--) {
            int idx = sel[i];
            if (idx >= 0 && idx < rows.size()) rows.remove(idx);
        }
        model.fireTableDataChanged();
        persistAndSync();
    }

    private void persistAndSync() {
        int defPort = RemoteHostStore.defaultRmiPort();
        List<ManagedHost> managed = new ArrayList<ManagedHost>(rows.size());
        for (SlaveRow r : rows) {
            managed.add(new ManagedHost(r.toEntry(defPort), r.enabled));
        }
        try {
            List<String> active = RemoteHostStore.saveManagedHosts(managed);
            RemoteManagerMenu.syncRunRemoteSubmenus(active);
            hostsModified = true;
            updateCountLabel();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Failed to save jmeter.properties:\n" + ex.getMessage(),
                    "Remote Manager", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void checkAllHosts() {
        if (rows.isEmpty()) return;
        int defPort = RemoteHostStore.defaultRmiPort();
        for (SlaveRow r : rows) r.status = "Checking...";
        model.fireTableDataChanged();

        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(8, rows.size())));
        for (final SlaveRow r : rows) {
            final String entry = r.toEntry(defPort);
            pool.submit(new Runnable() {
                @Override public void run() {
                    final HealthResult hr = RemoteHostStore.checkReachable(entry, 1500);
                    SwingUtilities.invokeLater(new Runnable() {
                        @Override public void run() {
                            r.status = hr.message;
                            int idx = rows.indexOf(r);
                            if (idx >= 0) model.fireTableRowsUpdated(idx, idx);
                        }
                    });
                }
            });
        }
        pool.shutdown();
    }

    private void checkSingleRow(final SlaveRow row) {
        final String entry = row.toEntry(RemoteHostStore.defaultRmiPort());
        row.status = "Checking...";
        int idx = rows.indexOf(row);
        if (idx >= 0) model.fireTableRowsUpdated(idx, idx);

        new Thread(new Runnable() {
            @Override public void run() {
                final HealthResult hr = RemoteHostStore.checkReachable(entry, 1500);
                SwingUtilities.invokeLater(new Runnable() {
                    @Override public void run() {
                        row.status = hr.message;
                        int i = rows.indexOf(row);
                        if (i >= 0) model.fireTableRowsUpdated(i, i);
                    }
                });
            }
        }, "studio-remote-check").start();
    }

    private final class SlaveTableModel extends AbstractTableModel {
        private final String[] cols = {"Use", "Slave IP", "Port", "Status"};

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
        @Override public boolean isCellEditable(int r, int c) { return c == 0 || c == 1 || c == 2; }

        @Override public Object getValueAt(int r, int c) {
            SlaveRow row = rows.get(r);
            switch (c) {
                case 0: return row.enabled;
                case 1: return row.host;
                case 2: return String.valueOf(row.port);
                default: return row.status;
            }
        }

        @Override public void setValueAt(Object val, int r, int c) {
            if (r < 0 || r >= rows.size()) return;
            SlaveRow row = rows.get(r);
            if (c == 0) {
                row.enabled = Boolean.TRUE.equals(val);
                fireTableCellUpdated(r, 0);
                persistAndSync();
                return;
            }
            String s = val == null ? "" : val.toString().trim();
            if (c == 1) {
                if (!RemoteHostStore.isValidIpEntry(s)) {
                    JOptionPane.showMessageDialog(RemoteSystemManagerDialog.this,
                            "Invalid IP address. Enter a valid IPv4 address (no letters, e.g. 10.156.215.13).",
                            "Invalid IP", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                HostPort hp = RemoteHostStore.parseHostPort(s, row.port);
                if (!hp.host.equals(row.host) || hp.port != row.port) {
                    row.host = hp.host;
                    row.port = hp.port;
                    fireTableRowsUpdated(r, r);
                    persistAndSync();
                    checkSingleRow(row);
                }
            } else if (c == 2) {
                if (!s.matches("\\d{1,5}")) {
                    JOptionPane.showMessageDialog(RemoteSystemManagerDialog.this,
                            "Port must be a number between 1 and 65535.",
                            "Invalid Port", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                int p = Integer.parseInt(s);
                if (p < 1 || p > 65535) {
                    JOptionPane.showMessageDialog(RemoteSystemManagerDialog.this,
                            "Port must be between 1 and 65535.",
                            "Invalid Port", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                if (p != row.port) {
                    row.port = p;
                    fireTableCellUpdated(r, 2);
                    persistAndSync();
                    checkSingleRow(row);
                }
            }
        }
    }

    private static final class StatusRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable table, Object value,
                boolean isSelected, boolean hasFocus, int row, int column) {
            Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (!isSelected) {
                String s = value == null ? "" : value.toString();
                if (s.startsWith("Online")) c.setForeground(new Color(0, 128, 0));
                else if (s.startsWith("Offline")) c.setForeground(new Color(180, 40, 40));
                else c.setForeground(table.getForeground());
            }
            return c;
        }
    }
}
