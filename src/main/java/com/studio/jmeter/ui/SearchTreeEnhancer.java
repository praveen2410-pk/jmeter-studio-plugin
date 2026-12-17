package com.studio.jmeter.ui;

import com.studio.jmeter.vars.PropertyWalker;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowEvent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.tree.TreePath;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.SearchTreeDialog;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jorphan.gui.JFactory;

/**
 * Enhances JMeter's built-in Ctrl+F Search &amp; Replace dialog ({@link SearchTreeDialog})
 * with optional "Search Sampler Names" and "Search Transaction Names" checkboxes
 * (unchecked by default) in a row below Replace.
 */
public final class SearchTreeEnhancer implements AWTEventListener {
    private static final String ENHANCED_KEY = "studio.search.enhanced";
    private static boolean installed;

    private SearchTreeEnhancer() { }

    public static synchronized void install() {
        if (installed || GuiPackage.getInstance() == null) return;
        installed = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(
                new SearchTreeEnhancer(), AWTEvent.WINDOW_EVENT_MASK);
    }

    @Override public void eventDispatched(AWTEvent event) {
        try {
            if (event instanceof WindowEvent && event.getID() == WindowEvent.WINDOW_OPENED) {
                Object src = event.getSource();
                if (src instanceof SearchTreeDialog) {
                    enhance((SearchTreeDialog) src);
                }
            }
        } catch (RuntimeException ignore) {
            // Never break JMeter's Search dialog
        }
    }

    /** Pure helper: builds a regex Pattern from search query, case-sensitivity, and regex mode. */
    public static Pattern compileQuery(String query, boolean matchCase, boolean isRegex) throws PatternSyntaxException {
        int flags = matchCase ? 0 : Pattern.CASE_INSENSITIVE;
        if (!isRegex) flags |= Pattern.LITERAL;
        return Pattern.compile(query, flags);
    }

    /** Pure helper: replaces all matches in {@code input} using {@code pattern} and {@code replacement}. */
    public static String replaceMatches(String input, Pattern pattern, String replacement, boolean isRegex) {
        if (input == null || pattern == null) return input;
        String rep = replacement == null ? "" : replacement;
        Matcher m = pattern.matcher(input);
        return isRegex ? m.replaceAll(rep) : m.replaceAll(Matcher.quoteReplacement(rep));
    }

