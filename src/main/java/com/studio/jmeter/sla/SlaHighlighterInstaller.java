package com.studio.jmeter.sla;

import com.studio.jmeter.ui.Gui;
import com.studio.jmeter.ui.Toast;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ContainerEvent;
import java.lang.reflect.Field;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.MainFrame;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.gui.util.FilePanel;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.visualizers.StatVisualizer;
import org.apache.jmeter.visualizers.SummaryReport;

/**
 * Integrates SLA Highlighter into JMeter's Aggregate Report and Summary Report:
 * 1) Adds a "Set SLA..." button in FilePanel right after "Browse..." (before "Log/Display Only:").
 * 2) Adds "Set SLA Highlighter..." to the tree right-click menu on Aggregate/Summary Report nodes.
 */
public final class SlaHighlighterInstaller {
    private static final String BUTTON_INSTALLED_KEY = "studio.sla.btn.installed";
    private static final String TABLE_POPUP_KEY = "studio.sla.table.popup.installed";
    private static boolean installed;

    private SlaHighlighterInstaller() { }

    public static synchronized void install() {
        if (installed || GuiPackage.getInstance() == null) return;
        installed = true;

        // Hook newly shown StatVisualizer / SummaryReport panels
        Toolkit.getDefaultToolkit().addAWTEventListener(new AWTEventListener() {
            @Override public void eventDispatched(AWTEvent event) {
                try {
                    if (event instanceof ContainerEvent && event.getID() == ContainerEvent.COMPONENT_ADDED) {
                        Component child = ((ContainerEvent) event).getChild();
                        if (child instanceof StatVisualizer || child instanceof SummaryReport) {
                            final Component vis = child;
                            SwingUtilities.invokeLater(new Runnable() {
                                @Override public void run() { enhanceVisualizer(vis); }
                            });
                        } else if (child instanceof Container) {
                            scanForVisualizers((Container) child);
                        }
                    }
                } catch (RuntimeException ignore) { }
            }
        }, AWTEvent.CONTAINER_EVENT_MASK);

        // Hook right-click popup on Aggregate Report / Summary Report in the JMeter tree
        MenuSelectionManager.defaultManager().addChangeListener(new ChangeListener() {
            @Override public void stateChanged(ChangeEvent e) {
                try {
                    onMenuSelectionChanged();
                } catch (RuntimeException ignore) { }
            }
        });
    }

    private static void scanForVisualizers(Container root) {
        for (Component c : root.getComponents()) {
            if (c instanceof StatVisualizer || c instanceof SummaryReport) {
                final Component vis = c;
                SwingUtilities.invokeLater(new Runnable() {
                    @Override public void run() { enhanceVisualizer(vis); }
                });
            } else if (c instanceof Container) {
                scanForVisualizers((Container) c);
            }
        }
    }

