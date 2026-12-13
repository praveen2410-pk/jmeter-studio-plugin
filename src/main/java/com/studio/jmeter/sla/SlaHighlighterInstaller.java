package com.studio.jmeter.sla;

import com.studio.jmeter.ui.Gui;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ContainerEvent;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.gui.util.FilePanel;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.visualizers.StatVisualizer;
import org.apache.jmeter.visualizers.SummaryReport;

/**
 * Integrates SLA Highlighter into JMeter's Aggregate Report and Summary Report:
 * 1) Adds a "Set SLA..." button in FilePanel right after "Browse..." (before "Log/Display Only:").
 * 2) Adds "Set SLA Highlighter..." to the tree right-click menu on Aggregate/Summary Report nodes.
 */
public final class SlaHighlighterInstaller {
    private static final String BUTTON_INSTALLED_KEY = "studio.sla.btn.installed";
    private static final String POPUP_INSTALLED_KEY = "studio.sla.popup.installed";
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
    }

    private static void onMenuSelectionChanged() {
        MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
        if (path == null || path.length == 0 || !(path[0] instanceof JPopupMenu)) return;

        JPopupMenu popup = (JPopupMenu) path[0];
        if (Boolean.TRUE.equals(popup.getClientProperty(POPUP_INSTALLED_KEY))) return;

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

        popup.putClientProperty(POPUP_INSTALLED_KEY, Boolean.TRUE);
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
        popup.pack();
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
