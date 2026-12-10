package com.studio.jmeter.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.UIManager;
import javax.swing.border.Border;

/**
 * Dynamic Liquid Glass color helpers that read JMeter's active UIManager palette
 * without mutating global UIManager defaults (safe for live Dark <-> Light switching).
 */
public final class GlassPalette {
    public static final Color PRIMARY_TOP = new Color(68, 114, 168);
    public static final Color PRIMARY_BOTTOM = new Color(52, 91, 138);

    public static final Color RUN_GREEN_TOP = new Color(34, 197, 94);
    public static final Color RUN_GREEN_BOTTOM = new Color(21, 128, 61);
    public static final Color RUN_GREEN_RIM = new Color(134, 239, 172, 170);

    public static final Color FOCUS_RING = new Color(96, 165, 250, 190);

    private GlassPalette() { }

    public static boolean isDarkTheme() {
        Color bg = panelBg();
        return (0.299 * bg.getRed() + 0.587 * bg.getGreen() + 0.114 * bg.getBlue()) < 128.0;
    }

    public static Color panelBg() {
        Color c = UIManager.getColor("Panel.background");
        return c != null ? c : new Color(40, 44, 52);
    }

    public static Color textFg() {
        Color c = UIManager.getColor("Label.foreground");
        return c != null ? c : (isDarkTheme() ? new Color(230, 235, 242) : new Color(30, 35, 42));
    }

    public static Color textBg() {
        Color c = UIManager.getColor("TextField.background");
        return c != null ? c : (isDarkTheme() ? new Color(30, 34, 42) : Color.WHITE);
    }

    public static Color mutedFg() {
        return blend(textFg(), panelBg(), 0.44f);
    }

    public static Color hairlineColor() {
        Color bg = panelBg();
        return isDarkTheme() ? blend(bg, Color.WHITE, 0.14f) : blend(bg, Color.BLACK, 0.12f);
    }

    public static Color surfaceBg() {
        Color bg = panelBg();
        Color tf = textBg();
        return isDarkTheme() ? blend(bg, tf, 0.45f) : blend(bg, tf, 0.70f);
    }

    public static Color glassBorderColor() {
        return isDarkTheme() ? new Color(255, 255, 255, 36) : new Color(15, 23, 42, 32);
    }

    public static Color glassHighlightColor() {
        return isDarkTheme() ? new Color(255, 255, 255, 24) : new Color(255, 255, 255, 160);
    }

    public static Color popupSurfaceBg() {
        return isDarkTheme() ? new Color(26, 32, 44) : surfaceBg();
    }

    /** Paints a frosted glass rounded capsule/pill with vertical gradient, top specular sheen, and soft rim border. */
    public static void paintGlassCapsule(Graphics2D g2, float x, float y, float w, float h, float arc,
            Color top, Color bottom, Color rim, Color border) {
        if (w <= 1f || h <= 1f) return;
        float clampedArc = Math.min(arc, Math.min(w, h));
        RoundRectangle2D.Float shape = new RoundRectangle2D.Float(x, y, w, h, clampedArc, clampedArc);
        g2.setPaint(new GradientPaint(x, y, top, x, y + h, bottom));
        g2.fill(shape);
        if (rim != null && w > 12f) {
            int inset = Math.max(4, Math.round(clampedArc * 0.35f));
            int rx1 = Math.round(x) + inset;
            int rx2 = Math.round(x + w) - inset;
            if (rx2 > rx1) {
                g2.setColor(rim);
                g2.drawLine(rx1, Math.round(y + 1f), rx2, Math.round(y + 1f));
            }
        }
        if (border != null) {
            g2.setColor(border);
            g2.draw(shape);
        }
    }

    public static Border hairlineBorder() {
        return BorderFactory.createLineBorder(hairlineColor(), 1);
    }

    public static Color validDotColor() {
        return isDarkTheme() ? new Color(74, 222, 128) : new Color(34, 139, 86);
    }

    public static Color warnDotColor() {
        return isDarkTheme() ? new Color(251, 191, 36) : new Color(180, 110, 20);
    }

    public static Color errorDotColor() {
        return isDarkTheme() ? new Color(248, 113, 113) : new Color(196, 56, 56);
    }

    public static Color duplicateDotColor() {
        return isDarkTheme() ? new Color(192, 132, 252) : new Color(115, 68, 186);
    }

    /** Soft pastel [background, foreground, border] for status pills. */
    public static Color[] badgeColors(String key) {
        boolean dark = isDarkTheme();
        if ("ADDED".equals(key)) {
            return dark
                    ? new Color[]{new Color(22, 68, 46), new Color(110, 231, 160), new Color(52, 140, 92)}
                    : new Color[]{new Color(230, 244, 234), new Color(24, 114, 62), new Color(184, 224, 198)};
        }
        if ("MODIFIED".equals(key) || "VALUE_CHANGED".equals(key)) {
            return dark
                    ? new Color[]{new Color(74, 54, 22), new Color(252, 211, 108), new Color(142, 104, 42)}
                    : new Color[]{new Color(254, 245, 224), new Color(162, 94, 12), new Color(240, 214, 162)};
        }
        if ("REMOVED".equals(key)) {
            return dark
                    ? new Color[]{new Color(78, 30, 36), new Color(252, 146, 152), new Color(148, 56, 66)}
                    : new Color[]{new Color(252, 232, 232), new Color(180, 42, 42), new Color(238, 188, 188)};
        }
        if ("DUPLICATE".equals(key)) {
            return dark
                    ? new Color[]{new Color(56, 36, 82), new Color(210, 174, 252), new Color(112, 76, 162)}
                    : new Color[]{new Color(242, 235, 253), new Color(102, 54, 174), new Color(214, 196, 242)};
        }
        return dark
                ? new Color[]{new Color(44, 50, 62), new Color(172, 184, 200), new Color(76, 86, 104)}
                : new Color[]{new Color(238, 241, 244), new Color(88, 96, 106), new Color(210, 215, 222)};
    }

    public static Icon dotIcon(final Color color, final int size) {
        return new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(color);
                    g2.fillOval(x, y, size, size);
                } finally {
                    g2.dispose();
                }
            }
            @Override public int getIconWidth() { return size; }
            @Override public int getIconHeight() { return size; }
        };
    }

    public static Color blend(Color a, Color b, float ratio) {
        float r = Math.max(0f, Math.min(1f, ratio));
        float inv = 1f - r;
        return new Color(
                clamp(Math.round(a.getRed() * inv + b.getRed() * r)),
                clamp(Math.round(a.getGreen() * inv + b.getGreen() * r)),
                clamp(Math.round(a.getBlue() * inv + b.getBlue() * r)));
    }

    private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }
}
