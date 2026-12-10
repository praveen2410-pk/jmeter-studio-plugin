package com.studio.jmeter.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.tree.JMeterTreeNode;

/**
 * Compact NeoLoad-style Search / Replace floating dialog after creating a correlation extractor.
 * Initial mode: Replace Manually | Replace All | Cancel.
 * Manual mode: Replace | Skip | Replace All.
 */
final class CorrelationReplaceDialog extends JDialog {

    private final String findValue;
    private final String varRef;
    private final List<CorrelationSupport.Occurrence> occurrences;
    private final boolean[] replacedFlags;
    private final boolean[] skippedFlags;

    private final JLabel line1 = new JLabel();
    private final JLabel line2 = new JLabel();
    private final JLabel line3 = new JLabel();
    private final JPanel buttonBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, StudioUi.GAP, 2));
    private int currentIndex = 0;

    static void open(JMeterTreeNode target, String varName, String findValue) {
        if (GuiPackage.getInstance() == null) return;
        new CorrelationReplaceDialog(target, varName, findValue).setVisible(true);
    }

    private CorrelationReplaceDialog(JMeterTreeNode target, String varName, String findValue) {
        super(Gui.frame(), "Studio - Search / Replace", ModalityType.MODELESS);
        setAlwaysOnTop(true);
        this.findValue = findValue;
        this.varRef = "${" + varName + "}";
        Gui.refreshAfterModelQuiet();
        this.occurrences = CorrelationSupport.findOccurrencesInPlan(findValue);
        this.replacedFlags = new boolean[occurrences.size()];
        this.skippedFlags = new boolean[occurrences.size()];

        line1.setText("Extractor added under:  " + (target != null ? target.getName() : "(unknown)"));
        line2.setText("Variable created:  " + varRef + "   (copied to clipboard)");
        line3.setText("Search value:  " + shorten(findValue, 55) + "   (" + occurrences.size() + " occurrence(s) found)");

        JPanel info = new JPanel(new GridLayout(0, 1, 2, 3));
        info.add(line1);
        info.add(line2);
        info.add(line3);

        showInitialButtons();

        JPanel root = new JPanel(new BorderLayout(StudioUi.GAP, StudioUi.GAP));
        root.setBorder(StudioUi.outerBorder());
        root.add(info, BorderLayout.CENTER);
        root.add(buttonBar, BorderLayout.SOUTH);
        setContentPane(root);
        setResizable(false);
        pack();
        positionCompactly();
    }

    /** Places the small popup near the bottom-right of the JMeter window so it doesn't cover the editor. */
    private void positionCompactly() {
        Frame f = Gui.frame();
        if (f != null) {
            Rectangle b = f.getBounds();
            Dimension d = getSize();
            int x = b.x + Math.max(20, b.width - d.width - 36);
            int y = b.y + Math.max(40, b.height - d.height - 56);
            setLocation(x, y);
        } else {
            setLocationRelativeTo(null);
        }
    }

    private void showInitialButtons() {
        buttonBar.removeAll();
        JButton manual = StudioUi.secondaryButton("Replace Manually");
        JButton replaceAll = StudioUi.primaryButton("Replace All (" + occurrences.size() + ")");
        JButton cancel = StudioUi.secondaryButton("Cancel");

        manual.setEnabled(!occurrences.isEmpty());
        replaceAll.setEnabled(!occurrences.isEmpty());

        manual.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { enterManualMode(); }
        });
        replaceAll.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { doReplaceAll(); }
        });
        cancel.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { dispose(); }
        });

        buttonBar.add(manual);
        buttonBar.add(replaceAll);
        buttonBar.add(cancel);
        pack();
        positionCompactly();
    }

    private void enterManualMode() {
        if (occurrences.isEmpty()) {
            dispose();
            return;
        }
        currentIndex = 0;
        showManualButtons();
        focusCurrent();
    }

    private void showManualButtons() {
        buttonBar.removeAll();
        JButton replace = StudioUi.primaryButton("Replace");
        JButton skip = StudioUi.secondaryButton("Skip");
        JButton replaceAll = StudioUi.secondaryButton("Replace All");

        replace.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { stepManual(true); }
        });
        skip.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { stepManual(false); }
        });
        replaceAll.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { doReplaceAll(); }
        });

        buttonBar.add(replace);
        buttonBar.add(skip);
        buttonBar.add(replaceAll);
        pack();
        positionCompactly();
    }

    private void focusCurrent() {
        if (currentIndex < 0 || currentIndex >= occurrences.size()) return;
        CorrelationSupport.Occurrence occ = occurrences.get(currentIndex);
        line3.setText("Match " + (currentIndex + 1) + " of " + occurrences.size() + ":  "
                + occ.elementName + "  (" + occ.fieldName + ")");
        if (occ.node != null) {
            Gui.selectNow(occ.node);
            SwingUtilities.invokeLater(new Runnable() {
                @Override public void run() { highlightInActiveEditor(findValue); }
            });
        }
    }

    private void stepManual(boolean replace) {
        if (currentIndex < 0 || currentIndex >= occurrences.size()) return;
        CorrelationSupport.Occurrence occ = occurrences.get(currentIndex);
        if (replace) {
            if (CorrelationSupport.replaceOccurrence(occ, findValue, varRef)) {
                replacedFlags[currentIndex] = true;
                syncActiveGui(occ.node);
            }
        } else {
            skippedFlags[currentIndex] = true;
        }

        int nextPending = findNextPending(currentIndex + 1);
        if (nextPending >= 0) {
            currentIndex = nextPending;
            focusCurrent();
        } else {
            int replacedCount = 0;
            for (boolean b : replacedFlags) if (b) replacedCount++;
            Gui.info(this, "Done. Replaced " + replacedCount + " occurrence(s) with " + varRef + ".");
            dispose();
        }
    }

    private int findNextPending(int start) {
        for (int i = start; i < occurrences.size(); i++) {
            if (!replacedFlags[i] && !skippedFlags[i]) return i;
        }
        return -1;
    }

    private void doReplaceAll() {
        int count = 0;
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeNode curNode = gp != null ? gp.getCurrentNode() : null;
        boolean curAffected = false;
        for (int i = 0; i < occurrences.size(); i++) {
            if (replacedFlags[i] || skippedFlags[i]) continue;
            CorrelationSupport.Occurrence occ = occurrences.get(i);
            if (CorrelationSupport.replaceOccurrence(occ, findValue, varRef)) {
                replacedFlags[i] = true;
                count++;
                if (occ.node == curNode) curAffected = true;
            }
        }
        if (curAffected) syncActiveGui(curNode);
        else Gui.refreshAfterModel();
        Gui.info(this, "Replaced " + count + " field(s) with " + varRef + ".");
        dispose();
    }

    private void syncActiveGui(JMeterTreeNode modifiedNode) {
        Gui.refreshAfterModel();
        GuiPackage gp = GuiPackage.getInstance();
        if (gp != null && gp.getCurrentNode() == modifiedNode && modifiedNode != null && modifiedNode.getTestElement() != null) {
            JMeterGUIComponent gui = gp.getGui(modifiedNode.getTestElement());
            if (gui instanceof Container) {
                replaceInVisibleEditors((Container) gui, findValue, varRef);
            }
        }
    }

    private static void replaceInVisibleEditors(Container c, String find, String repl) {
        for (Component ch : c.getComponents()) {
            if (ch instanceof JTextComponent) {
                JTextComponent tc = (JTextComponent) ch;
                if (tc.isEditable()) {
                    String txt = tc.getText();
                    if (txt != null && txt.contains(find)) {
                        tc.setText(txt.replace(find, repl));
                    }
                }
            }
            if (ch instanceof Container) replaceInVisibleEditors((Container) ch, find, repl);
        }
    }

    private static void highlightInActiveEditor(String needle) {
        if (needle == null || needle.isEmpty()) return;
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null) return;
        JMeterTreeNode cur = gp.getCurrentNode();
        if (cur == null || cur.getTestElement() == null) return;
        JMeterGUIComponent gui = gp.getGui(cur.getTestElement());
        if (gui instanceof Container) {
            highlightInContainer((Container) gui, needle);
        }
    }

    private static boolean highlightInContainer(Container c, String needle) {
        for (Component ch : c.getComponents()) {
            if (ch instanceof JTextComponent) {
                JTextComponent tc = (JTextComponent) ch;
                String txt = tc.getText();
                if (txt != null) {
                    int idx = txt.indexOf(needle);
                    if (idx >= 0) {
                        tc.setCaretPosition(idx);
                        tc.select(idx, idx + needle.length());
                        tc.getCaret().setSelectionVisible(true);
                        return true;
                    }
                }
            }
            if (ch instanceof Container && highlightInContainer((Container) ch, needle)) return true;
        }
        return false;
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        String flat = s.replace('\n', ' ').replace('\r', ' ');
        return flat.length() > max ? flat.substring(0, max - 3) + "..." : flat;
    }
}
