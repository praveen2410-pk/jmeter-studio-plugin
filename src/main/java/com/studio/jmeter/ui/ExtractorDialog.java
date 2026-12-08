package com.studio.jmeter.ui;

import com.studio.jmeter.beautify.FormatException;
import com.studio.jmeter.beautify.Json;
import com.studio.jmeter.beautify.XPathBuilder;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.StringReader;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.TestElement;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * UI based correlation: select a value in a response and create the matching extractor
 * (JSON, Regular Expression, XPath or Boundary) on the sampler that produced the response.
 */
final class ExtractorDialog extends JDialog {
    private enum Type {
        JSON("JSON Extractor  (JSONPath)"), REGEX("Regular Expression Extractor"), XPATH("XPath Extractor"), BOUNDARY("Boundary Extractor  (left / right text)");
        final String label;
        Type(String l) { label = l; }
        @Override public String toString() { return label; }
    }

    private static final String[][] APPLY = {{"Body", "false"}, {"Body (unescaped)", "unescaped"}, {"Response headers", "true"},
        {"Request headers", "request_headers"}, {"URL", "URL"}, {"Response code", "code"}, {"Response message", "message"}};

    private final String text;
    private final int s, e;
    private final JComboBox<String> sampler = new JComboBox<String>();
    private final JComboBox<Type> type = new JComboBox<Type>(Type.values());
    private final JTextField var = new JTextField(24), def = new JTextField(24), right = new JTextField(24);
    private final JComboBox<String> expr = new JComboBox<String>();
    private final JComboBox<String> applyTo = new JComboBox<String>();
    private final JSpinner match = new JSpinner(new SpinnerNumberModel(1, -1, 9999, 1));
    private final JLabel exprLabel = new JLabel(), rightLabel = new JLabel("Right boundary:"), preview = new JLabel(" ");
    private final List<JMeterTreeNode> nodes = new ArrayList<JMeterTreeNode>();
    private Json.Node jsonNode;
    private String[] xp;
    private boolean userNamedVar;

    static void open(JTextComponent c, int s, int e) { new ExtractorDialog(c, s, e).setVisible(true); }

