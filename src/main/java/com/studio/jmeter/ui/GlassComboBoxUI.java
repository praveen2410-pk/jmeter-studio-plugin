package com.studio.jmeter.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.geom.Path2D;
import java.awt.BasicStroke;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicComboPopup;
import javax.swing.plaf.basic.ComboPopup;

/**
 * Full-capsule () frosted Liquid Glass ComboBoxUI matching GlassTextFieldUI inputs.
 */
public final class GlassComboBoxUI extends BasicComboBoxUI {
    private static final String ORIG_OPAQUE = "studio.cb.origOpaque";

    public static ComponentUI createUI(JComponent c) {
        return new GlassComboBoxUI();
    }

    @Override public void installUI(JComponent c) {
        super.installUI(c);
        if (comboBox != null) {
            if (comboBox.getClientProperty(ORIG_OPAQUE) == null) {
                comboBox.putClientProperty(ORIG_OPAQUE, Boolean.valueOf(comboBox.isOpaque()));
            }
            comboBox.setOpaque(false);
            comboBox.setBorder(new BorderUIResource.EmptyBorderUIResource(2, 10, 2, 4));
            comboBox.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
    }

    @Override public void uninstallUI(JComponent c) {
        if (comboBox != null) {
            Object orig = comboBox.getClientProperty(ORIG_OPAQUE);
            if (orig instanceof Boolean) comboBox.setOpaque(((Boolean) orig).booleanValue());
            comboBox.putClientProperty(ORIG_OPAQUE, null);
            comboBox.setCursor(null);
        }
        super.uninstallUI(c);
    }

    @Override protected JButton createArrowButton() {
        JButton b = new JButton() {
            @Override public void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int w = getWidth(), h = getHeight();
                    float cx = w / 2f;
                    float cy = h / 2f;
                    Stroke old = g2.getStroke();
                    g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.setColor(comboBox != null && comboBox.isEnabled() ? GlassPalette.textFg() : GlassPalette.mutedFg());
                    Path2D.Float chevron = new Path2D.Float();
                    chevron.moveTo(cx - 4f, cy - 2f);
                    chevron.lineTo(cx, cy + 2.5f);
                    chevron.lineTo(cx + 4f, cy - 2f);
                    g2.draw(chevron);
                    g2.setStroke(old);
                } finally {
                    g2.dispose();
                }
            }
        };
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setPreferredSize(new Dimension(22, 22));
        return b;
    }

    @Override protected void configureEditor() {
        super.configureEditor();
        if (editor instanceof JComponent) {
            JComponent jc = (JComponent) editor;
            jc.setOpaque(false);
            jc.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
            jc.setForeground(GlassPalette.textFg());
        }
    }

    @Override protected ComboPopup createPopup() {
        BasicComboPopup p = new BasicComboPopup(comboBox) {
            @Override protected JList<Object> createList() {
                JList<Object> l = super.createList();
                l.setBackground(GlassPalette.popupSurfaceBg());
                l.setForeground(GlassPalette.textFg());
                l.setSelectionBackground(new Color(52, 92, 152));
                l.setSelectionForeground(Color.WHITE);
                return l;
            }
        };
        p.setBorder(new GlassPopupSupport.GlassPopupBorder());
        return p;
    }

    @Override public void paint(Graphics g, JComponent c) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = c.getWidth();
            int h = c.getHeight();
            float arc = Math.min(Math.max(10f, h - 2f), 26f);
            boolean focused = comboBox.isEnabled() && (comboBox.hasFocus() || isPopupVisible(comboBox));
            Color surf = GlassPalette.surfaceBg();
            Color top = GlassPalette.blend(surf, Color.WHITE, 0.08f);
            Color bot = GlassPalette.blend(surf, Color.BLACK, 0.08f);
            Color rim = focused ? new Color(191, 219, 254, 70) : new Color(255, 255, 255, 28);
            Color border = focused ? GlassPalette.FOCUS_RING : new Color(255, 255, 255, 48);
            GlassPalette.paintGlassCapsule(g2, 1f, 1f, w - 2f, h - 2f, arc, top, bot, rim, border);
        } finally {
            g2.dispose();
        }
        Rectangle rect = rectangleForCurrentValue();
        paintCurrentValue(g, rect, false);
    }

    @Override public void paintCurrentValue(Graphics g, Rectangle bounds, boolean hasFocus) {
        if (comboBox == null || bounds == null) return;
        @SuppressWarnings("unchecked")
        ListCellRenderer<Object> renderer = (ListCellRenderer<Object>) comboBox.getRenderer();
        Component comp = renderer.getListCellRendererComponent(listBox, comboBox.getSelectedItem(), -1, false, false);
        comp.setFont(comboBox.getFont());
        comp.setForeground(comboBox.isEnabled() ? GlassPalette.textFg() : GlassPalette.mutedFg());
        if (comp instanceof JComponent) ((JComponent) comp).setOpaque(false);
        currentValuePane.paintComponent(g, comp, comboBox, bounds.x, bounds.y, bounds.width, bounds.height, false);
    }

    @Override public Dimension getMinimumSize(JComponent c) {
        Dimension d = super.getMinimumSize(c);
        Insets in = c.getInsets();
        return new Dimension(Math.max(d.width, 64), Math.max(d.height + (in != null ? 2 : 4), 26));
    }
}
