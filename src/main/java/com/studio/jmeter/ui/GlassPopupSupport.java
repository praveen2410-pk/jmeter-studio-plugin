package com.studio.jmeter.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.geom.RoundRectangle2D;
import javax.swing.ButtonModel;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSeparator;
import javax.swing.border.AbstractBorder;
import javax.swing.border.Border;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.UIResource;
import javax.swing.plaf.basic.BasicCheckBoxMenuItemUI;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicMenuUI;
import javax.swing.plaf.basic.BasicRadioButtonMenuItemUI;

/**
 * Liquid Glass navigation styling for dropdown popups (File, Edit, Search, Run, Options, Tools, Studio, Help)
 * and menu bar / popup menu items:
 * - Replaces sharp square popup boxes with 14px rounded frosted glass borders and popup Window clipping.
 * - Replaces flat rectangular hover highlights with 10px rounded sapphire glass pills.
 * - Cleanly restores native Swing properties on uninstall / Look &amp; Feel switch.
 */
public final class GlassPopupSupport {
    private static final float POPUP_ARC = 14f;
    private static final float ITEM_ARC = 10f;
    private static final String SHAPED_LISTENER = "studio.popup.shapedListener";
    private static final String ORIG_OPAQUE = "studio.menu.origOpaque";

    private GlassPopupSupport() { }

    /** Applies Liquid Glass styling to a popup menu and its child items/separators. */
    public static void enhancePopupMenu(JPopupMenu pm) {
        if (pm == null) return;
        Color bg = GlassPalette.popupSurfaceBg();
        pm.setBackground(new ColorUIResource(bg));
        if (!(pm.getBorder() instanceof GlassPopupBorder)) {
            pm.setBorder(new GlassPopupBorder());
        }
        for (Component ch : pm.getComponents()) {
            if (ch instanceof JMenuItem) {
                installMenuUI((JMenuItem) ch);
            } else if (ch instanceof JSeparator) {
                JSeparator sep = (JSeparator) ch;
                sep.setForeground(new ColorUIResource(new Color(255, 255, 255, 32)));
                sep.setBackground(new ColorUIResource(bg));
            }
        }
    }

    /** Restores native Swing popup/separator/menu styling after switching Look &amp; Feel. */
    public static void uninstallPopupMenu(JPopupMenu pm) {
        if (pm == null) return;
        pm.setBackground(null);
        if (pm.getBorder() instanceof GlassPopupBorder) pm.setBorder(null);
        for (Component ch : pm.getComponents()) {
            if (ch instanceof JMenuItem) {
                uninstallMenuUI((JMenuItem) ch);
            } else if (ch instanceof JSeparator) {
                ch.setForeground(null);
                ch.setBackground(null);
                ((JSeparator) ch).updateUI();
            }
        }
        pm.updateUI();
    }

    /** Clips undecorated heavyweight popup Windows to smooth 14px rounded corners. */
    public static void shapePopupWindowIfApplicable(final Window w) {
        if (w == null || w instanceof Frame || w instanceof Dialog || !containsPopupMenu(w)) return;
        applyRoundShape(w);
        if (w.getToolkit() != null && w instanceof javax.swing.RootPaneContainer) {
            javax.swing.JRootPane rp = ((javax.swing.RootPaneContainer) w).getRootPane();
            if (rp != null && rp.getClientProperty(SHAPED_LISTENER) == null) {
                ComponentAdapter l = new ComponentAdapter() {
                    @Override public void componentResized(ComponentEvent e) { applyRoundShape(w); }
                    @Override public void componentShown(ComponentEvent e) { applyRoundShape(w); }
                };
                rp.putClientProperty(SHAPED_LISTENER, l);
                w.addComponentListener(l);
            }
        }
    }

    private static void applyRoundShape(Window w) {
        try {
            if (w.getWidth() > 0 && w.getHeight() > 0) {
                w.setShape(new RoundRectangle2D.Float(0f, 0f, w.getWidth(), w.getHeight(), POPUP_ARC, POPUP_ARC));
            }
        } catch (Throwable ignore) { }
    }

