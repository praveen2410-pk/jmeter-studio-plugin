package com.studio.jmeter.git;

import com.studio.jmeter.ui.Gui;
import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.save.SaveService;
import org.apache.jorphan.collections.HashTree;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Adds native-themed Undo and Redo JMX buttons onto JMeter's top toolbar
 * (right next to the + / - Expand & Collapse buttons), supporting up to 5
 * saved-state undo/redo steps and matching both native and Dark Liquid Glass themes.
 */
public final class ToolbarUndoRedoInstaller {
    private static final Logger log = LoggerFactory.getLogger(ToolbarUndoRedoInstaller.class);
    private static final JmxUndoRedoStore STORE = new JmxUndoRedoStore(JmxUndoRedoStore.MAX_STEPS);

    private static volatile boolean installed;
    private static JButton undoBtn;
    private static JButton redoBtn;

    private ToolbarUndoRedoInstaller() { }

    public static JmxUndoRedoStore store() {
        return STORE;
    }

    public static void install() {
        if (installed) return;
        installed = true;
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() {
                attachToToolbar();
                File active = activeJmxFile();
                if (active != null) STORE.recordBaselineIfNeeded(active);
                refreshButtons();
            }
        });
    }

    public static void onPlanOpened(File jmxFile) {
        if (jmxFile != null) STORE.recordBaselineIfNeeded(jmxFile);
        refreshButtons();
    }

    public static void onPlanSaved(File jmxFile) {
        if (jmxFile != null) STORE.onSaved(jmxFile);
        refreshButtons();
    }

    public static void refreshButtons() {
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() {
                if (undoBtn == null || redoBtn == null) return;
                File jmx = activeJmxFile();
                int u = STORE.undoCount(jmx);
                int r = STORE.redoCount(jmx);
                undoBtn.setEnabled(u > 0);
                redoBtn.setEnabled(r > 0);
                undoBtn.setToolTipText(u > 0
                        ? "Undo saved JMX (" + u + "/" + JmxUndoRedoStore.MAX_STEPS + ")"
                        : "Undo saved JMX (empty)");
                redoBtn.setToolTipText(r > 0
                        ? "Redo saved JMX (" + r + "/" + JmxUndoRedoStore.MAX_STEPS + ")"
                        : "Redo saved JMX (empty)");
            }
        });
    }

    private static void attachToToolbar() {
        if (Gui.frame() == null) return;
        JToolBar toolbar = findToolBar(Gui.frame());
        if (toolbar == null) return;

        int insertIdx = findInsertIndexAfterCollapse(toolbar);
        JButton template = findTemplateButton(toolbar);

        undoBtn = createToolbarButton(new ArrowIcon(true), template, "Undo saved JMX");
        redoBtn = createToolbarButton(new ArrowIcon(false), template, "Redo saved JMX");

        undoBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { performUndoRedo(true); }
        });
        redoBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { performUndoRedo(false); }
        });

        if (insertIdx >= 0 && insertIdx <= toolbar.getComponentCount()) {
            toolbar.add(undoBtn, insertIdx);
            toolbar.add(redoBtn, insertIdx + 1);
        } else {
            toolbar.add(undoBtn);
            toolbar.add(redoBtn);
        }
        toolbar.revalidate();
        toolbar.repaint();
    }

    private static JButton createToolbarButton(Icon icon, JButton template, String tooltip) {
        JButton b = new JButton(icon);
        b.setToolTipText(tooltip);
        b.setFocusable(false);
        if (template != null) {
            b.setPreferredSize(template.getPreferredSize());
            b.setMinimumSize(template.getMinimumSize());
            b.setMaximumSize(template.getMaximumSize());
            b.setMargin(template.getMargin());
            b.setBorderPainted(template.isBorderPainted());
            b.setContentAreaFilled(template.isContentAreaFilled());
            b.setOpaque(template.isOpaque());
        }
        return b;
    }

    private static void performUndoRedo(boolean isUndo) {
        File jmx = activeJmxFile();
        if (jmx == null) return;
        try {
            boolean ok = isUndo ? STORE.undo(jmx) : STORE.redo(jmx);
            if (!ok) {
                refreshButtons();
                return;
            }
            reloadTreeFromFile(jmx);
            refreshButtons();
        } catch (Exception ex) {
            log.warn("JMX {} failed: {}", isUndo ? "undo" : "redo", ex.getMessage());
            Gui.error(Gui.frame(), "Could not " + (isUndo ? "undo" : "redo") + " JMX: " + ex.getMessage());
        }
    }

    private static void reloadTreeFromFile(File jmx) throws Exception {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null) return;
        HashTree tree = SaveService.loadTree(jmx);
        gp.clearTestPlan();
        gp.addSubTree(tree);
        gp.setTestPlanFile(jmx.getAbsolutePath());
        gp.setDirty(false);
        if (gp.getMainFrame() != null) {
            try { gp.getMainFrame().getTree().setSelectionRow(0); } catch (Exception ignore) { }
            gp.getMainFrame().repaint();
        }
    }

    private static File activeJmxFile() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTestPlanFile() == null) return null;
        return new File(gp.getTestPlanFile());
    }

    private static JToolBar findToolBar(Container root) {
        for (Component c : root.getComponents()) {
            if (c instanceof JToolBar) return (JToolBar) c;
            if (c instanceof Container) {
                JToolBar found = findToolBar((Container) c);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JButton findTemplateButton(JToolBar toolbar) {
        for (Component c : toolbar.getComponents()) {
            if (c instanceof JButton) return (JButton) c;
        }
        return null;
    }

    private static int findInsertIndexAfterCollapse(JToolBar toolbar) {
        for (int i = 0; i < toolbar.getComponentCount(); i++) {
            Component c = toolbar.getComponent(i);
            if (c instanceof JButton) {
                String cmd = ((JButton) c).getActionCommand();
                String tip = ((JButton) c).getToolTipText();
                if ("collapse all".equalsIgnoreCase(cmd)
                        || (tip != null && tip.toLowerCase().contains("collapse"))) {
                    return i + 1;
                }
            }
        }
        return toolbar.getComponentCount();
    }

    /** Crisp vector curved arrow icon styled to match JMeter's native + / - blue toolbar icons. */
    private static final class ArrowIcon implements Icon {
        private static final java.awt.Color BLUE_FILL = new java.awt.Color(78, 121, 184);
        private static final java.awt.Color BLUE_OUTLINE = new java.awt.Color(46, 82, 136);
        private static final java.awt.Color DISABLED_COLOR = new java.awt.Color(156, 163, 175);
        private final boolean undo;

        ArrowIcon(boolean undo) {
            this.undo = undo;
        }

        @Override public int getIconWidth() { return 18; }
        @Override public int getIconHeight() { return 18; }

        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                boolean enabled = c.isEnabled();
                g2.setColor(enabled ? BLUE_OUTLINE : DISABLED_COLOR);
                g2.setStroke(new BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                paintArrow(g2, x, y);

                g2.setColor(enabled ? BLUE_FILL : new java.awt.Color(203, 213, 225));
                g2.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                paintArrow(g2, x, y);
            } finally {
                g2.dispose();
            }
        }

        private void paintArrow(Graphics2D g2, int x, int y) {
            if (undo) {
                g2.drawArc(x + 4, y + 5, 10, 9, 10, 170);
                g2.drawLine(x + 4, y + 9, x + 2, y + 5);
                g2.drawLine(x + 4, y + 9, x + 8, y + 8);
            } else {
                g2.drawArc(x + 4, y + 5, 10, 9, 0, 170);
                g2.drawLine(x + 14, y + 9, x + 16, y + 5);
                g2.drawLine(x + 14, y + 9, x + 10, y + 8);
            }
        }
    }
}
