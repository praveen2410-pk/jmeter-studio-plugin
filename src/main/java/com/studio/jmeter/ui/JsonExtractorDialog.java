package com.studio.jmeter.ui;

import com.studio.jmeter.beautify.Json;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.TestElement;

/** Turns a selected JSON value in a response viewer into a JSON Extractor (JSONPostProcessor) on a chosen sampler. */
final class JsonExtractorDialog extends JDialog {
    private static final String CLS = "org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor";
    private static final String GUI = "org.apache.jmeter.extractor.json.jsonpath.gui.JSONPostProcessorGui";

    private final JComboBox<String> sampler = new JComboBox<String>();
    private final JTextField var = new JTextField(22), def = new JTextField(22);
    private final JComboBox<String> path = new JComboBox<String>();
    private final JSpinner match = new JSpinner(new SpinnerNumberModel(1, -1, 9999, 1));
    private final JLabel preview = new JLabel(" ");
    private final List<JMeterTreeNode> nodes = new ArrayList<JMeterTreeNode>();
    private final String json;

    static void open(JTextComponent c, Json.Node hit) {
        new JsonExtractorDialog(c, hit).setVisible(true);
    }

    private JsonExtractorDialog(JTextComponent c, Json.Node hit) {
        super(SwingUtilities.getWindowAncestor(c) instanceof Window ? SwingUtilities.getWindowAncestor(c) : Gui.frame(), "Studio - JSON Path Variable Picker", ModalityType.APPLICATION_MODAL);
        this.json = c.getText();
        String key = hit.key != null ? hit.key : (hit.parent != null && hit.parent.key != null ? hit.parent.key + "_item" : "value");
        String vname = key.replaceAll("[^A-Za-z0-9_]", "_").replaceAll("^(\\d)", "_$1");
        var.setText(vname);
        def.setText(vname + "_not_found");
        path.setEditable(true);
        DefaultComboBoxModel<String> pm = new DefaultComboBoxModel<String>();
        pm.addElement(hit.path);
        if (hit.key != null && hit.key.matches("[A-Za-z_][A-Za-z0-9_]*")) pm.addElement("$.." + hit.key);
        path.setModel(pm);
        path.setSelectedItem(hit.path);

        // sampler choices
        List<JMeterTreeNode> all = Gui.samplers();
        String guess = guessSamplerName(c);
        JMeterTreeNode cur = GuiPackage.getInstance().getCurrentNode();
        int sel = 0;
        for (int i = 0; i < all.size(); i++) {
            nodes.add(all.get(i));
            sampler.addItem(all.get(i).getName());
            if (guess != null && guess.equals(all.get(i).getName())) sel = i;
            else if (guess == null && all.get(i) == cur) sel = i;
        }
        if (!nodes.isEmpty()) sampler.setSelectedIndex(sel);

        JPanel f = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;
        row = line(f, g, row, "Add extractor to sampler:", sampler);
        row = line(f, g, row, "Variable name:", var);
        row = line(f, g, row, "JSONPath expression:", path);
        row = line(f, g, row, "Match No. (-1 = random, 0 = all):", match);
        row = line(f, g, row, "Default value:", def);
        g.gridx = 0; g.gridy = row; g.gridwidth = 2; f.add(preview, g);

        JButton ok = new JButton("Create extractor"), cancel = new JButton("Cancel");
        ok.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { create(); } });
        cancel.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { dispose(); } });
        JPanel b = new JPanel();
        b.add(ok); b.add(cancel);
        JPanel root = new JPanel(new BorderLayout(6, 6));
        root.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(f, BorderLayout.CENTER); root.add(b, BorderLayout.SOUTH);
        setContentPane(root);
        setMinimumSize(new java.awt.Dimension(560, 300));
        pack();
        setLocationRelativeTo(c);

        var.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { def.setText(var.getText() + "_not_found"); }
            public void removeUpdate(DocumentEvent e) { def.setText(var.getText() + "_not_found"); }
            public void changedUpdate(DocumentEvent e) { }
        });
        path.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { updatePreview(); } });
        updatePreview();
    }

    private static int line(JPanel p, GridBagConstraints g, int row, String label, Component c) {
        g.gridx = 0; g.gridy = row; g.gridwidth = 1; g.weightx = 0; p.add(new JLabel(label), g);
        g.gridx = 1; g.weightx = 1; p.add(c, g);
        return row + 1;
    }

    private String currentPath() { Object o = path.getEditor().getItem(); return o == null ? "" : o.toString().trim(); }

    /** Match count via the Jayway JSONPath library bundled with JMeter (reflection keeps this plugin dependency free). */
    private void updatePreview() {
        String p = currentPath();
        try {
            Class<?> jp = Class.forName("com.jayway.jsonpath.JsonPath");
            Class<?> pred = Class.forName("com.jayway.jsonpath.Predicate");
            Object empty = Array.newInstance(pred, 0);
            Method m = jp.getMethod("read", String.class, String.class, empty.getClass());
            Object r = m.invoke(null, json, p, empty);
            int n = r == null ? 0 : r instanceof Collection ? ((Collection<?>) r).size() : 1;
            preview.setText("Matches: " + n + (n > 0 ? "   first: " + shorten(first(r)) : ""));
        } catch (Exception ex) {
            Throwable t = ex.getCause() != null ? ex.getCause() : ex;
            preview.setText("Match count unavailable: " + shorten(String.valueOf(t.getMessage())));
        }
    }

    private static Object first(Object r) {
        if (r instanceof Collection) { Collection<?> c = (Collection<?>) r; return c.isEmpty() ? "" : c.iterator().next(); }
        return r;
    }

    private static String shorten(Object o) { String s = String.valueOf(o); return s.length() > 60 ? s.substring(0, 57) + "..." : s; }

    /** Looks for the selected sample in a View Results Tree (any JTree in the window other than the test-plan tree). */
    private static String guessSamplerName(JTextComponent c) {
        Window w = SwingUtilities.getWindowAncestor(c);
        if (w == null) return null;
        JTree main = GuiPackage.getInstance().getMainFrame().getTree();
        List<JTree> trees = new ArrayList<JTree>();
        collect(w, trees);
        for (JTree t : trees) {
            if (t == main) continue;
            TreePath tp = t.getSelectionPath();
            if (tp == null) continue;
            Object last = tp.getLastPathComponent();
            Object uo = last instanceof DefaultMutableTreeNode ? ((DefaultMutableTreeNode) last).getUserObject() : null;
            if (uo instanceof SampleResult) return ((SampleResult) uo).getSampleLabel();
        }
        return null;
    }

    private static void collect(java.awt.Container c, List<JTree> out) {
        for (Component ch : c.getComponents()) {
            if (ch instanceof JTree) out.add((JTree) ch);
            if (ch instanceof java.awt.Container) collect((java.awt.Container) ch, out);
        }
    }

    private void create() {
        String vn = var.getText().trim(), jp = currentPath();
        if (!vn.matches("[A-Za-z_0-9][A-Za-z_0-9.\\-]*")) { Gui.error(this, "Invalid variable name."); return; }
        if (jp.isEmpty()) { Gui.error(this, "JSONPath is empty."); return; }
        if (nodes.isEmpty()) { Gui.error(this, "The test plan has no samplers to attach the extractor to."); return; }
        JMeterTreeNode target = nodes.get(sampler.getSelectedIndex());
        String matchNo = String.valueOf(match.getValue()), dv = def.getText();
        try {
            for (int i = 0; i < target.getChildCount(); i++) {
                JMeterTreeNode ch = (JMeterTreeNode) target.getChildAt(i);
                TestElement te = ch.getTestElement();
                if (te != null && te.getClass().getName().equals(CLS)) {   // extend an existing JSON Extractor
                    te.setProperty("JSONPostProcessor.referenceNames", te.getPropertyAsString("JSONPostProcessor.referenceNames") + ";" + vn);
                    te.setProperty("JSONPostProcessor.jsonPathExprs", te.getPropertyAsString("JSONPostProcessor.jsonPathExprs") + ";" + jp);
                    te.setProperty("JSONPostProcessor.match_numbers", te.getPropertyAsString("JSONPostProcessor.match_numbers") + ";" + matchNo);
                    te.setProperty("JSONPostProcessor.defaultValues", te.getPropertyAsString("JSONPostProcessor.defaultValues") + ";" + dv);
                    finish(vn, target);
                    return;
                }
            }
            TestElement ex = Gui.create(CLS, GUI, "JSON Extractor - " + vn);
            ex.setProperty("JSONPostProcessor.referenceNames", vn);
            ex.setProperty("JSONPostProcessor.jsonPathExprs", jp);
            ex.setProperty("JSONPostProcessor.match_numbers", matchNo);
            ex.setProperty("JSONPostProcessor.defaultValues", dv);
            ex.setProperty("JSONPostProcessor.compute_concat", false);
            GuiPackage.getInstance().getTreeModel().addComponent(ex, target);
            finish(vn, target);
        } catch (Exception e) {
            Gui.error(this, "Could not create the JSON Extractor: " + e);
        }
    }

    private void finish(String vn, JMeterTreeNode target) {
        Gui.copy("${" + vn + "}");
        Gui.refreshAfterModel();
        dispose();
        Gui.info(Gui.frame(), "JSON Extractor added under '" + target.getName() + "'.\n${" + vn + "} is on your clipboard - paste it where the value is needed.");
    }
}