    private static void enhance(final SearchTreeDialog dlg) {
        if (Boolean.TRUE.equals(dlg.getRootPane().getClientProperty(ENHANCED_KEY))) return;
        dlg.getRootPane().putClientProperty(ENHANCED_KEY, Boolean.TRUE);

        final JTextField searchTF = field(dlg, "searchTF", JTextField.class);
        final JTextField replaceTF = field(dlg, "replaceTF", JTextField.class);
        final JCheckBox isRegexpCB = field(dlg, "isRegexpCB", JCheckBox.class);
        final JCheckBox isCaseSensitiveCB = field(dlg, "isCaseSensitiveCB", JCheckBox.class);
        final JLabel statusLabel = field(dlg, "statusLabel", JLabel.class);

        final JButton searchButton = field(dlg, "searchButton", JButton.class);
        final JButton nextButton = field(dlg, "nextButton", JButton.class);
        final JButton previousButton = field(dlg, "previousButton", JButton.class);
        final JButton searchAndExpandButton = field(dlg, "searchAndExpandButton", JButton.class);
        final JButton replaceButton = field(dlg, "replaceButton", JButton.class);
        final JButton replaceAllButton = field(dlg, "replaceAllButton", JButton.class);
        final JButton replaceAndFindButton = field(dlg, "replaceAndFindButton", JButton.class);
        final JButton resetSearchButton = field(dlg, "resetSearchButton", JButton.class);

        if (searchTF == null || replaceTF == null || isCaseSensitiveCB == null) return;

        final JCheckBox samplerNamesCB = JFactory.small(new JCheckBox("Samplers", false));
        final JCheckBox transactionNamesCB = JFactory.small(new JCheckBox("Transactions", false));
        samplerNamesCB.setToolTipText("Search and replace in Sampler names");
        transactionNamesCB.setToolTipText("Search and replace in Transaction Controller names");
        samplerNamesCB.setOpaque(false);
        transactionNamesCB.setOpaque(false);

        Dimension originalSize = dlg.getSize();
        injectCheckboxesRow(isCaseSensitiveCB, samplerNamesCB, transactionNamesCB);
        dlg.pack();
        Dimension packed = dlg.getSize();
        dlg.setSize(Math.max(originalSize.width, packed.width), packed.height);

        final NameSearchController controller = new NameSearchController(
                searchTF, replaceTF, isRegexpCB, isCaseSensitiveCB, statusLabel,
                samplerNamesCB, transactionNamesCB);

        wrapButton(searchButton, samplerNamesCB, transactionNamesCB, new Runnable() {
            @Override public void run() { controller.search(false); }
        });
        wrapButton(searchAndExpandButton, samplerNamesCB, transactionNamesCB, new Runnable() {
            @Override public void run() { controller.search(true); }
        });
        wrapButton(nextButton, samplerNamesCB, transactionNamesCB, new Runnable() {
            @Override public void run() { controller.navigate(1); }
        });
        wrapButton(previousButton, samplerNamesCB, transactionNamesCB, new Runnable() {
            @Override public void run() { controller.navigate(-1); }
        });
        wrapButton(replaceButton, samplerNamesCB, transactionNamesCB, new Runnable() {
            @Override public void run() { controller.replaceCurrent(); }
        });
        wrapButton(replaceAndFindButton, samplerNamesCB, transactionNamesCB, new Runnable() {
            @Override public void run() {
                controller.replaceCurrent();
                controller.navigate(1);
            }
        });
        wrapButton(replaceAllButton, samplerNamesCB, transactionNamesCB, new Runnable() {
            @Override public void run() { controller.replaceAll(); }
        });
        wrapButton(resetSearchButton, samplerNamesCB, transactionNamesCB, new Runnable() {
            @Override public void run() { controller.reset(); }
        });

        wrapTextField(searchTF, samplerNamesCB, transactionNamesCB, new Runnable() {
            @Override public void run() { controller.search(false); }
        });
    }

    private static void injectCheckboxesRow(JCheckBox anchorCB, JCheckBox samplerCB, JCheckBox txCB) {
        Container cbParent = anchorCB.getParent();
        if (cbParent == null) return;
        Container grandParent = cbParent.getParent();

        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        row.setBorder(BorderFactory.createTitledBorder("Search In"));
        row.setOpaque(false);
        row.add(samplerCB);
        row.add(txCB);

        if (grandParent != null) {
            int idx = -1;
            Component[] comps = grandParent.getComponents();
            for (int i = 0; i < comps.length; i++) {
                if (comps[i] == cbParent) { idx = i; break; }
            }
            String layoutName = grandParent.getLayout() != null
                    ? grandParent.getLayout().getClass().getName()
                    : "";
            if (layoutName.contains("MigLayout") && idx >= 0) {
                // Insert on its own wrapped row above Matching so it never overlaps the right-side button column
                grandParent.add(row, "span 2, wrap", idx);
            } else {
                Object constraints = null;
                if (grandParent.getLayout() instanceof BorderLayout) {
                    constraints = ((BorderLayout) grandParent.getLayout()).getConstraints(cbParent);
                }
                JPanel wrapper = new JPanel(new BorderLayout(0, 4));
                wrapper.setOpaque(false);
                grandParent.remove(cbParent);
                wrapper.add(row, BorderLayout.NORTH);
                wrapper.add(cbParent, BorderLayout.SOUTH);
                if (constraints != null) {
                    grandParent.add(wrapper, constraints);
                } else if (idx >= 0) {
                    grandParent.add(wrapper, idx);
                } else {
                    grandParent.add(wrapper);
                }
            }
            grandParent.revalidate();
        } else {
            cbParent.add(row);
            cbParent.revalidate();
        }
    }

