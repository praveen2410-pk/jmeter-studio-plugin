package com.studio.jmeter.align;

import com.studio.jmeter.pacing.DynamicPacingDialog;
import com.studio.jmeter.ui.Gui;
import com.studio.jmeter.ui.StudioUi;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextArea;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.threads.AbstractThreadGroup;

/**
 * Adds 1-click "Align Transaction Names" (on Thread Groups, below Validate) and
 * "Align Sampler Names" (on Transaction Controllers, below Remove) to JMeter's tree
 * right-click menu, with a compact Save / Undo confirmation popup.
 */
public final class TreeAlignContextMenu {
    private static final String INJECTED_KEY = "studio.align.injected";
    private static boolean installed;

    private TreeAlignContextMenu() { }

    public static synchronized void install() {
        if (installed || GuiPackage.getInstance() == null) return;
        installed = true;
        MenuSelectionManager.defaultManager().addChangeListener(new ChangeListener() {
            @Override public void stateChanged(ChangeEvent e) {
                try {
                    onMenuSelectionChanged();
                } catch (RuntimeException ignore) {
                    // Never interfere with JMeter's popup menu
                }
            }
        });
    }

    private static void onMenuSelectionChanged() {
        MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
        if (path == null || path.length == 0 || !(path[0] instanceof JPopupMenu)) return;

        JPopupMenu popup = (JPopupMenu) path[0];
        if (Boolean.TRUE.equals(popup.getClientProperty(INJECTED_KEY))) return;

        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getMainFrame() == null) return;
        JTree tree = gp.getMainFrame().getTree();
        if (tree == null || popup.getInvoker() != tree) return;

        final JMeterTreeNode node = gp.getCurrentNode();
        if (node == null || node.getTestElement() == null) return;

