package com.studio.jmeter.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import javax.swing.AbstractButton;
import javax.swing.ButtonModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JScrollBar;
import javax.swing.JSpinner;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicArrowButton;
import javax.swing.plaf.basic.BasicButtonUI;

/**
 * Adaptive Liquid Glass ButtonUI:
 * - JMeter's main Start ("start") button renders as a bold emerald-green Run pill.
 * - Toolbar action buttons render as frosted translucent glass pills with semantic accents:
 *   ruby (Stop/Shutdown), sapphire (New/Open/Save/Templates), violet (Search/Reset/Clear),
 *   teal (Start no timers), amber/slate (Logs warning badge & utility icons).
 * - Dialog buttons render as smooth rounded frosted glass pills.
 */
public final class GlassButtonUI extends BasicButtonUI {
    public static final String KEY_PRIMARY = "studio.glass.primary";
    public static final String KEY_COMPACT = "studio.glass.compact";
    private static final int ARC = 14;
    private static final String ORIG_PREFIX = "studio.orig.";

    private enum Tone { SAPPHIRE, TEAL, RUBY, VIOLET, AMBER, SLATE }

    public static ComponentUI createUI(JComponent c) {
        return new GlassButtonUI();
    }

    @Override public void installUI(JComponent c) {
        super.installUI(c);
        if (!(c instanceof AbstractButton)) return;
        AbstractButton b = (AbstractButton) c;
        if (isInternalArrow(b)) return;
        saveOrig(b);
        b.setRolloverEnabled(true);
        b.setFocusPainted(false);
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (isRunButton(b)) {
            b.setMargin(new Insets(4, 13, 4, 13));
        } else if (isToolbarBadge(b)) {
            b.setMargin(new Insets(4, 9, 4, 9));
        } else if (isToolbarIcon(b)) {
            b.setMargin(new Insets(4, 6, 4, 6));
        } else if (Boolean.TRUE.equals(b.getClientProperty(KEY_COMPACT))) {
            b.setMargin(new Insets(3, 10, 3, 10));
        } else {
            Insets m = b.getMargin();
            if (m == null || m.top < 5 || m.left < 10) {
                b.setMargin(new Insets(5, 13, 5, 13));
            }
        }
    }

    @Override public void uninstallUI(JComponent c) {
        if (c instanceof AbstractButton) {
            restoreOrig((AbstractButton) c);
        }
        super.uninstallUI(c);
    }

    private static void saveOrig(AbstractButton b) {
        if (b.getClientProperty(ORIG_PREFIX + "saved") != null) return;
        b.putClientProperty(ORIG_PREFIX + "saved", Boolean.TRUE);
        b.putClientProperty(ORIG_PREFIX + "opaque", Boolean.valueOf(b.isOpaque()));
        b.putClientProperty(ORIG_PREFIX + "contentAreaFilled", Boolean.valueOf(b.isContentAreaFilled()));
        b.putClientProperty(ORIG_PREFIX + "borderPainted", Boolean.valueOf(b.isBorderPainted()));
        b.putClientProperty(ORIG_PREFIX + "focusPainted", Boolean.valueOf(b.isFocusPainted()));
        b.putClientProperty(ORIG_PREFIX + "margin", b.getMargin());
        b.putClientProperty(ORIG_PREFIX + "cursor", b.isCursorSet() ? b.getCursor() : null);
    }

    private static void restoreOrig(AbstractButton b) {
        if (b.getClientProperty(ORIG_PREFIX + "saved") == null) return;
        b.setOpaque(!Boolean.FALSE.equals(b.getClientProperty(ORIG_PREFIX + "opaque")));
        b.setContentAreaFilled(!Boolean.FALSE.equals(b.getClientProperty(ORIG_PREFIX + "contentAreaFilled")));
        b.setBorderPainted(!Boolean.FALSE.equals(b.getClientProperty(ORIG_PREFIX + "borderPainted")));
        b.setFocusPainted(!Boolean.FALSE.equals(b.getClientProperty(ORIG_PREFIX + "focusPainted")));
        Object m = b.getClientProperty(ORIG_PREFIX + "margin");
        if (m instanceof Insets) b.setMargin((Insets) m);
        Object cur = b.getClientProperty(ORIG_PREFIX + "cursor");
        b.setCursor(cur instanceof Cursor ? (Cursor) cur : null);
        b.putClientProperty(ORIG_PREFIX + "saved", null);
    }