    private static void wrapButton(AbstractButton btn, final JCheckBox samplerCB, final JCheckBox txCB, final Runnable customAction) {
        if (btn == null) return;
        final ActionListener[] orig = btn.getActionListeners();
        for (ActionListener al : orig) btn.removeActionListener(al);
        btn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                if (samplerCB.isSelected() || txCB.isSelected()) {
                    customAction.run();
                } else {
                    for (ActionListener al : orig) al.actionPerformed(e);
                }
            }
        });
    }

    private static void wrapTextField(JTextField tf, final JCheckBox samplerCB, final JCheckBox txCB, final Runnable customAction) {
        if (tf == null) return;
        final ActionListener[] orig = tf.getActionListeners();
        for (ActionListener al : orig) tf.removeActionListener(al);
        tf.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                if (samplerCB.isSelected() || txCB.isSelected()) {
                    customAction.run();
                } else {
                    for (ActionListener al : orig) al.actionPerformed(e);
                }
            }
        });
    }

    private static <T> T field(Object target, String name, Class<T> type) {
        try {
            Field f = SearchTreeDialog.class.getDeclaredField(name);
            f.setAccessible(true);
            Object val = f.get(target);
            return type.isInstance(val) ? type.cast(val) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static final class NameSearchController {
        private final JTextField searchTF;
        private final JTextField replaceTF;
        private final JCheckBox isRegexpCB;
        private final JCheckBox isCaseSensitiveCB;
        private final JLabel statusLabel;
        private final JCheckBox samplerCB;
        private final JCheckBox txCB;

        private final List<JMeterTreeNode> matches = new ArrayList<JMeterTreeNode>();
        private int currentIndex = -1;

        NameSearchController(JTextField searchTF, JTextField replaceTF,
                             JCheckBox isRegexpCB, JCheckBox isCaseSensitiveCB,
                             JLabel statusLabel, JCheckBox samplerCB, JCheckBox txCB) {
            this.searchTF = searchTF;
            this.replaceTF = replaceTF;
            this.isRegexpCB = isRegexpCB;
            this.isCaseSensitiveCB = isCaseSensitiveCB;
            this.statusLabel = statusLabel;
            this.samplerCB = samplerCB;
            this.txCB = txCB;
        }

        void search(boolean expand) {
            clearHighlights();
            matches.clear();
            currentIndex = -1;

            String query = searchTF.getText();
            if (query == null || query.isEmpty()) {
                setStatus("Enter text to search.");
                return;
            }
            Pattern p = compileOrReport(query);
            if (p == null) return;

            final boolean wantSamplers = samplerCB.isSelected();
            final boolean wantTx = txCB.isSelected();
            final Pattern pat = p;

            PropertyWalker.forEachNode(new PropertyWalker.NodeVisitor() {
                @Override public void visit(JMeterTreeNode node, TestElement el) {
                    boolean typeMatch = (wantSamplers && el instanceof Sampler)
                            || (wantTx && el instanceof TransactionController);
                    if (!typeMatch) return;
                    String name = node.getName();
                    if (name != null && pat.matcher(name).find()) {
                        node.setMarkedBySearch(true);
                        matches.add(node);
                    }
                }
            });

            GuiPackage gp = GuiPackage.getInstance();
            if (gp != null && gp.getMainFrame() != null) {
                if (expand && gp.getMainFrame().getTree() != null) {
                    JTree tree = gp.getMainFrame().getTree();
                    for (JMeterTreeNode m : matches) {
                        tree.expandPath(new TreePath(m.getPath()).getParentPath());
                    }
                }
                gp.getMainFrame().repaint();
            }

            if (matches.isEmpty()) {
                setStatus("No matching names found.");
            } else {
                currentIndex = 0;
                Gui.selectNow(matches.get(0));
                setStatus("Found " + matches.size() + " match(es) (1/" + matches.size() + ")");
            }
        }

        void navigate(int delta) {
            if (matches.isEmpty()) {
                search(false);
                return;
            }
            currentIndex = (currentIndex + delta + matches.size()) % matches.size();
            Gui.selectNow(matches.get(currentIndex));
            setStatus("Match " + (currentIndex + 1) + " of " + matches.size());
        }

        void replaceCurrent() {
            String query = searchTF.getText();
            if (query == null || query.isEmpty()) return;
            Pattern p = compileOrReport(query);
            if (p == null) return;

            GuiPackage gp = GuiPackage.getInstance();
            if (gp == null || gp.getTreeModel() == null) return;
            JMeterTreeNode node = (!matches.isEmpty() && currentIndex >= 0 && currentIndex < matches.size())
                    ? matches.get(currentIndex)
                    : gp.getCurrentNode();
            if (node == null || !isTargetNode(node.getTestElement())) {
                setStatus("Select a matching Sampler or Transaction.");
                return;
            }

            boolean isRegex = isRegexpCB != null && isRegexpCB.isSelected();
            String oldName = node.getName();
            String newName = replaceMatches(oldName, p, replaceTF.getText(), isRegex);
            if (!oldName.equals(newName)) {
                renameNode(gp.getTreeModel(), node, newName);
                Gui.refreshAfterModel();
                setStatus("Replaced: " + oldName + " -> " + newName);
            } else {
                setStatus("No match in current node name.");
            }
        }

        void replaceAll() {
            String query = searchTF.getText();
            if (query == null || query.isEmpty()) {
                setStatus("Enter text to search.");
                return;
            }
            final Pattern p = compileOrReport(query);
            if (p == null) return;

            final GuiPackage gp = GuiPackage.getInstance();
            if (gp == null || gp.getTreeModel() == null) return;
            final JMeterTreeModel model = gp.getTreeModel();
            final boolean isRegex = isRegexpCB != null && isRegexpCB.isSelected();
            final boolean wantSamplers = samplerCB.isSelected();
            final boolean wantTx = txCB.isSelected();
            final String rep = replaceTF.getText();

            final int[] count = {0};
            PropertyWalker.forEachNode(new PropertyWalker.NodeVisitor() {
                @Override public void visit(JMeterTreeNode node, TestElement el) {
                    boolean typeMatch = (wantSamplers && el instanceof Sampler)
                            || (wantTx && el instanceof TransactionController);
                    if (!typeMatch) return;
                    String oldName = node.getName();
                    if (oldName == null || !p.matcher(oldName).find()) return;
                    String newName = replaceMatches(oldName, p, rep, isRegex);
                    if (!oldName.equals(newName)) {
                        renameNode(model, node, newName);
                        count[0]++;
                    }
                }
            });

            if (count[0] > 0) {
                Gui.refreshAfterModel();
                setStatus("Replaced in " + count[0] + " element name(s).");
            } else {
                setStatus("No matching names found.");
            }
        }

        void reset() {
            clearHighlights();
            matches.clear();
            currentIndex = -1;
            setStatus(" ");
        }

        private boolean isTargetNode(TestElement el) {
            return (samplerCB.isSelected() && el instanceof Sampler)
                    || (txCB.isSelected() && el instanceof TransactionController);
        }

        private static void renameNode(JMeterTreeModel model, JMeterTreeNode node, String newName) {
            node.setName(newName);
            if (node.getTestElement() != null) {
                node.getTestElement().setName(newName);
            }
            model.nodeChanged(node);
        }

        private static void clearHighlights() {
            PropertyWalker.forEachNode(new PropertyWalker.NodeVisitor() {
                @Override public void visit(JMeterTreeNode node, TestElement el) {
                    if (node.isMarkedBySearch()) node.setMarkedBySearch(false);
                }
            });
            GuiPackage gp = GuiPackage.getInstance();
            if (gp != null && gp.getMainFrame() != null) gp.getMainFrame().repaint();
        }

        private Pattern compileOrReport(String query) {
            try {
                boolean matchCase = isCaseSensitiveCB != null && isCaseSensitiveCB.isSelected();
                boolean isRegex = isRegexpCB != null && isRegexpCB.isSelected();
                return compileQuery(query, matchCase, isRegex);
            } catch (PatternSyntaxException e) {
                setStatus("Invalid regex: " + e.getDescription());
                return null;
            }
        }

        private void setStatus(String text) {
            if (statusLabel != null) statusLabel.setText(text);
        }
    }
}