        TestElement el = node.getTestElement();
        if (el instanceof AbstractThreadGroup) {
            popup.putClientProperty(INJECTED_KEY, Boolean.TRUE);
            JMenuItem item = new JMenuItem("Align Transaction Names");
            item.setToolTipText("Align Transaction Controllers and Samplers inside this Thread Group");
            item.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    runThreadGroupAlign();
                }
            });
            insertAfterMenuText(popup, "Validate", item);

            JMenuItem pacingItem = new JMenuItem("Dynamic Pacing Setup");
            pacingItem.setToolTipText("Count timers, validate Thread Group response time, and configure Little's Law pacing");
            pacingItem.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    DynamicPacingDialog.openFor(node);
                }
            });
            insertAfterMenuText(popup, "Align Transaction Names", pacingItem);
            popup.pack();
        } else if (el instanceof TransactionController) {
            popup.putClientProperty(INJECTED_KEY, Boolean.TRUE);
            JMenuItem item = new JMenuItem("Align Sampler Names");
            item.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    runQuickAlign(NameAligner.Scope.SAMPLERS_IN_SELECTED_TX, "sampler(s)");
                }
            });
            insertAfterMenuText(popup, "Remove", item);
            popup.pack();
        }
    }

    private static void insertAfterMenuText(JPopupMenu popup, String anchorText, JMenuItem newItem) {
        int insertIndex = -1;
        Component[] comps = popup.getComponents();
        for (int i = 0; i < comps.length; i++) {
            if (comps[i] instanceof JMenuItem) {
                String text = ((JMenuItem) comps[i]).getText();
                if (text != null && text.trim().equalsIgnoreCase(anchorText)) {
                    insertIndex = i + 1;
                    break;
                }
            }
        }
        if (insertIndex >= 0 && insertIndex <= popup.getComponentCount()) {
            popup.insert(newItem, insertIndex);
        } else {
            popup.addSeparator();
            popup.add(newItem);
        }
    }

    private static void runThreadGroupAlign() {
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeNode selected = gp != null ? gp.getCurrentNode() : null;
        if (selected == null) return;
        String targetName = selected.getName();

        NameAligner.ThreadGroupPlan plan = NameAligner.planThreadGroup(selected);
        if (plan.totalEntries == 0) {
            Gui.info(Gui.frame(), "No transaction(s) or sampler(s) found under \"" + targetName + "\".");
            return;
        }

        int applied = NameAligner.apply(plan.allRows);
        if (applied == 0) {
            Gui.info(Gui.frame(), "All " + plan.totalEntries + " transaction(s) and sampler(s) under \"" + targetName + "\" are already aligned.");
            return;
        }

        int txApplied = countChanged(plan.transactionRows);
        int samplerApplied = countChanged(plan.samplerRows);
        String summaryNoun;
        if (txApplied > 0 && samplerApplied > 0) {
            summaryNoun = txApplied + " transaction(s) and " + samplerApplied + " sampler(s)";
        } else if (txApplied > 0) {
            summaryNoun = txApplied + " transaction(s)";
        } else {
            summaryNoun = samplerApplied + " sampler(s)";
        }
        showSaveOrUndoDialog(targetName, summaryNoun, plan.allRows, applied, plan.disabledEntries, true);
    }

    private static int countChanged(List<NameAligner.AlignRow> rows) {
        int c = 0;
        for (NameAligner.AlignRow r : rows) {
            if (r.apply && r.isChanged()) c++;
        }
        return c;
    }

    private static void runQuickAlign(NameAligner.Scope scope, String noun) {
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeNode selected = gp != null ? gp.getCurrentNode() : null;
        String targetName = selected != null ? selected.getName() : "Selection";

        List<NameAligner.NodeEntry> entries = NameAligner.collectEntries(scope);
        if (entries.isEmpty()) {
            Gui.info(Gui.frame(), "No " + noun + " found under \"" + targetName + "\".");
            return;
        }

        List<String> existingNames = new ArrayList<String>(entries.size());
        int disabledCount = 0;
        for (NameAligner.NodeEntry entry : entries) {
            existingNames.add(entry.originalName);
            if (!entry.enabled) disabledCount++;
        }

        AlignPattern pattern = AlignPattern.detectFrom(existingNames);
        List<NameAligner.AlignRow> rows = NameAligner.planRenames(entries, pattern);
        int applied = NameAligner.apply(rows);

        if (applied == 0) {
            Gui.info(Gui.frame(), "All " + entries.size() + " " + noun + " under \"" + targetName + "\" are already aligned.");
            return;
        }

        showSaveOrUndoDialog(targetName, applied + " " + noun, rows, applied, disabledCount, false);
    }

    private static void showSaveOrUndoDialog(String targetName, String summaryCountLabel,
                                             List<NameAligner.AlignRow> rows,
                                             int applied, int disabledCount, boolean showTypeTag) {
        final JDialog dlg = new JDialog(Gui.frame(), "Studio - Name Alignment", true);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setMinimumSize(new Dimension(460, 220));
        dlg.setSize(520, Math.min(400, 175 + applied * 20));
        dlg.setLocationRelativeTo(Gui.frame());

        JPanel root = new JPanel(new BorderLayout(0, StudioUi.GAP));
        root.setBorder(StudioUi.outerBorder());

        StringBuilder msg = new StringBuilder();
        msg.append("Aligned ").append(summaryCountLabel).append(" in \"").append(targetName).append('"');
        if (disabledCount > 0) {
            msg.append(" (").append(disabledCount).append(" disabled skipped)");
        }
        msg.append('.');

        JLabel header = new JLabel(msg.toString());
        header.setFont(header.getFont().deriveFont(Font.BOLD));
        root.add(header, BorderLayout.NORTH);

        StringBuilder details = new StringBuilder();
        for (NameAligner.AlignRow r : rows) {
            if (r.apply && r.isChanged()) {
                if (showTypeTag) {
                    details.append('[').append(r.typeLabel).append("] ");
                }
                details.append(r.originalName).append("  ->  ").append(r.newName).append('\n');
            }
        }
        JTextArea preview = new JTextArea(details.toString().trim());
        preview.setEditable(false);
        preview.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        preview.setCaretPosition(0);
        root.add(StudioUi.smoothScroll(preview), BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);

        JButton undoBtn = StudioUi.secondaryButton("Undo");
        undoBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                NameAligner.undoLast();
                dlg.dispose();
            }
        });

        JButton saveBtn = StudioUi.primaryButton("Save");
        saveBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                dlg.dispose();
            }
        });

        buttons.add(undoBtn);
        buttons.add(saveBtn);
        root.add(buttons, BorderLayout.SOUTH);

        dlg.setContentPane(root);
        dlg.getRootPane().setDefaultButton(saveBtn);
        dlg.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "save");
        dlg.getRootPane().getActionMap().put("save", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { dlg.dispose(); }
        });
        dlg.setVisible(true);
    }
}