    static boolean containsPopupMenu(Component c) {
        if (c == null) return false;
        if (c instanceof JPopupMenu) return true;
        if (c instanceof Container) {
            for (Component ch : ((Container) c).getComponents()) {
                if (containsPopupMenu(ch)) return true;
            }
        }
        return false;
    }

    public static void installMenuUI(JMenuItem mi) {
        if (mi == null) return;
        if (mi instanceof JMenu) {
            if (!(mi.getUI() instanceof GlassMenuUI)) mi.setUI(new GlassMenuUI());
        } else if (mi instanceof JCheckBoxMenuItem) {
            if (!(mi.getUI() instanceof GlassCheckBoxMenuItemUI)) mi.setUI(new GlassCheckBoxMenuItemUI());
        } else if (mi instanceof JRadioButtonMenuItem) {
            if (!(mi.getUI() instanceof GlassRadioButtonMenuItemUI)) mi.setUI(new GlassRadioButtonMenuItemUI());
        } else {
            if (!(mi.getUI() instanceof GlassMenuItemUI)) mi.setUI(new GlassMenuItemUI());
        }
    }

    public static void uninstallMenuUI(JMenuItem mi) {
        if (mi != null && isGlassMenuUI(mi.getUI())) {
            mi.setForeground(null);
            mi.setBackground(null);
            mi.setBorderPainted(true);
            restoreMenuItem(mi);
            mi.updateUI();
        }
    }

    public static boolean isGlassMenuUI(Object ui) {
        return ui instanceof GlassMenuUI
                || ui instanceof GlassMenuItemUI
                || ui instanceof GlassCheckBoxMenuItemUI
                || ui instanceof GlassRadioButtonMenuItemUI;
    }

    private static void configureMenuItem(JMenuItem mi) {
        if (mi.getClientProperty(ORIG_OPAQUE) == null) {
            mi.putClientProperty(ORIG_OPAQUE, Boolean.valueOf(mi.isOpaque()));
        }
        boolean topMenuBar = mi.getParent() instanceof JMenuBar;
        mi.setOpaque(false);
        mi.setBorderPainted(false);
        mi.setRolloverEnabled(true);
        mi.setBorder(topMenuBar
                ? new BorderUIResource.EmptyBorderUIResource(4, 10, 4, 10)
                : new BorderUIResource.EmptyBorderUIResource(5, 10, 5, 10));
        mi.setForeground(new ColorUIResource(GlassPalette.textFg()));
    }

    private static void restoreMenuItem(JMenuItem mi) {
        Object orig = mi.getClientProperty(ORIG_OPAQUE);
        if (orig instanceof Boolean) {
            mi.setOpaque(((Boolean) orig).booleanValue());
            mi.putClientProperty(ORIG_OPAQUE, null);
        }
    }