    @Override public Dimension getPreferredSize(JComponent c) {
        if (!(c instanceof AbstractButton)) return super.getPreferredSize(c);
        AbstractButton b = (AbstractButton) c;
        if (isInternalArrow(b)) return super.getPreferredSize(c);

        if (isRunButton(b)) {
            Font f = b.getFont();
            Font bold = f != null ? f.deriveFont(Font.BOLD) : new Font("SansSerif", Font.BOLD, 12);
            FontMetrics fm = b.getFontMetrics(bold);
            return new Dimension(Math.max(70, fm.stringWidth("Run") + 36), 28);
        }

        Icon icon = b.getIcon();
        String text = b.getText();
        if (isToolbarBadge(b)) {
            int iw = icon != null ? icon.getIconWidth() : 16;
            int ih = icon != null ? icon.getIconHeight() : 16;
            FontMetrics fm = b.getFontMetrics(b.getFont());
            int tw = text != null ? fm.stringWidth(text.trim()) : 0;
            return new Dimension(Math.max(40, iw + tw + 22), Math.max(28, ih + 10));
        }
        if (isToolbarIcon(b)) {
            int iw = icon != null ? icon.getIconWidth() : 16;
            int ih = icon != null ? icon.getIconHeight() : 16;
            return new Dimension(Math.max(28, iw + 12), Math.max(28, ih + 10));
        }

        Insets m = b.getMargin();
        int padH = m != null ? (m.left + m.right) : 26;
        int padV = m != null ? (m.top + m.bottom) : 10;
        FontMetrics fm = b.getFontMetrics(b.getFont());
        int textW = (text == null || text.isEmpty()) ? 0 : fm.stringWidth(text);
        int iconW = icon != null ? icon.getIconWidth() + (textW > 0 ? b.getIconTextGap() : 0) : 0;
        int iconH = icon != null ? icon.getIconHeight() : 0;
        int w = textW + iconW + padH + 4;
        int h = Math.max(fm.getHeight(), iconH) + padV;
        boolean compact = Boolean.TRUE.equals(b.getClientProperty(KEY_COMPACT));
        return new Dimension(Math.max(w, compact ? 46 : 56), Math.max(h, compact ? 24 : 28));
    }