    private static void enhanceVisualizer(final Component visualizer) {
        if (!(visualizer instanceof Container)) return;
        Container root = (Container) visualizer;
        FilePanel filePanel = findFirst(root, FilePanel.class);
        final JTable table = findFirst(root, JTable.class);
        if (filePanel == null || Boolean.TRUE.equals(filePanel.getClientProperty(BUTTON_INSTALLED_KEY))) {
            return;
        }
        filePanel.putClientProperty(BUTTON_INSTALLED_KEY, Boolean.TRUE);

        // Slightly compact the Filename field so "Set SLA..." fits cleanly before "Log/Display Only:"
        JTextField filenameField = findFirst(filePanel, JTextField.class);
        if (filenameField != null) {
            if (filenameField.getColumns() > 14 || filenameField.getColumns() == 0) {
                filenameField.setColumns(14);
            }
            Dimension pref = filenameField.getPreferredSize();
            if (pref != null && pref.width > 180) {
                filenameField.setPreferredSize(new Dimension(180, pref.height));
            }
        }

        JButton setSlaBtn = new JButton("Set SLA");
        setSlaBtn.setToolTipText("Configure SLA highlight thresholds for Average, Max, and Error %");
        setSlaBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                JTable t = table != null ? table : findFirst((Container) visualizer, JTable.class);
                GuiPackage gp = GuiPackage.getInstance();
                String name = (gp != null && gp.getCurrentNode() != null) ? gp.getCurrentNode().getName() : null;
                SlaHighlighterDialog.open(t, name);
            }
        });

        // Insert right after Browse button inside FilePanel (which precedes "Log/Display Only:")
        int browseIdx = -1;
        Component[] comps = filePanel.getComponents();
        for (int i = 0; i < comps.length; i++) {
            if (comps[i] instanceof JButton) {
                browseIdx = i;
                break;
            }
        }
        if (browseIdx >= 0 && browseIdx + 1 <= filePanel.getComponentCount()) {
            filePanel.add(setSlaBtn, browseIdx + 1);
        } else {
            filePanel.add(setSlaBtn);
        }
        filePanel.revalidate();
        filePanel.repaint();

        if (table != null && !Boolean.TRUE.equals(table.getClientProperty(TABLE_POPUP_KEY))) {
            table.putClientProperty(TABLE_POPUP_KEY, Boolean.TRUE);
            JPopupMenu tp = table.getComponentPopupMenu();
            if (tp == null) {
                tp = new JPopupMenu();
                table.setComponentPopupMenu(tp);
            } else {
                tp.addSeparator();
            }
            JMenuItem copyTableItem = new JMenuItem("Copy Content");
            copyTableItem.setToolTipText("Copy table with headers, Label column, and SLA colors for Email / Excel / Docs");
            copyTableItem.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    copyTableContent(table, table, null);
                }
            });
            final JMenuItem editTableItem = new JMenuItem("Edit & Copy Content...");
            editTableItem.setToolTipText("Edit values, choose columns, and copy formatted table (available when test is not running)");
            editTableItem.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    GuiPackage gp = GuiPackage.getInstance();
                    String name = (gp != null && gp.getCurrentNode() != null) ? gp.getCurrentNode().getName() : null;
                    EditTableContentDialog.open(table, name, table);
                }
            });
            tp.add(copyTableItem);
            tp.add(editTableItem);
            tp.addPopupMenuListener(new PopupMenuListener() {
                @Override public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                    editTableItem.setVisible(!isTestRunning() && table.getRowCount() > 0);
                }
                @Override public void popupMenuWillBecomeInvisible(PopupMenuEvent e) { }
                @Override public void popupMenuCanceled(PopupMenuEvent e) { }
            });
        }
    }

    static boolean isTestRunning() {
        try {
            if (JMeterContextService.getNumberOfThreads() > 0) return true;
        } catch (Throwable ignore) { }
        try {
            GuiPackage gp = GuiPackage.getInstance();
            MainFrame mf = gp != null ? gp.getMainFrame() : null;
            if (mf != null) {
                Field fTimer = MainFrame.class.getDeclaredField("computeTestDurationTimer");
                fTimer.setAccessible(true);
                Object timer = fTimer.get(mf);
                if (timer instanceof Timer && ((Timer) timer).isRunning()) return true;

                Field fHosts = MainFrame.class.getDeclaredField("hosts");
                fHosts.setAccessible(true);
                Object hosts = fHosts.get(mf);
                if (hosts instanceof Set && !((Set<?>) hosts).isEmpty()) return true;
            }
        } catch (Throwable ignore) { }
        return false;
    }

    private static void copyTableContent(JTable table, Component toastAnchor, String listenerName) {
        if (table == null || table.getRowCount() == 0) {
            String label = listenerName != null ? "'" + listenerName + "'" : "this listener";
            Gui.info(Gui.frame(), "No rows in " + label + " to copy.");
            return;
        }
        int rows = ListenerTableCopier.copyToClipboard(table);
        if (toastAnchor != null && toastAnchor.isShowing()) {
            Toast.show(toastAnchor, "Copied " + rows + " row(s) with table format to clipboard");
        } else {
            Gui.info(Gui.frame(), "Copied " + rows + " row(s) (formatted table + SLA colors) to clipboard.");
        }
    }

    private static void onMenuSelectionChanged() {
        MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
        if (path == null || path.length == 0 || !(path[0] instanceof JPopupMenu)) return;

        JPopupMenu popup = (JPopupMenu) path[0];

        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getMainFrame() == null) return;
        JTree tree = gp.getMainFrame().getTree();
        if (tree == null || popup.getInvoker() != tree) return;

        final JMeterTreeNode node = gp.getCurrentNode();
        if (node == null || node.getTestElement() == null) return;

        final TestElement el = node.getTestElement();
        String guiClass = el.getPropertyAsString(TestElement.GUI_CLASS);
        boolean isSupportedListener = StatVisualizer.class.getName().equals(guiClass)
                || SummaryReport.class.getName().equals(guiClass);
        if (!isSupportedListener) return;

        if (!hasMenuItem(popup, "Copy Content")) {
            JMenuItem copyContentItem = new JMenuItem("Copy Content");
            copyContentItem.setToolTipText("Copy table with headers, Label column, and SLA colors for Email / Excel / Docs");
            copyContentItem.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    GuiPackage g = GuiPackage.getInstance();
                    if (g == null) return;
                    JMeterGUIComponent gui = g.getGui(el);
                    if (gui instanceof Container) {
                        enhanceVisualizer((Component) gui);
                        JTable table = findFirst((Container) gui, JTable.class);
                        Component anchor = (gui instanceof Component && ((Component) gui).isShowing())
                                ? (Component) gui : g.getMainFrame();
                        copyTableContent(table, anchor, node.getName());
                    } else {
                        Gui.info(Gui.frame(), "Select the Aggregate Report or Summary Report first.");
                    }
                }
            });
            int copyIdx = findMenuItemIndex(popup, "Copy", "copy");
            if (copyIdx >= 0) {
                popup.insert(copyContentItem, copyIdx + 1);
            } else {
                popup.add(copyContentItem);
            }
        }

        // Only show "Edit & Copy Content..." when JMeter is NOT running and the listener has rows (post-test or JTL loaded)
        JMeterGUIComponent listenerGui = gp.getGui(el);
        JTable listenerTable = (listenerGui instanceof Container) ? findFirst((Container) listenerGui, JTable.class) : null;
        boolean canEditCopy = !isTestRunning() && listenerTable != null && listenerTable.getRowCount() > 0;
        JMenuItem existingEditItem = findMenuItem(popup, "Edit & Copy Content...");
        if (canEditCopy) {
            if (existingEditItem == null) {
                JMenuItem editCopyItem = new JMenuItem("Edit & Copy Content...");
                editCopyItem.setToolTipText("Edit values, choose columns, and copy formatted table (available when test is not running)");
                editCopyItem.addActionListener(new ActionListener() {
                    @Override public void actionPerformed(ActionEvent e) {
                        GuiPackage g = GuiPackage.getInstance();
                        if (g == null) return;
                        JMeterGUIComponent gui = g.getGui(el);
                        if (gui instanceof Container) {
                            enhanceVisualizer((Component) gui);
                            JTable table = findFirst((Container) gui, JTable.class);
                            Component anchor = (gui instanceof Component && ((Component) gui).isShowing())
                                    ? (Component) gui : g.getMainFrame();
                            EditTableContentDialog.open(table, node.getName(), anchor);
                        }
                    }
                });
                int copyContentIdx = findMenuItemIndex(popup, "Copy Content", "Copy Content");
                if (copyContentIdx >= 0) {
                    popup.insert(editCopyItem, copyContentIdx + 1);
                } else {
                    popup.add(editCopyItem);
                }
            } else {
                existingEditItem.setVisible(true);
            }
        } else if (existingEditItem != null) {
            existingEditItem.setVisible(false);
        }

        if (!hasMenuItem(popup, "Set SLA Highlighter")) {
            JMenuItem item = new JMenuItem("Set SLA Highlighter");
            item.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    GuiPackage g = GuiPackage.getInstance();
                    if (g == null) return;
                    JMeterGUIComponent gui = g.getGui(el);
                    if (gui instanceof Container) {
                        enhanceVisualizer((Component) gui);
                        JTable table = findFirst((Container) gui, JTable.class);
                        SlaHighlighterDialog.open(table, node.getName());
                    } else {
                        Gui.info(Gui.frame(), "Select the Aggregate Report or Summary Report first.");
                    }
                }
            });
            popup.addSeparator();
            popup.add(item);
        }
        popup.pack();
    }

    private static boolean hasMenuItem(JPopupMenu popup, String text) {
        return findMenuItem(popup, text) != null;
    }

    private static JMenuItem findMenuItem(JPopupMenu popup, String text) {
        for (Component c : popup.getComponents()) {
            if (c instanceof JMenuItem && text.equalsIgnoreCase(((JMenuItem) c).getText())) return (JMenuItem) c;
        }
        return null;
    }

    private static int findMenuItemIndex(JPopupMenu popup, String text, String actionCmd) {
        Component[] comps = popup.getComponents();
        for (int i = 0; i < comps.length; i++) {
            if (comps[i] instanceof JMenuItem) {
                JMenuItem mi = (JMenuItem) comps[i];
                String t = mi.getText() == null ? "" : mi.getText().trim();
                String cmd = mi.getActionCommand() == null ? "" : mi.getActionCommand().trim();
                if (t.equalsIgnoreCase(text) || cmd.equalsIgnoreCase(actionCmd)) return i;
            }
        }
        return -1;
    }

    private static <T extends Component> T findFirst(Container root, Class<T> type) {
        if (root == null) return null;
        for (Component c : root.getComponents()) {
            if (type.isInstance(c)) return type.cast(c);
            if (c instanceof Container) {
                T found = findFirst((Container) c, type);
                if (found != null) return found;
            }
        }
        return null;
    }
}
