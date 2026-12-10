package com.studio.jmeter.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.UIResource;

/**
 * Smooth rounded frosted glass border for JScrollPane containers (Comments, Body Data, Tables, Trees).
 */
public final class GlassScrollBorder extends AbstractBorder implements UIResource {
    private static final float ARC = 12f;

    @Override public Insets getBorderInsets(Component c) {
        return new Insets(2, 2, 2, 2);
    }

    @Override public Insets getBorderInsets(Component c, Insets insets) {
        insets.set(2, 2, 2, 2);
        return insets;
    }

    @Override public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            RoundRectangle2D.Float inner = new RoundRectangle2D.Float(
                    x + 0.5f, y + 0.5f, width - 1f, height - 1f, ARC, ARC);
            Color outerFill = resolveOpaqueParentBg(c);
            Path2D.Float corners = new Path2D.Float(Path2D.WIND_EVEN_ODD);
            corners.append(new RectangleFill(x, y, width, height), false);
            corners.append(inner, false);
            g2.setColor(outerFill);
            g2.fill(corners);

            g2.setColor(GlassPalette.glassBorderColor());
            g2.draw(inner);
        } finally {
            g2.dispose();
        }
    }

    private static Color resolveOpaqueParentBg(Component c) {
        for (java.awt.Container p = c != null ? c.getParent() : null; p != null; p = p.getParent()) {
            if (p.isOpaque() && p.getBackground() != null) return p.getBackground();
        }
        return GlassPalette.panelBg();
    }

    private static final class RectangleFill extends java.awt.geom.Rectangle2D.Float {
        RectangleFill(float x, float y, float w, float h) { super(x, y, w, h); }
    }
}
