package com.studio.jmeter.ui;

import com.studio.jmeter.beautify.FormatException;
import com.studio.jmeter.beautify.Json;
import com.studio.jmeter.beautify.XPathBuilder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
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
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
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
 * UI based correlation: select a value in a response (or search from a request body)
 * and create the matching extractor (JSON, Regular Expression, XPath or Boundary)
 * on the auto-detected sampler that produced the response.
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
    private final String selectedValue;
    private final JMeterTreeNode originNode;

    private final JMeterTreeNode targetNode;
    private final JTextField samplerDisplay = new JTextField(24);
    private final JComboBox<Type> type = new JComboBox<Type>(Type.values());
    private final JTextField var = new JTextField(24), def = new JTextField(24), right = new JTextField(24);
    private final JComboBox<String> expr = new JComboBox<String>();
    private final JComboBox<String> applyTo = new JComboBox<String>();
    private final JSpinner match = new JSpinner(new SpinnerNumberModel(1, -1, 9999, 1));
    private final JLabel exprLabel = new JLabel(), rightLabel = new JLabel("Right boundary:");
    private final JTextArea validationLog = new JTextArea(4, 48);
    private boolean hasValidated;
    private Json.Node jsonNode;
    private String[] xp;

    static void open(JTextComponent c, int s, int e) {
        SampleResult sr = CorrelationSupport.findSelectedSampleResult(c);
        new ExtractorDialog(c, c.getText(), s, e, sr, false, null, null).setVisible(true);
    }

    static void openFromBodySearch(JTextComponent origin, JMeterTreeNode originNode, int originS, int originE,
            String selText, CorrelationSupport.ResponseHit hit) {
        new ExtractorDialog(origin, hit.responseText, hit.start, hit.end, hit.sampleResult, hit.inHeaders,
                originNode, selText).setVisible(true);
    }

    private ExtractorDialog(Component anchor, String responseText, int s, int e, SampleResult sr, boolean inHeaders,
            JMeterTreeNode originNode, String explicitValue) {
        super(SwingUtilities.getWindowAncestor(anchor) instanceof Window ? SwingUtilities.getWindowAncestor(anchor) : Gui.frame(),
                "Studio - Create Extractor (Correlation)", ModalityType.APPLICATION_MODAL);
        this.text = responseText == null ? "" : responseText;
        this.s = Math.max(0, Math.min(s, this.text.length()));
        this.e = Math.max(this.s, Math.min(e, this.text.length()));
        this.selectedValue = explicitValue != null ? explicitValue : this.text.substring(this.s, this.e);
        this.originNode = originNode;

        try { jsonNode = Json.locate(Json.parse(this.text), this.s, this.e); } catch (FormatException ex) { jsonNode = null; }
        if (this.text.trim().startsWith("<")) xp = XPathBuilder.build(this.text, this.s);
        for (String[] a : APPLY) applyTo.addItem(a[0]);
        if (inHeaders) applyTo.setSelectedItem("Response headers");

        JMeterTreeNode cur = GuiPackage.getInstance() != null ? GuiPackage.getInstance().getCurrentNode() : null;
        CorrelationSupport.SamplerMatch matched = CorrelationSupport.matchSampler(sr, originNode != null ? originNode : cur);
        this.targetNode = matched.node;

        samplerDisplay.setText(matched.name);
        samplerDisplay.setEditable(false);
        if (!matched.reason.isEmpty()) {
            samplerDisplay.setToolTipText(matched.reason + (targetNode != null ? "  |  " + Gui.path(targetNode) : ""));
        }
        expr.setEditable(true);

        JPanel f = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;
        row = line(f, g, row, new JLabel("Add extractor to sampler:"), samplerDisplay);
        row = line(f, g, row, new JLabel("Extractor type:"), type);
        row = line(f, g, row, new JLabel("Variable name:"), var);
        row = line(f, g, row, exprLabel, expr);
        row = line(f, g, row, rightLabel, right);
        row = line(f, g, row, new JLabel("Apply to:"), applyTo);
        row = line(f, g, row, new JLabel("Match No.  (1 = first, 0 = random, -1 = all):"), match);
        row = line(f, g, row, new JLabel("Default value:"), def);

        validationLog.setEditable(false);
        validationLog.setLineWrap(true);
        validationLog.setWrapStyleWord(true);
        validationLog.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        validationLog.setBackground(StudioUi.surfaceBackground());
        validationLog.setText("Click 'Validate Expression' to test the expression output.");
        JScrollPane logScroll = StudioUi.smoothScroll(validationLog);
        logScroll.setBorder(BorderFactory.createTitledBorder("Validation Output"));
        g.gridx = 0; g.gridy = row; g.gridwidth = 2; g.weightx = 1; g.weighty = 1; g.fill = GridBagConstraints.BOTH;
        f.add(logScroll, g);

        JButton validate = StudioUi.secondaryButton("Validate Expression");
        JButton ok = StudioUi.primaryButton("Create Extractor and Replace the variable");
        JButton cancel = StudioUi.secondaryButton("Cancel");
        validate.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent ev) { hasValidated = true; updateValidationLog(); }
        });
        ok.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { create(); } });
        cancel.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { dispose(); } });
        JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT, StudioUi.GAP, 2));
        b.add(validate); b.add(ok); b.add(cancel);

        JPanel root = new JPanel(new BorderLayout(StudioUi.GAP, StudioUi.GAP));
        root.setBorder(StudioUi.outerBorder());
        root.add(f, BorderLayout.CENTER); root.add(b, BorderLayout.SOUTH);
        setContentPane(root);
        setMinimumSize(new java.awt.Dimension(660, 480));
        pack();
        setLocationRelativeTo(anchor);

        type.setSelectedItem(jsonNode != null ? Type.JSON : xp != null ? Type.XPATH : Type.REGEX);
        applyType();
        type.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent ev) { applyType(); if (hasValidated) updateValidationLog(); }
        });
        expr.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent ev) { if (hasValidated) updateValidationLog(); }
        });
        match.addChangeListener(new ChangeListener() {
            @Override public void stateChanged(ChangeEvent ev) {
                hasValidated = true;
                updateValidationLog();
            }
        });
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
        pack();
    }

    private static String lastWord(String l) {
        Matcher m = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*").matcher(l);
        String w = "value";
        while (m.find()) w = m.group();
        return w;
    }

    // -------------------------------------------------------------- validate
    private void updateValidationLog() {
        Type t = (Type) type.getSelectedItem();
        String x = currentExpr();
        if (x.isEmpty()) {
            validationLog.setForeground(new Color(160, 40, 40));
            validationLog.setText("Expression is empty.");
            return;
        }
        try {
            List<String> matches = evaluateMatches(t, x);
            if (matches.isEmpty()) {
                validationLog.setForeground(new Color(160, 40, 40));
                validationLog.setText("Matches found: 0  (no match - check the expression)");
                return;
            }
            int matchNo = ((Number) match.getValue()).intValue();
            StringBuilder out = new StringBuilder();
            out.append("Total matches: ").append(matches.size()).append("\n");
            if (matchNo == 0) {
                validationLog.setForeground(new Color(20, 110, 40));
                out.append("Match No. = 0 (random): will pick one of ").append(matches.size()).append(" match(es), e.g. ")
                   .append(shorten(matches.get(0)));
            } else if (matchNo == -1) {
                validationLog.setForeground(new Color(20, 110, 40));
                out.append("Match No. = -1 (all): ");
                int show = Math.min(5, matches.size());
                for (int i = 0; i < show; i++) {
                    if (i > 0) out.append(" | ");
                    out.append("#").append(i + 1).append("=").append(shorten(matches.get(i)));
                }
                if (matches.size() > show) out.append(" ... (+" + (matches.size() - show) + " more)");
            } else if (matchNo <= matches.size()) {
                validationLog.setForeground(new Color(20, 110, 40));
                out.append("Match #").append(matchNo).append(" value: ").append(matches.get(matchNo - 1));
            } else {
                validationLog.setForeground(new Color(180, 90, 0));
                out.append("Match #").append(matchNo).append(" out of range (only ").append(matches.size())
                   .append(" match(es) found) -> will use Default: ").append(def.getText());
            }
            validationLog.setText(out.toString());
            validationLog.setCaretPosition(0);
        } catch (Exception ex) {
            Throwable c = ex.getCause() != null ? ex.getCause() : ex;
            validationLog.setForeground(new Color(160, 40, 40));
            validationLog.setText("Invalid expression: " + shorten(String.valueOf(c.getMessage())));
        }
    }

    private List<String> evaluateMatches(Type t, String x) throws Exception {
        List<String> matches = new ArrayList<String>();
        switch (t) {
            case JSON: {
                Class<?> jp = Class.forName("com.jayway.jsonpath.JsonPath");
                Class<?> pred = Class.forName("com.jayway.jsonpath.Predicate");
                Object empty = Array.newInstance(pred, 0);
                Method m = jp.getMethod("read", String.class, String.class, empty.getClass());
                Object r = m.invoke(null, text, x, empty);
                if (r instanceof Collection) {
                    for (Object item : (Collection<?>) r) matches.add(String.valueOf(item));
                } else if (r != null) {
                    matches.add(String.valueOf(r));
                }
                break;
            }
            case XPATH: {
                DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
                try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Exception ignore) { }
                org.w3c.dom.Document d = f.newDocumentBuilder().parse(new InputSource(new StringReader(text)));
                NodeList nl = (NodeList) XPathFactory.newInstance().newXPath().evaluate(x, d, XPathConstants.NODESET);
                for (int i = 0; i < nl.getLength(); i++) matches.add(nl.item(i).getTextContent());
                break;
            }
            case BOUNDARY: {
                String lb = x, rb = right.getText();
                int from = 0;
                while (!lb.isEmpty() && (from = text.indexOf(lb, from)) >= 0) {
                    int a = from + lb.length(), z = rb.isEmpty() ? -1 : text.indexOf(rb, a);
                    if (z < 0) break;
                    matches.add(text.substring(a, z));
                    from = z;
                }
                break;
            }
            default: {
                Matcher m = Pattern.compile(x, Pattern.DOTALL).matcher(text);
                while (m.find()) {
                    matches.add(m.groupCount() >= 1 ? m.group(1) : m.group(0));
                }
            }
        }
        return matches;
    }

    private static String shorten(String s) { return s.length() > 80 ? s.substring(0, 77) + "..." : s; }

    // ---------------------------------------------------------------- create
    private void create() {
        String vn = var.getText().trim(), x = currentExpr();
        Type t = (Type) type.getSelectedItem();
        if (!vn.matches("[A-Za-z_0-9][A-Za-z_0-9.\\-]*")) { Gui.error(this, "Invalid variable name."); return; }
        if (x.isEmpty()) { Gui.error(this, "The expression is empty."); return; }
        if (targetNode == null) { Gui.error(this, "No sampler found in the test plan to attach the extractor to."); return; }
        String matchNo = String.valueOf(match.getValue()), dv = def.getText();
        String use = APPLY[Math.max(0, applyTo.getSelectedIndex())][1];
        try {
            TestElement ex;
            switch (t) {
                case JSON: {
                    String cls = "org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor";
                    for (int i = 0; i < targetNode.getChildCount(); i++) {
                        JMeterTreeNode ch = (JMeterTreeNode) targetNode.getChildAt(i);
                        TestElement te = ch.getTestElement();
                        if (te != null && te.getClass().getName().equals(cls)) {
                            te.setProperty("JSONPostProcessor.referenceNames", te.getPropertyAsString("JSONPostProcessor.referenceNames") + ";" + vn);
                            te.setProperty("JSONPostProcessor.jsonPathExprs", te.getPropertyAsString("JSONPostProcessor.jsonPathExprs") + ";" + x);
                            te.setProperty("JSONPostProcessor.match_numbers", te.getPropertyAsString("JSONPostProcessor.match_numbers") + ";" + matchNo);
                            te.setProperty("JSONPostProcessor.defaultValues", te.getPropertyAsString("JSONPostProcessor.defaultValues") + ";" + dv);
                            finish(vn, targetNode);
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
            GuiPackage.getInstance().getTreeModel().addComponent(ex, targetNode);
            finish(vn, targetNode);
        } catch (Exception err) {
            Gui.error(this, "Could not create the extractor: " + err);
        }
    }

    private void finish(String vn, JMeterTreeNode target) {
        Gui.copy("${" + vn + "}");
        dispose();
        // Return to the originating sampler if opened from request body search
        if (originNode != null) {
            Gui.selectNow(originNode);
        }
        Gui.refreshAfterModel();
        CorrelationReplaceDialog.open(target, vn, selectedValue);
    }
}