    private ExtractorDialog(JTextComponent c, int s, int e) {
        super(SwingUtilities.getWindowAncestor(c) instanceof Window ? SwingUtilities.getWindowAncestor(c) : Gui.frame(), "Studio - Create Extractor (Correlation)", ModalityType.APPLICATION_MODAL);
        this.text = c.getText();
        this.s = Math.max(0, Math.min(s, text.length()));
        this.e = Math.max(this.s, Math.min(e, text.length()));
        try { jsonNode = Json.locate(Json.parse(text), this.s, this.e); } catch (FormatException ex) { jsonNode = null; }
        if (text.trim().startsWith("<")) xp = XPathBuilder.build(text, this.s);
        for (String[] a : APPLY) applyTo.addItem(a[0]);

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
        expr.setEditable(true);

        JPanel f = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;
        row = line(f, g, row, new JLabel("Add extractor to sampler:"), sampler);
        row = line(f, g, row, new JLabel("Extractor type:"), type);
        row = line(f, g, row, new JLabel("Variable name:"), var);
        row = line(f, g, row, exprLabel, expr);
        row = line(f, g, row, rightLabel, right);
        row = line(f, g, row, new JLabel("Apply to:"), applyTo);
        row = line(f, g, row, new JLabel("Match No.  (1 = first, 0 = random, -1 = all):"), match);
        row = line(f, g, row, new JLabel("Default value:"), def);
        g.gridx = 0; g.gridy = row; g.gridwidth = 2; f.add(preview, g);

        JButton ok = new JButton("Create extractor"), cancel = new JButton("Cancel");
        ok.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { create(); } });
        cancel.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { dispose(); } });
        JPanel b = new JPanel();
        b.add(ok); b.add(cancel);
        JPanel root = new JPanel(new BorderLayout(6, 6));
        root.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(f, BorderLayout.CENTER); root.add(b, BorderLayout.SOUTH);
        setContentPane(root);
        setMinimumSize(new java.awt.Dimension(640, 420));
        pack();
        setLocationRelativeTo(c);

        type.setSelectedItem(jsonNode != null ? Type.JSON : xp != null ? Type.XPATH : Type.REGEX);
        applyType();
        type.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { applyType(); } });
        expr.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { updatePreview(); } });
        var.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent ev) { def.setText(var.getText() + "_not_found"); }
            public void removeUpdate(DocumentEvent ev) { def.setText(var.getText() + "_not_found"); }
            public void changedUpdate(DocumentEvent ev) { }
        });
    }

    private static int line(JPanel p, GridBagConstraints g, int row, JLabel l, Component c) {
        g.gridx = 0; g.gridy = row; g.gridwidth = 1; g.weightx = 0; p.add(l, g);
        g.gridx = 1; g.weightx = 1; p.add(c, g);
        return row + 1;
    }

    private String selected() { return text.substring(s, e); }

    private String currentExpr() { Object o = expr.getEditor().getItem(); return o == null ? "" : o.toString().trim(); }

    // ------------------------------------------------------------ suggestions
    private static String ident(String raw) {
        String r = raw.replaceAll("[^A-Za-z0-9_]", "_").replaceAll("^_+|_+$", "");
        if (r.isEmpty()) return "value";
        return Character.isDigit(r.charAt(0)) ? "_" + r : r;
    }

    private String leftOf(int max) {
        String l = text.substring(Math.max(0, s - max), s);
        int nl = l.lastIndexOf('\n');
        return nl >= 0 ? l.substring(nl + 1) : l;
    }

    private String rightOf(int max) {
        String r = text.substring(e, Math.min(text.length(), e + max));
        int nl = r.indexOf('\n');
        return nl >= 0 ? r.substring(0, nl) : r;
    }

    private static String esc(String t) { return t.replaceAll("([\\\\.*+?^${}()|\\[\\]])", "\\\\$1"); }

    private void applyType() {
        Type t = (Type) type.getSelectedItem();
        DefaultComboBoxModel<String> m = new DefaultComboBoxModel<String>();
        String suggestName = "value";
        right.setText("");
        boolean two = false, scopeOk = true;
        switch (t) {
            case JSON:
                exprLabel.setText("JSONPath expression:");
                if (jsonNode != null) {
                    m.addElement(jsonNode.path);
                    if (jsonNode.key != null && jsonNode.key.matches("[A-Za-z_][A-Za-z0-9_]*")) m.addElement("$.." + jsonNode.key);
                    suggestName = jsonNode.key != null ? jsonNode.key : (jsonNode.parent != null && jsonNode.parent.key != null ? jsonNode.parent.key + "_item" : "value");
                } else m.addElement("$.");
                scopeOk = false;
                break;
            case XPATH:
                exprLabel.setText("XPath expression:");
                if (xp != null) { m.addElement(xp[0]); if (!xp[1].equals(xp[0])) m.addElement(xp[1]); suggestName = xp[0].replaceAll(".*/@?", "").replaceAll("\\[.*", ""); }
                else m.addElement("//");
                scopeOk = false;
                break;
            case BOUNDARY: {
                exprLabel.setText("Left boundary (text before the value):");
                String l = leftOf(20), r = rightOf(20);
                m.addElement(l);
                right.setText(r);
                two = true;
                suggestName = lastWord(l);
                break;
            }
            default: {
                exprLabel.setText("Regular expression  (value = group 1):");
                String sel = selected(), l = leftOf(24), r = rightOf(24);
                String lq = l.length() > 12 ? l.substring(l.length() - 12) : l, rq = r.length() > 12 ? r.substring(0, 12) : r;
                Set<String> opts = new LinkedHashSet<String>();
                String cap = sel.matches("\\d+") ? "(\\d+)" : "(.+?)";
                opts.add(esc(l) + cap + esc(r));
                if (!lq.equals(l) || !rq.equals(r)) opts.add(esc(lq) + cap + esc(rq));
                if ((l.endsWith("\"") || l.endsWith("'")) && (r.startsWith("\"") || r.startsWith("'"))) opts.add(esc(l) + "([^\"']*)" + esc(r));
                opts.add(esc(lq) + "(.+?)" + esc(rq));
                for (String o : opts) m.addElement(o);
                suggestName = lastWord(l);
            }
        }
        expr.setModel(m);
        if (m.getSize() > 0) expr.setSelectedIndex(0);
        right.setVisible(two); rightLabel.setVisible(two);
        right.setEnabled(two);
        applyTo.setEnabled(scopeOk);
        var.setText(ident(suggestName));
        def.setText(var.getText() + "_not_found");
        updatePreview();
        pack();
    }

    private static String lastWord(String l) {
        Matcher m = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*").matcher(l);
        String w = "value";
        while (m.find()) w = m.group();
        return w;
    }

    // --------------------------------------------------------------- preview
    private void updatePreview() {
        Type t = (Type) type.getSelectedItem();
        String x = currentExpr();
        try {
            int n; String first = "";
            switch (t) {
                case JSON: {
                    Class<?> jp = Class.forName("com.jayway.jsonpath.JsonPath");
                    Class<?> pred = Class.forName("com.jayway.jsonpath.Predicate");
                    Object empty = Array.newInstance(pred, 0);
                    Method m = jp.getMethod("read", String.class, String.class, empty.getClass());
                    Object r = m.invoke(null, text, x, empty);
                    n = r == null ? 0 : r instanceof Collection ? ((Collection<?>) r).size() : 1;
                    first = String.valueOf(r instanceof Collection ? (((Collection<?>) r).isEmpty() ? "" : ((Collection<?>) r).iterator().next()) : r);
                    break;
                }
                case XPATH: {
                    DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
                    try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Exception ignore) { }
                    org.w3c.dom.Document d = f.newDocumentBuilder().parse(new InputSource(new StringReader(text)));
                    NodeList nl = (NodeList) XPathFactory.newInstance().newXPath().evaluate(x, d, XPathConstants.NODESET);
                    n = nl.getLength();
                    first = n > 0 ? nl.item(0).getTextContent() : "";
                    break;
                }
                case BOUNDARY: {
                    String lb = x, rb = right.getText();
                    n = 0;
                    int from = 0;
                    while (!lb.isEmpty() && (from = text.indexOf(lb, from)) >= 0) {
                        int a = from + lb.length(), z = rb.isEmpty() ? -1 : text.indexOf(rb, a);
                        if (z < 0) break;
                        if (n == 0) first = text.substring(a, z);
                        n++; from = z;
                    }
                    break;
                }
                default: {
                    Matcher m = Pattern.compile(x, Pattern.DOTALL).matcher(text);
                    n = 0;
                    while (m.find()) { if (n == 0 && m.groupCount() >= 1) first = m.group(1); n++; }
                }
            }
            preview.setText("Matches in this response: " + n + (n > 0 ? "     first value: " + shorten(first) : "     (no match - check the expression)"));
        } catch (Exception ex) {
            Throwable c = ex.getCause() != null ? ex.getCause() : ex;
            preview.setText("Cannot evaluate: " + shorten(String.valueOf(c.getMessage())));
        }
    }

    private static String shorten(String s) { return s.length() > 60 ? s.substring(0, 57) + "..." : s; }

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

    // ---------------------------------------------------------------- create
    private void create() {
        String vn = var.getText().trim(), x = currentExpr();
        Type t = (Type) type.getSelectedItem();
        if (!vn.matches("[A-Za-z_0-9][A-Za-z_0-9.\\-]*")) { Gui.error(this, "Invalid variable name."); return; }
        if (x.isEmpty()) { Gui.error(this, "The expression is empty."); return; }
        if (nodes.isEmpty()) { Gui.error(this, "The test plan has no samplers to attach the extractor to."); return; }
        JMeterTreeNode target = nodes.get(sampler.getSelectedIndex());
        String matchNo = String.valueOf(match.getValue()), dv = def.getText();
        String use = APPLY[Math.max(0, applyTo.getSelectedIndex())][1];
        try {
            TestElement ex;
            switch (t) {
                case JSON: {
                    String cls = "org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor";
                    for (int i = 0; i < target.getChildCount(); i++) {
                        JMeterTreeNode ch = (JMeterTreeNode) target.getChildAt(i);
                        TestElement te = ch.getTestElement();
                        if (te != null && te.getClass().getName().equals(cls)) {   // extend the sampler's existing JSON Extractor
                            te.setProperty("JSONPostProcessor.referenceNames", te.getPropertyAsString("JSONPostProcessor.referenceNames") + ";" + vn);
                            te.setProperty("JSONPostProcessor.jsonPathExprs", te.getPropertyAsString("JSONPostProcessor.jsonPathExprs") + ";" + x);
                            te.setProperty("JSONPostProcessor.match_numbers", te.getPropertyAsString("JSONPostProcessor.match_numbers") + ";" + matchNo);
                            te.setProperty("JSONPostProcessor.defaultValues", te.getPropertyAsString("JSONPostProcessor.defaultValues") + ";" + dv);
                            finish(vn, target);
                            return;
                        }
                    }
                    ex = Gui.create(cls, "org.apache.jmeter.extractor.json.jsonpath.gui.JSONPostProcessorGui", "JSON Extractor - " + vn);
                    ex.setProperty("JSONPostProcessor.referenceNames", vn);
                    ex.setProperty("JSONPostProcessor.jsonPathExprs", x);
                    ex.setProperty("JSONPostProcessor.match_numbers", matchNo);
                    ex.setProperty("JSONPostProcessor.defaultValues", dv);
                    ex.setProperty("JSONPostProcessor.compute_concat", false);
                    break;
                }
                case XPATH:
                    ex = Gui.create("org.apache.jmeter.extractor.XPathExtractor", "org.apache.jmeter.extractor.gui.XPathExtractorGui", "XPath Extractor - " + vn);
                    ex.setProperty("XPathExtractor.refname", vn);
                    ex.setProperty("XPathExtractor.xpathQuery", x);
                    ex.setProperty("XPathExtractor.default", dv);
                    ex.setProperty("XPathExtractor.matchNumber", matchNo);
                    ex.setProperty("XPathExtractor.validate", false);
                    ex.setProperty("XPathExtractor.tolerant", false);
                    ex.setProperty("XPathExtractor.namespace", false);
                    ex.setProperty("XPathExtractor.fragment", false);
                    break;
                case BOUNDARY:
                    ex = Gui.create("org.apache.jmeter.extractor.BoundaryExtractor", "org.apache.jmeter.extractor.gui.BoundaryExtractorGui", "Boundary Extractor - " + vn);
                    ex.setProperty("BoundaryExtractor.useHeaders", use);
                    ex.setProperty("BoundaryExtractor.refname", vn);
                    ex.setProperty("BoundaryExtractor.lboundary", x);
                    ex.setProperty("BoundaryExtractor.rboundary", right.getText());
                    ex.setProperty("BoundaryExtractor.default", dv);
                    ex.setProperty("BoundaryExtractor.match_number", matchNo);
                    break;
                default:
                    ex = Gui.create("org.apache.jmeter.extractor.RegexExtractor", "org.apache.jmeter.extractor.gui.RegexExtractorGui", "Regex Extractor - " + vn);
                    ex.setProperty("RegexExtractor.useHeaders", use);
                    ex.setProperty("RegexExtractor.refname", vn);
                    ex.setProperty("RegexExtractor.regex", x);
                    ex.setProperty("RegexExtractor.template", "$1$");
                    ex.setProperty("RegexExtractor.default", dv);
                    ex.setProperty("RegexExtractor.match_number", matchNo);
            }
            GuiPackage.getInstance().getTreeModel().addComponent(ex, target);
            finish(vn, target);
        } catch (Exception err) {
            Gui.error(this, "Could not create the extractor: " + err);
        }
    }

    private void finish(String vn, JMeterTreeNode target) {
        Gui.copy("${" + vn + "}");
        Gui.refreshAfterModel();
        dispose();
        Gui.info(Gui.frame(), "Extractor added under '" + target.getName() + "'.\n${" + vn + "} is on your clipboard - paste it where the value is needed.");
    }
}
