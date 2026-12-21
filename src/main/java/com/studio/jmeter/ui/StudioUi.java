package com.studio.jmeter.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.border.Border;
import javax.swing.plaf.BorderUIResource;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;

/**
 * Frosted Dark Liquid Glass layout, card, button, and table helpers for Studio dialogs.
 */
public final class StudioUi {
    public static final int OUTER_MARGIN = 14;
    public static final int GAP = 8;
    public static final int ROW_HEIGHT = 28;

    private StudioUi() { }

    public static Border outerBorder() {
        return BorderFactory.createEmptyBorder(OUTER_MARGIN, OUTER_MARGIN, OUTER_MARGIN, OUTER_MARGIN);
    }

    public static Color mutedForeground() { return GlassPalette.mutedFg(); }
    public static Color surfaceBackground() { return GlassPalette.surfaceBg(); }
    public static Color validDotColor() { return GlassPalette.validDotColor(); }
    public static Color warnDotColor() { return GlassPalette.warnDotColor(); }
    public static Color errorDotColor() { return GlassPalette.errorDotColor(); }
    public static Color duplicateDotColor() { return GlassPalette.duplicateDotColor(); }
    public static Color[] badgeColors(String key) { return GlassPalette.badgeColors(key); }
    public static Icon dotIcon(Color color, int size) { return GlassPalette.dotIcon(color, size); }

    /** Card panel: frosted glass when Dark Liquid Glass is active, native JMeter panel otherwise. */
    public static JPanel cardPanel(LayoutManager layout) {
        if (!LiquidGlassInstaller.isDarkGlassActive()) {
            JPanel p = new JPanel(layout);
            p.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createEtchedBorder(),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)));
            return p;
        }
        JPanel p = new JPanel(layout) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int w = getWidth(), h = getHeight();
                    RoundRectangle2D.Float rr = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, 14f, 14f);
                    Color surf = GlassPalette.surfaceBg();
                    if (GlassPalette.isDarkTheme()) {
                        g2.setPaint(new GradientPaint(0, 0, GlassPalette.blend(surf, Color.WHITE, 0.05f),
                                0, h, GlassPalette.blend(surf, Color.BLACK, 0.08f)));
                        g2.fill(rr);
                        g2.setColor(GlassPalette.glassHighlightColor());
                        g2.drawLine(8, 1, Math.max(8, w - 9), 1);
                        g2.setColor(GlassPalette.glassBorderColor());
                        g2.draw(rr);
                    } else {
                        g2.setColor(surf);
                        g2.fill(rr);
                        g2.setColor(GlassPalette.hairlineColor());
                        g2.draw(rr);
                    }
                } finally {
                    g2.dispose();
                }
            }
        };
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        return p;
    }

    public static JButton primaryButton(String text) {
        JButton b = styleButton(new JButton(text));
        if (LiquidGlassInstaller.isDarkGlassActive()) {
            b.putClientProperty(GlassButtonUI.KEY_PRIMARY, Boolean.TRUE);
        }
        if (b.getFont() != null) b.setFont(b.getFont().deriveFont(Font.BOLD));
        return b;
    }

    public static JButton secondaryButton(String text) {
        return styleButton(new JButton(text));
    }

    public static JButton styleButton(JButton b) {
        if (LiquidGlassInstaller.isDarkGlassActive()) {
            b.setMargin(new Insets(6, 14, 6, 14));
            b.setUI(new GlassButtonUI());
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        return b;
    }

    public static void styleTable(JTable table) {
        table.setRowHeight(ROW_HEIGHT);
        table.setShowVerticalLines(false);
        table.setShowHorizontalLines(true);
        table.setGridColor(GlassPalette.hairlineColor());
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setFillsViewportHeight(true);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        JTableHeader hdr = table.getTableHeader();
        if (hdr != null) {
            hdr.setReorderingAllowed(false);
            if (hdr.getFont() != null) hdr.setFont(hdr.getFont().deriveFont(Font.BOLD));
        }
    }

    public static JScrollPane smoothScroll(Component view) {
        JScrollPane sp = new JScrollPane(view,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        if (LiquidGlassInstaller.isDarkGlassActive()) {
            sp.setBorder(new GlassScrollBorder());
            LiquidGlassInstaller.configureSmoothScroll(sp);
        }
        return sp;
    }

    public static DefaultTableCellRenderer paddedCellRenderer() {
        return new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable table, Object value,
                    boolean isSelected, boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                if (c instanceof JLabel) {
                    ((JLabel) c).setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
                }
                return c;
            }
        };
    }
}
