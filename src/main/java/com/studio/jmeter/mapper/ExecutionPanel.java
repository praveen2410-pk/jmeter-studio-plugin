package com.studio.jmeter.mapper;

import com.studio.jmeter.mapper.ExecutionStats.Snap;
import com.studio.jmeter.ui.Gui;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTabbedPane;
import javax.swing.Timer;
import javax.swing.table.DefaultTableModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;

/** Mode C: live execution map - one tile per request (running / passed / failed), response times, errors, throughput. */
public final class ExecutionPanel extends JPanel {
    private static final int TW = 200, TH = 66, GAP = 10;

    private final JLabel summary = new JLabel(" ");
    private final DefaultTableModel table = new DefaultTableModel(new String[]{"Request", "Samples", "Errors", "Error %", "Avg ms", "Min ms", "Max ms", "P90 ms", "State"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final DefaultTableModel errs = new DefaultTableModel(new String[]{"Time", "Request", "Code", "Message"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private List<Snap> snaps = new ArrayList<Snap>();
    private int tick;
    private final Timer timer;

    private final JPanel tiles = new JPanel() {
        @Override public Dimension getPreferredSize() {
            int w = Math.max(TW + GAP, getParent() == null ? 800 : getParent().getWidth());
            int cols = Math.max(1, (w - GAP) / (TW + GAP));
            int rows = (snaps.size() + cols - 1) / cols;
            return new Dimension(w, GAP + rows * (TH + GAP));
        }
        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int cols = Math.max(1, (getWidth() - GAP) / (TW + GAP));
            long now = System.currentTimeMillis();
            for (int i = 0; i < snaps.size(); i++) {
                Snap s = snaps.get(i);
                int x = GAP + (i % cols) * (TW + GAP), y = GAP + (i / cols) * (TH + GAP);
                boolean running = s.count > 0 && now - s.lastTs < 2500;
                Color c = s.count == 0 ? new Color(0x9E9E9E) : !s.lastOk ? new Color(0xD32F2F) : s.errors > 0 ? new Color(0xF9A825) : new Color(0x2E7D32);
                g.setColor(c);
                g.fillRoundRect(x, y, TW, TH, 12, 12);
                if (running) {
                    g.setColor(new Color(0x40C4FF));
                    g.setStroke(new BasicStroke(tick % 2 == 0 ? 4f : 2f));
                    g.drawRoundRect(x, y, TW, TH, 12, 12);
                }
                g.setColor(Color.WHITE);
                Font f = getFont();
                g.setFont(f.deriveFont(Font.BOLD, 12f));
                g.drawString(clip(s.label, 26), x + 8, y + 18);
                g.setFont(f.deriveFont(Font.PLAIN, 11f));
                String state = s.count == 0 ? "not run" : running ? "RUNNING" : !s.lastOk ? "FAILED" : s.errors > 0 ? "passed with errors" : "passed";
                g.drawString(state, x + 8, y + 34);
                g.drawString(s.count + " samples   " + s.errors + " err", x + 8, y + 50);
                if (s.count > 0) g.drawString("avg " + (long) s.avg + " ms  p90 " + (long) s.p90, x + 8, y + 62);
            }
        }
    };

    public ExecutionPanel() {
        super(new BorderLayout(4, 4));
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton reset = new JButton("Reset"), reload = new JButton("Reload requests from plan");
        reset.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { ExecutionStats.INSTANCE.reset(); refresh(); } });
        reload.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { loadPlan(); refresh(); } });
        top.add(reset); top.add(reload); top.add(summary);
        JTabbedPane lower = new JTabbedPane();
        lower.addTab("Metrics", new JScrollPane(new JTable(table)));
        lower.addTab("Errors", new JScrollPane(new JTable(errs)));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(tiles), lower);
        split.setResizeWeight(0.55);
        add(top, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        add(new JLabel("  Add a 'Studio Execution Mapper' listener (Add > Listener) to the test plan, then start the test."), BorderLayout.SOUTH);
        timer = new Timer(500, new ActionListener() { public void actionPerformed(ActionEvent e) { refresh(); } });
    }

    @Override public void addNotify() { super.addNotify(); loadPlan(); timer.start(); }

    @Override public void removeNotify() { timer.stop(); super.removeNotify(); }

    private void loadPlan() {
        try {
            List<String> names = new ArrayList<String>();
            for (JMeterTreeNode n : Gui.samplers()) names.add(n.getName());
            ExecutionStats.INSTANCE.ensureLabels(names);
        } catch (RuntimeException ignore) { }
    }

    private static String clip(String s, int n) { return s.length() <= n ? s : s.substring(0, n - 3) + "..."; }

    private void refresh() {
        tick++;
        snaps = ExecutionStats.INSTANCE.snapshot();
        long[] t = ExecutionStats.INSTANCE.totals();
        long total = t[0], err = t[1];
        double secs = Math.max(1, (t[4] - t[3]) / 1000.0);
        long active = 0, now = System.currentTimeMillis();
        for (Snap s : snaps) if (s.count > 0 && now - s.lastTs < 2500) active++;
        summary.setText(String.format("   Samples %d   Errors %d (%.1f%%)   Avg %d ms   P90 %d ms   Throughput %.1f/s   Active requests %d",
                total, err, total == 0 ? 0.0 : 100.0 * err / total, total == 0 ? 0 : t[2] / total, (long) ExecutionStats.INSTANCE.overallP90(), total / secs, active));
        table.setRowCount(0);
        for (Snap s : snaps) {
            table.addRow(new Object[]{s.label, s.count, s.errors, s.count == 0 ? "-" : String.format("%.1f", 100.0 * s.errors / s.count),
                (long) s.avg, s.min, s.max, (long) s.p90, s.count == 0 ? "not run" : s.lastOk ? "OK" : "FAILED"});
        }
        errs.setRowCount(0);
        for (String[] e : ExecutionStats.INSTANCE.errors()) errs.addRow(e);
        tiles.revalidate();
        tiles.repaint();
    }
}
