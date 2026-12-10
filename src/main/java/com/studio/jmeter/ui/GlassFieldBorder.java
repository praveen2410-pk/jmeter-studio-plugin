package com.studio.jmeter.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import javax.swing.JTextField;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.UIResource;

/**
 * Full-capsule () rounded border with smooth focus ring and inner padding for Liquid Glass inputs.
 */
public final class GlassFieldBorder extends AbstractBorder implements UIResource {
    private static final float MAX_PILL_ARC = 26f;
    private final int padV;
    private final int padH;

    public GlassFieldBorder() {
        this(4, 12);
    }

    public GlassFieldBorder(int padV, int padH) {
        this.padV = padV;
        this.padH = padH;
    }

    @Override public Insets getBorderInsets(Component c) {
        return new Insets(padV, padH, padV, padH);
    }

    @Override public Insets getBorderInsets(Component c, Insets insets) {
        insets.set(padV, padH, padV, padH);
        return insets;
    }

    @Override public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
        if (c instanceof JTextField && ((JTextField) c).getUI() instanceof GlassTextFieldUI) {
            return; // GlassTextFieldUI renders the capsule background and border together cleanly
        }
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean focused = c != null && c.isEnabled() && c.hasFocus();
            boolean dark = GlassPalette.isDarkTheme();
            Color border;
            if (focused) {
                border = GlassPalette.FOCUS_RING;
            } else if (c != null && !c.isEnabled()) {
                border = dark ? new Color(255, 255, 255, 18) : new Color(220, 226, 234);
            } else {
                border = GlassPalette.glassBorderColor();
            }
            float arc = Math.min(Math.max(10f, height - 2f), MAX_PILL_ARC);
            g2.setColor(border);
            g2.draw(new RoundRectangle2D.Float(x + 0.5f, y + 0.5f, width - 1.5f, height - 1.5f, arc, arc));
        } finally {
            g2.dispose();
        }
    }
}