    private static void paintPillHighlight(Graphics g, JMenuItem mi) {
        ButtonModel m = mi.getModel();
        boolean topBar = mi.getParent() instanceof JMenuBar;
        boolean active = mi.isEnabled() && (m.isArmed()
                || (mi instanceof JMenu && (m.isSelected() || (topBar && m.isRollover()))));
        if (!active) return;

        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = mi.getWidth();
            int h = mi.getHeight();
            float insetX = topBar ? 2f : 4f;
            float insetY = 1.5f;
            Color top = m.isSelected() || m.isArmed()
                    ? new Color(64, 112, 182, 210)
                    : new Color(255, 255, 255, 28);
            Color bot = m.isSelected() || m.isArmed()
                    ? new Color(42, 78, 138, 225)
                    : new Color(255, 255, 255, 16);
            Color rim = new Color(255, 255, 255, 58);
            Color border = m.isSelected() || m.isArmed()
                    ? new Color(147, 197, 253, 140)
                    : new Color(255, 255, 255, 48);
            GlassPalette.paintGlassCapsule(g2, insetX, insetY, w - insetX * 2f, h - insetY * 2f, ITEM_ARC,
                    top, bot, rim, border);
        } finally {
            g2.dispose();
        }
    }

    /** Frosted 14px rounded border for dropdown popup containers. */
    public static final class GlassPopupBorder extends AbstractBorder implements UIResource {
        @Override public Insets getBorderInsets(Component c) {
            return new Insets(6, 5, 6, 5);
        }

        @Override public Insets getBorderInsets(Component c, Insets insets) {
            insets.set(6, 5, 6, 5);
            return insets;
        }

        @Override public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                RoundRectangle2D.Float rr = new RoundRectangle2D.Float(
                        x + 0.5f, y + 0.5f, width - 1f, height - 1f, POPUP_ARC, POPUP_ARC);
                g2.setColor(GlassPalette.glassHighlightColor());
                g2.drawLine(x + 10, y + 1, Math.max(x + 10, x + width - 11), y + 1);
                g2.setColor(new Color(255, 255, 255, 46));
                g2.draw(rr);
            } finally {
                g2.dispose();
            }
        }
    }

    public static final class GlassMenuUI extends BasicMenuUI {
        public static ComponentUI createUI(JComponent c) { return new GlassMenuUI(); }

        @Override protected void installDefaults() {
            super.installDefaults();
            configureMenuItem(menuItem);
            selectionForeground = Color.WHITE;
            acceleratorForeground = GlassPalette.mutedFg();
            acceleratorSelectionForeground = new Color(214, 228, 252);
            disabledForeground = GlassPalette.mutedFg();
        }

        @Override public void uninstallUI(JComponent c) {
            if (menuItem != null) restoreMenuItem(menuItem);
            super.uninstallUI(c);
        }

        @Override protected void paintBackground(Graphics g, JMenuItem mi, Color bgColor) {
            paintPillHighlight(g, mi);
        }
    }

    public static final class GlassMenuItemUI extends BasicMenuItemUI {
        public static ComponentUI createUI(JComponent c) { return new GlassMenuItemUI(); }

        @Override protected void installDefaults() {
            super.installDefaults();
            configureMenuItem(menuItem);
            selectionForeground = Color.WHITE;
            acceleratorForeground = GlassPalette.mutedFg();
            acceleratorSelectionForeground = new Color(214, 228, 252);
            disabledForeground = GlassPalette.mutedFg();
        }

        @Override public void uninstallUI(JComponent c) {
            if (menuItem != null) restoreMenuItem(menuItem);
            super.uninstallUI(c);
        }

        @Override protected void paintBackground(Graphics g, JMenuItem mi, Color bgColor) {
            paintPillHighlight(g, mi);
        }
    }

    public static final class GlassCheckBoxMenuItemUI extends BasicCheckBoxMenuItemUI {
        public static ComponentUI createUI(JComponent c) { return new GlassCheckBoxMenuItemUI(); }

        @Override protected void installDefaults() {
            super.installDefaults();
            configureMenuItem(menuItem);
            selectionForeground = Color.WHITE;
            acceleratorForeground = GlassPalette.mutedFg();
            acceleratorSelectionForeground = new Color(214, 228, 252);
            disabledForeground = GlassPalette.mutedFg();
        }

        @Override public void uninstallUI(JComponent c) {
            if (menuItem != null) restoreMenuItem(menuItem);
            super.uninstallUI(c);
        }

        @Override protected void paintBackground(Graphics g, JMenuItem mi, Color bgColor) {
            paintPillHighlight(g, mi);
        }
    }

    public static final class GlassRadioButtonMenuItemUI extends BasicRadioButtonMenuItemUI {
        public static ComponentUI createUI(JComponent c) { return new GlassRadioButtonMenuItemUI(); }

        @Override protected void installDefaults() {
            super.installDefaults();
            configureMenuItem(menuItem);
            selectionForeground = Color.WHITE;
            acceleratorForeground = GlassPalette.mutedFg();
            acceleratorSelectionForeground = new Color(214, 228, 252);
            disabledForeground = GlassPalette.mutedFg();
        }

        @Override public void uninstallUI(JComponent c) {
            if (menuItem != null) restoreMenuItem(menuItem);
            super.uninstallUI(c);
        }

        @Override protected void paintBackground(Graphics g, JMenuItem mi, Color bgColor) {
            paintPillHighlight(g, mi);
        }
    }
}
