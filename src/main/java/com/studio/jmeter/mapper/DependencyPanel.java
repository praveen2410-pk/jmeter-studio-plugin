package com.studio.jmeter.mapper;

import com.studio.jmeter.mapper.DependencyModel.Edge;
import com.studio.jmeter.mapper.DependencyModel.SNode;
import com.studio.jmeter.ui.Gui;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.CubicCurve2D;
import java.util.HashMap;
import java.util.Map;
import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;

/** Mode B: API dependency graph with token / ID / variable flows and correlation suggestions. */
final class DependencyPanel extends JPanel {
    private static final int W = 230, H = 48, HGAP = 120, VGAP = 22, M = 24;
    private static final Color TOKEN = new Color(0xD32F2F), ID = new Color(0xF57C00), VAR = new Color(0x1976D2);

    private DependencyModel model = new DependencyModel();
    private final Map<SNode, Point> pos = new HashMap<SNode, Point>();
    private final DefaultListModel<DependencyModel.Suggestion> sugg = new DefaultListModel<DependencyModel.Suggestion>();

    private final JPanel canvas = new JPanel() {
        @Override protected void paintComponent(Graphics g0) { super.paintComponent(g0); draw((Graphics2D) g0); }
    };

    DependencyPanel() {
        super(new BorderLayout());
        canvas.setBackground(com.studio.jmeter.ui.StudioUi.surfaceBackground());
        canvas.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                for (SNode s : model.samplers) {
                    Point p = pos.get(s);
                    if (p != null && e.getX() >= p.x && e.getX() <= p.x + W && e.getY() >= p.y && e.getY() <= p.y + H) { Gui.select(s.node); return; }
                }
            }
        });
        final JList<DependencyModel.Suggestion> list = new JList<DependencyModel.Suggestion>(sugg);
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && list.getSelectedValue() != null) Gui.select(list.getSelectedValue().node);
            }
        });
        JPanel sp = new JPanel(new BorderLayout());
        sp.add(new JLabel("  Correlation suggestions (double-click to jump to the sampler)"), BorderLayout.NORTH);
        sp.add(new JScrollPane(list), BorderLayout.CENTER);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(canvas), sp);
        split.setResizeWeight(0.72);
        add(new JLabel("  Red = token / session flow   Orange = ID flow   Blue = other variables      Click a request to select it in the plan"), BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
    }

    void rebuild() {
        model = DependencyModel.build();
        pos.clear();
        int[] rows = new int[64];
        int maxX = 0, maxY = 0;
        for (SNode s : model.samplers) {
            int layer = Math.min(s.layer, 63);
            Point p = new Point(M + layer * (W + HGAP), M + rows[layer]++ * (H + VGAP));
            pos.put(s, p);
            maxX = Math.max(maxX, p.x + W); maxY = Math.max(maxY, p.y + H);
        }
        canvas.setPreferredSize(new Dimension(maxX + M, maxY + M));
        canvas.revalidate();
        canvas.repaint();
        sugg.clear();
        if (model.suggestions.isEmpty()) sugg.addElement(new DependencyModel.Suggestion("No correlation problems found.", null));
        for (DependencyModel.Suggestion s : model.suggestions) sugg.addElement(s);
    }

    private void draw(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Font base = getFont();
        g.setFont(base.deriveFont(Font.PLAIN, 11f));
        for (Edge e : model.edges) {
            Point a = pos.get(e.from), b = pos.get(e.to);
            if (a == null || b == null) continue;
            Color c = DependencyModel.isToken(e.var) ? TOKEN : DependencyModel.isId(e.var) ? ID : VAR;
            g.setColor(c);
            g.setStroke(new BasicStroke(2f));
            double x1 = a.x + W, y1 = a.y + H / 2.0, x2 = b.x, y2 = b.y + H / 2.0, dx = Math.max(40, (x2 - x1) / 2);
            g.draw(new CubicCurve2D.Double(x1, y1, x1 + dx, y1, x2 - dx, y2, x2, y2));
            g.fillPolygon(new int[]{(int) x2, (int) x2 - 8, (int) x2 - 8}, new int[]{(int) y2, (int) y2 - 4, (int) y2 + 4}, 3);
            String lbl = "${" + e.var + "}";
            FontMetrics fm = g.getFontMetrics();
            int lx = (int) ((x1 + x2) / 2) - fm.stringWidth(lbl) / 2, ly = (int) ((y1 + y2) / 2) - 4;
            g.setColor(new Color(255, 255, 255, 220));
            g.fillRect(lx - 2, ly - fm.getAscent(), fm.stringWidth(lbl) + 4, fm.getHeight());
            g.setColor(c);
            g.drawString(lbl, lx, ly);
        }
        for (SNode s : model.samplers) {
            Point p = pos.get(s);
            g.setColor(new Color(0x1E88E5));
            g.fillRoundRect(p.x, p.y, W, H, 12, 12);
            g.setColor(Color.WHITE);
            g.setFont(base.deriveFont(Font.BOLD, 12f));
            g.drawString(clip(g, s.name, W - 16), p.x + 8, p.y + 19);
            g.setFont(base.deriveFont(Font.PLAIN, 10f));
            g.drawString(clip(g, s.request, W - 16), p.x + 8, p.y + 36);
        }
        if (model.samplers.isEmpty()) { g.setColor(Color.GRAY); g.drawString("No samplers in the test plan.", M, M + 12); }
    }

    private static String clip(Graphics2D g, String s, int w) {
        FontMetrics fm = g.getFontMetrics();
        if (fm.stringWidth(s) <= w) return s;
        while (s.length() > 3 && fm.stringWidth(s + "...") > w) s = s.substring(0, s.length() - 1);
        return s + "...";
    }
}
