package com.studio.jmeter.mapper;

import com.studio.jmeter.ui.Gui;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.gui.util.MenuFactory;
import org.apache.jmeter.testelement.TestElement;

/** Mode A: the real JMX structure as a diagram. Click selects, drag a box onto another to move it, right-click toggles enabled. */
final class HierarchyPanel extends JPanel {
    private static final int W = 190, H = 40, HGAP = 46, VGAP = 12, M = 20;

    private static final class Box {
        JMeterTreeNode node; int x, y; String kind;
        boolean contains(Point p) { return p.x >= x && p.x <= x + W && p.y >= y && p.y <= y + H; }
    }

    private final List<Box> boxes = new ArrayList<Box>();
    private final Map<JMeterTreeNode, Box> map = new HashMap<JMeterTreeNode, Box>();
    private int row;
    private Box drag, hover;
    private Point dragPt, pressPt;

    HierarchyPanel() {
        setBackground(Color.WHITE);
        MouseAdapter ma = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                pressPt = e.getPoint();
                Box b = at(e.getPoint());
                if (e.isPopupTrigger()) { popup(e, b); return; }
                drag = b; dragPt = e.getPoint();
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (drag == null) return;
                dragPt = e.getPoint();
                hover = at(dragPt);
                repaint();
            }
            @Override public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) { popup(e, at(e.getPoint())); return; }
                Box d = drag, target = at(e.getPoint());
                drag = null; hover = null;
                boolean moved = pressPt != null && pressPt.distance(e.getPoint()) > 6;
                if (d != null && !moved) Gui.select(d.node);
                else if (d != null && target != null && target != d) moveNode(d.node, target.node);
                repaint();
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
        setToolTipText("");
    }

    @Override public String getToolTipText(MouseEvent e) {
        Box b = at(e.getPoint());
        return b == null ? null : b.kind + ": " + b.node.getName() + (b.node.isEnabled() ? "" : " (disabled)");
    }

    void rebuild() {
        boxes.clear(); map.clear(); row = 0;
        GuiPackage gp = GuiPackage.getInstance();
        if (gp != null) {
            JMeterTreeNode root = (JMeterTreeNode) gp.getTreeModel().getRoot();
            for (int i = 0; i < root.getChildCount(); i++) place((JMeterTreeNode) root.getChildAt(i), 0);
        }
        int maxX = 0, maxY = 0;
        for (Box b : boxes) { maxX = Math.max(maxX, b.x + W); maxY = Math.max(maxY, b.y + H); }
        setPreferredSize(new Dimension(maxX + M, maxY + M));
        revalidate();
        repaint();
    }

    private int place(JMeterTreeNode n, int depth) {
        Box b = new Box();
        b.node = n;
        TestElement te = n.getTestElement();
        b.kind = te == null ? "Other" : NodeKind.of(te);
        b.x = M + depth * (W + HGAP);
        if (n.getChildCount() == 0) {
            b.y = M + row++ * (H + VGAP);
        } else {
            int first = 0, last = 0;
            for (int i = 0; i < n.getChildCount(); i++) {
                int cy = place((JMeterTreeNode) n.getChildAt(i), depth + 1);
                if (i == 0) first = cy;
                last = cy;
            }
            b.y = (first + last) / 2;
        }
        boxes.add(b);
        map.put(n, b);
        return b.y;
    }

    private Box at(Point p) {
        for (int i = boxes.size() - 1; i >= 0; i--) if (boxes.get(i).contains(p)) return boxes.get(i);
        return null;
    }

    private void popup(MouseEvent e, final Box b) {
        if (b == null) return;
        JPopupMenu pm = new JPopupMenu();
        JMenuItem sel = new JMenuItem("Select in test plan");
        sel.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { Gui.select(b.node); } });
        JMenuItem en = new JMenuItem(b.node.isEnabled() ? "Disable" : "Enable");
        en.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent ev) {
                b.node.setEnabled(!b.node.isEnabled());
                GuiPackage.getInstance().getTreeModel().nodeChanged(b.node);
                GuiPackage.getInstance().setDirty(true);
                repaint();
            }
        });
        pm.add(sel); pm.add(en);
        pm.show(this, e.getX(), e.getY());
    }

    private void moveNode(JMeterTreeNode node, JMeterTreeNode target) {
        if (node.getParent() == null || node.getParent() == target) return;
        for (javax.swing.tree.TreeNode t = target; t != null; t = t.getParent())
            if (t == node) { JOptionPane.showMessageDialog(this, "A component cannot be moved into its own child.", "Studio", JOptionPane.WARNING_MESSAGE); return; }
        if (!canAdd(target, node)) {
            JOptionPane.showMessageDialog(this, "JMeter does not allow a '" + NodeKind.of(node.getTestElement()) + "' inside '" + target.getName() + "'.", "Studio", JOptionPane.WARNING_MESSAGE);
            return;
        }
        GuiPackage gp = GuiPackage.getInstance();
        try { gp.updateCurrentGui(); } catch (Exception ignore) { }
        JMeterTreeModel m = gp.getTreeModel();
        m.removeNodeFromParent(node);
        m.insertNodeInto(node, target, target.getChildCount());
        gp.setDirty(true);
        rebuild();
        gp.getMainFrame().repaint();
    }

    /** MenuFactory.canAddTo exists with slightly different signatures across 5.x builds, so look it up reflectively. */
    private static boolean canAdd(JMeterTreeNode parent, JMeterTreeNode child) {
        try {
            Method m = MenuFactory.class.getMethod("canAddTo", JMeterTreeNode.class, JMeterTreeNode[].class);
            return (Boolean) m.invoke(null, parent, new JMeterTreeNode[]{child});
        } catch (Exception e1) {
            try {
                Method m = MenuFactory.class.getMethod("canAddTo", JMeterTreeNode.class, TestElement.class);
                return (Boolean) m.invoke(null, parent, child.getTestElement());
            } catch (Exception e2) { return false; }
        }
    }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(1.4f));
        g.setColor(new Color(0xB0BEC5));
        for (Box b : boxes) {
            JMeterTreeNode p = (JMeterTreeNode) b.node.getParent();
            Box pb = p == null ? null : map.get(p);
            if (pb == null) continue;
            int x1 = pb.x + W, y1 = pb.y + H / 2, x2 = b.x, y2 = b.y + H / 2, mx = x1 + HGAP / 2;
            g.drawLine(x1, y1, mx, y1); g.drawLine(mx, y1, mx, y2); g.drawLine(mx, y2, x2, y2);
        }
        Font base = getFont();
        for (Box b : boxes) {
            Color c = NodeKind.color(b.kind);
            boolean on = b.node.isEnabled();
            g.setColor(on ? c : new Color(0xBDBDBD));
            g.fillRoundRect(b.x, b.y, W, H, 12, 12);
            if (b == hover && drag != null && b != drag) { g.setColor(Color.ORANGE); g.setStroke(new BasicStroke(3f)); g.drawRoundRect(b.x, b.y, W, H, 12, 12); g.setStroke(new BasicStroke(1.4f)); }
            g.setColor(Color.WHITE);
            g.setFont(base.deriveFont(Font.PLAIN, 9f));
            g.drawString(b.kind.toUpperCase(), b.x + 8, b.y + 13);
            g.setFont(base.deriveFont(Font.BOLD, 12f));
            FontMetrics fm = g.getFontMetrics();
            String name = b.node.getName();
            while (name.length() > 3 && fm.stringWidth(name) > W - 16) name = name.substring(0, name.length() - 2);
            if (!name.equals(b.node.getName())) name += "...";
            g.drawString(name, b.x + 8, b.y + 30);
        }
        if (drag != null && dragPt != null) {
            g.setColor(new Color(30, 136, 229, 140));
            g.fillRoundRect(dragPt.x - W / 2, dragPt.y - H / 2, W, H, 12, 12);
        }
    }
}
