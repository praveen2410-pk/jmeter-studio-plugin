package com.studio.jmeter.ui;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import javax.swing.JComponent;
import javax.swing.LookAndFeel;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicTextFieldUI;
import javax.swing.text.JTextComponent;

/**
 * Full-capsule () frosted Liquid Glass TextFieldUI:
 * - Sets non-opaque rendering so no sharp square corners ever protrude outside () rounded ends.
 * - Paints subtle frosted glass gradient, top specular sheen, and soft glowing focus halo.
 * - Restores original opaque state cleanly on uninstall when switching Look &amp; Feel.
 */
public final class GlassTextFieldUI extends BasicTextFieldUI {
    private static final String ORIG_OPAQUE = "studio.tf.origOpaque";
    private JTextComponent editor;
    private FocusAdapter focusRepaint;
    private MouseAdapter hoverRepaint;
    private boolean hovered;

    public static ComponentUI createUI(JComponent c) {
        return new GlassTextFieldUI();
    }

    @Override public void installUI(JComponent c) {
        super.installUI(c);
        if (!(c instanceof JTextComponent)) return;
        editor = (JTextComponent) c;
        if (editor.getClientProperty(ORIG_OPAQUE) == null) {
            editor.putClientProperty(ORIG_OPAQUE, Boolean.valueOf(editor.isOpaque()));
        }
        editor.setOpaque(false);
        editor.setBorder(new GlassFieldBorder(4, 12));
        editor.setCaretColor(GlassPalette.textFg());

        focusRepaint = new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { editor.repaint(); }
            @Override public void focusLost(FocusEvent e) { editor.repaint(); }
        };
        hoverRepaint = new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { hovered = true; editor.repaint(); }
            @Override public void mouseExited(MouseEvent e) { hovered = false; editor.repaint(); }
        };
        editor.addFocusListener(focusRepaint);
        editor.addMouseListener(hoverRepaint);
    }

    @Override public void uninstallUI(JComponent c) {
        if (editor != null) {
            if (focusRepaint != null) editor.removeFocusListener(focusRepaint);
            if (hoverRepaint != null) editor.removeMouseListener(hoverRepaint);
            Object orig = editor.getClientProperty(ORIG_OPAQUE);
            if (orig instanceof Boolean) {
                LookAndFeel.installProperty(editor, "opaque", orig);
                editor.setOpaque(((Boolean) orig).booleanValue());
            }
            editor.putClientProperty(ORIG_OPAQUE, null);
        }
        editor = null;
        super.uninstallUI(c);
    }

    @Override protected void paintBackground(Graphics g) {
        JTextComponent c = getComponent();
        if (c == null) return;
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = c.getWidth();
            int h = c.getHeight();
            float arc = Math.min(Math.max(10f, h - 2f), 26f);
            boolean focused = c.isEnabled() && c.isEditable() && c.hasFocus();
            boolean active = c.isEnabled();
            Color base = GlassPalette.textBg();
            Color top, bottom, rim, border;

            if (!active) {
                top = GlassPalette.blend(base, GlassPalette.panelBg(), 0.45f);
                bottom = GlassPalette.panelBg();
                rim = new Color(255, 255, 255, 10);
                border = new Color(255, 255, 255, 22);
            } else if (focused) {
                top = GlassPalette.blend(base, new Color(36, 54, 86), 0.30f);
                bottom = GlassPalette.blend(base, Color.BLACK, 0.10f);
                rim = new Color(191, 219, 254, 65);
                border = GlassPalette.FOCUS_RING;
                g2.setColor(new Color(59, 130, 246, 48));
                g2.draw(new RoundRectangle2D.Float(0.25f, 0.25f, w - 0.5f, h - 0.5f, arc + 1f, arc + 1f));
            } else if (hovered) {
                top = GlassPalette.blend(base, Color.WHITE, 0.08f);
                bottom = base;
                rim = new Color(255, 255, 255, 36);
                border = new Color(255, 255, 255, 72);
            } else {
                top = GlassPalette.blend(base, Color.WHITE, 0.05f);
                bottom = GlassPalette.blend(base, Color.BLACK, 0.08f);
                rim = new Color(255, 255, 255, 24);
                border = new Color(255, 255, 255, 46);
            }

            GlassPalette.paintGlassCapsule(g2, 1f, 1f, w - 2f, h - 2f, arc, top, bottom, rim, border);
        } finally {
            g2.dispose();
        }
    }
}