    @Override public void paint(Graphics g, JComponent c) {
        if (!(c instanceof AbstractButton)) {
            super.paint(g, c);
            return;
        }
        AbstractButton b = (AbstractButton) c;
        if (isInternalArrow(b)) {
            super.paint(g, c);
            return;
        }

        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            int w = b.getWidth();
            int h = b.getHeight();
            ButtonModel model = b.getModel();
            boolean enabled = b.isEnabled();
            boolean hover = enabled && model.isRollover();
            boolean pressed = enabled && model.isPressed();
            boolean dark = GlassPalette.isDarkTheme();

            if (isRunButton(b)) {
                paintRunButton(g2, b, w, h, enabled, hover, pressed);
                return;
            }

            if (isToolbarIcon(b) || isToolbarBadge(b)) {
                paintToolbarButton(g2, b, w, h, enabled, hover, pressed, dark);
                return;
            }

            paintStandardButton(g2, b, w, h, enabled, hover, pressed, dark);
        } finally {
            g2.dispose();
        }
    }

    private void paintToolbarButton(Graphics2D g2, AbstractButton b, int w, int h,
            boolean enabled, boolean hover, boolean pressed, boolean dark) {
        Tone tone = toolbarTone(b);
        Color[] colors = resolveToolbarColors(tone, enabled, hover, pressed, dark);
        GlassPalette.paintGlassCapsule(g2, 1f, 1.5f, w - 2f, h - 3f, Math.min(h - 3f, 14f),
                colors[0], colors[1], colors[2], colors[3]);

        if (isToolbarBadge(b)) {
            paintIconAndText(g2, b, w, h, enabled, false, enabled ? colors[4] : GlassPalette.mutedFg());
            return;
        }
        Icon ic = enabled ? b.getIcon() : b.getDisabledIcon();
        if (ic == null) ic = b.getIcon();
        if (ic != null) {
            ic.paintIcon(b, g2, (w - ic.getIconWidth()) / 2, (h - ic.getIconHeight()) / 2);
        }
    }

    private void paintStandardButton(Graphics2D g2, AbstractButton b, int w, int h,
            boolean enabled, boolean hover, boolean pressed, boolean dark) {
        boolean primary = isPrimaryButton(b);
        Color panel = GlassPalette.panelBg();
        Color top, bottom, border, rim, fg;

        if (primary) {
            Color baseTop = GlassPalette.PRIMARY_TOP;
            Color baseBot = GlassPalette.PRIMARY_BOTTOM;
            if (!enabled) {
                top = GlassPalette.blend(baseTop, panel, 0.65f);
                bottom = GlassPalette.blend(baseBot, panel, 0.65f);
                border = GlassPalette.hairlineColor();
                rim = GlassPalette.glassHighlightColor();
                fg = GlassPalette.mutedFg();
            } else if (pressed) {
                top = GlassPalette.blend(baseBot, Color.BLACK, 0.14f);
                bottom = top;
                border = new Color(147, 197, 253, 150);
                rim = new Color(255, 255, 255, 24);
                fg = Color.WHITE;
            } else if (hover) {
                top = GlassPalette.blend(baseTop, Color.WHITE, 0.14f);
                bottom = GlassPalette.blend(baseBot, Color.WHITE, 0.08f);
                border = new Color(147, 197, 253, 170);
                rim = new Color(255, 255, 255, 76);
                fg = Color.WHITE;
            } else {
                top = baseTop;
                bottom = baseBot;
                border = new Color(125, 175, 235, 125);
                rim = new Color(255, 255, 255, 56);
                fg = Color.WHITE;
            }
        } else if (dark) {
            Color surf = GlassPalette.surfaceBg();
            if (!enabled) {
                top = GlassPalette.blend(surf, panel, 0.4f);
                bottom = panel;
                border = new Color(255, 255, 255, 20);
                rim = new Color(255, 255, 255, 8);
                fg = GlassPalette.mutedFg();
            } else if (pressed) {
                top = GlassPalette.blend(surf, Color.BLACK, 0.12f);
                bottom = surf;
                border = new Color(255, 255, 255, 62);
                rim = new Color(255, 255, 255, 16);
                fg = GlassPalette.textFg();
            } else if (hover) {
                top = GlassPalette.blend(surf, Color.WHITE, 0.14f);
                bottom = GlassPalette.blend(surf, Color.WHITE, 0.06f);
                border = new Color(147, 197, 253, 110);
                rim = new Color(255, 255, 255, 48);
                fg = Color.WHITE;
            } else {
                top = GlassPalette.blend(surf, Color.WHITE, 0.07f);
                bottom = GlassPalette.blend(surf, Color.BLACK, 0.06f);
                border = new Color(255, 255, 255, 40);
                rim = new Color(255, 255, 255, 26);
                fg = GlassPalette.textFg();
            }
        } else {
            top = Color.WHITE;
            bottom = new Color(242, 245, 250);
            border = new Color(200, 210, 222);
            rim = Color.WHITE;
            fg = enabled ? GlassPalette.textFg() : GlassPalette.mutedFg();
        }

        GlassPalette.paintGlassCapsule(g2, 0.5f, 0.5f, w - 1f, h - 1.5f, Math.min(h - 2f, ARC),
                top, bottom, rim, border);

        if (b.isFocusOwner() && enabled) {
            g2.setColor(GlassPalette.FOCUS_RING);
            g2.draw(new RoundRectangle2D.Float(1.5f, 1.5f, w - 3f, h - 3.5f, ARC - 2, ARC - 2));
        }

        paintIconAndText(g2, b, w, h, enabled, primary, fg);
    }

    private static Color[] resolveToolbarColors(Tone tone, boolean enabled, boolean hover, boolean pressed, boolean dark) {
        if (!dark) {
            Color t = pressed ? new Color(224, 232, 244) : hover ? new Color(240, 245, 252) : new Color(255, 255, 255, 190);
            Color bot = pressed ? new Color(214, 224, 238) : hover ? new Color(228, 236, 248) : new Color(238, 242, 248, 210);
            return new Color[]{t, bot, Color.WHITE, new Color(180, 194, 212), GlassPalette.textFg()};
        }

        Color hiTop, hiBot, hiBorder, fg = Color.WHITE;
        switch (tone) {
            case RUBY:
                hiTop = new Color(168, 42, 58, 175);
                hiBot = new Color(110, 24, 36, 195);
                hiBorder = new Color(252, 165, 165, 130);
                break;
            case TEAL:
                hiTop = new Color(24, 132, 120, 175);
                hiBot = new Color(16, 88, 82, 195);
                hiBorder = new Color(94, 234, 212, 130);
                break;
            case SAPPHIRE:
                hiTop = new Color(46, 84, 138, 165);
                hiBot = new Color(28, 52, 92, 190);
                hiBorder = new Color(125, 178, 248, 115);
                break;
            case VIOLET:
                hiTop = new Color(86, 68, 142, 165);
                hiBot = new Color(54, 42, 96, 190);
                hiBorder = new Color(196, 168, 252, 115);
                break;
            case AMBER:
                hiTop = new Color(156, 102, 26, 175);
                hiBot = new Color(102, 64, 18, 195);
                hiBorder = new Color(252, 211, 77, 140);
                break;
            default:
                hiTop = new Color(58, 68, 86, 165);
                hiBot = new Color(36, 44, 58, 190);
                hiBorder = new Color(255, 255, 255, 52);
                fg = GlassPalette.textFg();
                break;
        }

        if (!enabled) {
            return new Color[]{
                    GlassPalette.blend(hiTop, GlassPalette.panelBg(), 0.72f),
                    GlassPalette.blend(hiBot, GlassPalette.panelBg(), 0.78f),
                    new Color(255, 255, 255, 16),
                    GlassPalette.blend(hiBorder, GlassPalette.panelBg(), 0.72f),
                    GlassPalette.mutedFg()
            };
        }
        if (pressed) {
            return new Color[]{
                    GlassPalette.blend(hiBot, Color.BLACK, 0.16f),
                    hiTop,
                    new Color(255, 255, 255, 24),
                    GlassPalette.blend(hiBorder, Color.WHITE, 0.25f),
                    fg
            };
        }
        if (hover) {
            return new Color[]{
                    GlassPalette.blend(hiTop, Color.WHITE, 0.18f),
                    GlassPalette.blend(hiBot, Color.WHITE, 0.10f),
                    new Color(255, 255, 255, 95),
                    GlassPalette.blend(hiBorder, Color.WHITE, 0.35f),
                    Color.WHITE
            };
        }
        return new Color[]{hiTop, hiBot, new Color(255, 255, 255, 48), hiBorder, fg};
    }

    private static Tone toolbarTone(AbstractButton b) {
        String cmd = b.getActionCommand();
        if (cmd != null) {
            if ("stop".equals(cmd) || "shutdown".equals(cmd)
                    || "remote_stop_all".equals(cmd) || "remote_shut_all".equals(cmd)) {
                return Tone.RUBY;
            }
            if ("start_no_timers".equals(cmd) || "remote_start_all".equals(cmd)) {
                return Tone.TEAL;
            }
            if ("close".equals(cmd) || "open".equals(cmd) || "save".equals(cmd)
                    || "save_as".equals(cmd) || "save_all_as".equals(cmd) || "template_menu".equals(cmd)) {
                return Tone.SAPPHIRE;
            }
            if ("search_tree".equals(cmd) || "search_reset".equals(cmd)
                    || "action.clear".equals(cmd) || "action.clear_all".equals(cmd)) {
                return Tone.VIOLET;
            }
            if ("logger_panel_enable_disable".equals(cmd)) {
                return Tone.AMBER;
            }
        }
        if (isToolbarBadge(b)) {
            String t = b.getText();
            return (t != null && !"0".equals(t.trim())) ? Tone.AMBER : Tone.SLATE;
        }
        return Tone.SLATE;
    }

    private void paintRunButton(Graphics2D g2, AbstractButton b, int w, int h,
            boolean enabled, boolean hover, boolean pressed) {
        Color top, bot, border, rim;
        if (!enabled) {
            top = new Color(34, 62, 48);
            bot = new Color(26, 48, 38);
            border = new Color(74, 222, 128, 60);
            rim = new Color(255, 255, 255, 18);
        } else if (pressed) {
            top = new Color(21, 128, 61);
            bot = new Color(22, 163, 74);
            border = new Color(134, 239, 172, 190);
            rim = new Color(255, 255, 255, 40);
        } else if (hover) {
            top = new Color(46, 212, 108);
            bot = new Color(22, 154, 70);
            border = new Color(167, 243, 208, 220);
            rim = new Color(255, 255, 255, 110);
        } else {
            top = GlassPalette.RUN_GREEN_TOP;
            bot = GlassPalette.RUN_GREEN_BOTTOM;
            border = GlassPalette.RUN_GREEN_RIM;
            rim = new Color(255, 255, 255, 85);
        }

        GlassPalette.paintGlassCapsule(g2, 0.5f, 1f, w - 1f, h - 2f, ARC + 2, top, bot, rim, border);

        Color fg = enabled ? Color.WHITE : new Color(180, 220, 195);
        Font base = b.getFont();
        Font bold = base != null ? base.deriveFont(Font.BOLD) : new Font("SansSerif", Font.BOLD, 12);
        g2.setFont(bold);
        FontMetrics fm = g2.getFontMetrics();
        int textW = fm.stringWidth("Run");
        int triW = 9;
        int gap = 6;
        int startX = (w - (triW + gap + textW)) / 2;
        int cy = h / 2;

        g2.setColor(fg);
        Polygon play = new Polygon(
                new int[]{startX, startX + triW, startX},
                new int[]{cy - 5, cy, cy + 5},
                3);
        g2.fillPolygon(play);
        g2.drawString("Run", startX + triW + gap, (h - fm.getHeight()) / 2 + fm.getAscent());
    }

    private static void paintIconAndText(Graphics2D g2, AbstractButton b, int w, int h,
            boolean enabled, boolean primary, Color fg) {
        String text = b.getText();
        Icon ic = enabled ? b.getIcon() : b.getDisabledIcon();
        if (ic == null && b.getIcon() != null) ic = b.getIcon();

        Font f = b.getFont();
        if (primary && f != null && !f.isBold()) f = f.deriveFont(Font.BOLD);
        g2.setFont(f);
        FontMetrics fm = g2.getFontMetrics();

        int textW = (text == null || text.isEmpty()) ? 0 : fm.stringWidth(text);
        int iconW = ic != null ? ic.getIconWidth() : 0;
        int gap = (ic != null && textW > 0) ? b.getIconTextGap() : 0;
        int startX = Math.max(4, (w - (iconW + gap + textW)) / 2);

        if (ic != null) {
            ic.paintIcon(b, g2, startX, (h - ic.getIconHeight()) / 2);
            startX += iconW + gap;
        }
        if (textW > 0) {
            g2.setColor(fg);
            g2.drawString(text, startX, (h - fm.getHeight()) / 2 + fm.getAscent());
        }
    }

    static boolean isRunButton(AbstractButton b) {
        return "start".equals(b.getActionCommand()) && b.getParent() instanceof JToolBar;
    }

    private static boolean isPrimaryButton(AbstractButton b) {
        if (Boolean.TRUE.equals(b.getClientProperty(KEY_PRIMARY))) return true;
        if ("default".equals(b.getClientProperty("JButton.buttonType"))) return true;
        return (b instanceof JButton) && ((JButton) b).isDefaultButton();
    }

    static boolean isToolbarBadge(AbstractButton b) {
        if (!(b.getParent() instanceof JToolBar) || b.getIcon() == null) return false;
        String t = b.getText();
        if (t == null) return false;
        String s = t.trim();
        return !s.isEmpty() && s.length() <= 6 && s.matches("\\d+");
    }

    static boolean isToolbarIcon(AbstractButton b) {
        if (isRunButton(b)) return false;
        String t = b.getText();
        boolean noText = (t == null || t.trim().isEmpty());
        if (noText && b.getIcon() != null) return true;
        return (b.getParent() instanceof JToolBar) && noText;
    }

    static boolean isInternalArrow(Component c) {
        if (c instanceof BasicArrowButton) return true;
        if (SwingUtilities.getAncestorOfClass(JOptionPane.class, c) != null) return true;
        Container p = c.getParent();
        return p instanceof JComboBox || p instanceof JScrollBar || p instanceof JSpinner;
    }
}
