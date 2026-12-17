package com.studio.jmeter.ui;

import com.studio.jmeter.vars.FunctionVariables;
import com.studio.jmeter.vars.Refactor;
import com.studio.jmeter.vars.VariableIndex;
import com.studio.jmeter.vars.VariableIndex.Def;
import com.studio.jmeter.vars.VariableIndex.Ref;
import com.studio.jmeter.vars.VariableIndex.Source;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;

/**
 * Clean section-based JMX Variable Inspector:
 * All Variables, CSV Variables, Correlation Variables, Parameters, JMeter Properties,
 * Script Variables (view-only), and Function Variables.
 */
public final class VariableInspectorDialog extends JDialog {
    private static VariableInspectorDialog instance;

    enum Section {
        ALL("All Variables"),
        CSV("CSV Variables"),
        CORRELATION("Correlation Variables"),
        PARAMETERS("Parameters"),
        PROPERTIES("JMeter Properties"),
        SCRIPTS("Script Variables"),
        FUNCTIONS("Function Variables");

        final String title;
        Section(String title) { this.title = title; }
    }

    static final class VarRow {
        final Section primarySection;
        final Source source;
        final JMeterTreeNode node;
        final String origName;
        String name;
        final String origValue;
        String value;
        final String sourceLabel;
        final int usageCount;
        final boolean defined;
        final boolean isProperty;
        final boolean isScript;
        final boolean isCsv;
        final boolean isUdv;
        final String customExpressionOrig;
        String customExpression;
        final String defaultKey;
        final boolean isBuiltIn;

        VarRow(Section primarySection, Source source, JMeterTreeNode node, String name, String value,
                String sourceLabel, int usageCount, boolean defined, boolean isProperty, boolean isScript, boolean isCsv, boolean isUdv) {
            this(primarySection, source, node, name, value, sourceLabel, usageCount, defined,
                    isProperty, isScript, isCsv, isUdv, null, null, false);
        }

        VarRow(Section primarySection, Source source, JMeterTreeNode node, String name, String value,
                String sourceLabel, int usageCount, boolean defined, boolean isProperty, boolean isScript, boolean isCsv, boolean isUdv,
                String customExpression, boolean isBuiltIn) {
            this(primarySection, source, node, name, value, sourceLabel, usageCount, defined,
                    isProperty, isScript, isCsv, isUdv, name, customExpression, isBuiltIn);
        }

        VarRow(Section primarySection, Source source, JMeterTreeNode node, String name, String value,
                String sourceLabel, int usageCount, boolean defined, boolean isProperty, boolean isScript, boolean isCsv, boolean isUdv,
                String defaultKey, String customExpression, boolean isBuiltIn) {
            this.primarySection = primarySection;
            this.source = source;
            this.node = node;
            this.origName = name;
            this.name = name;
            this.origValue = value == null ? "" : value;
            this.value = this.origValue;
            this.sourceLabel = sourceLabel;
            this.usageCount = usageCount;
            this.defined = defined;
            this.isProperty = isProperty;
            this.isScript = isScript;
            this.isCsv = isCsv;
            this.isUdv = isUdv;
            this.defaultKey = defaultKey;
            this.customExpressionOrig = customExpression;
            this.customExpression = customExpression;
            this.isBuiltIn = isBuiltIn;
        }

        String expression() {
            return customExpression != null ? customExpression : "${" + name + "}";
        }

        boolean expressionChanged() {
            String cur = expression();
            String orig = customExpressionOrig != null ? customExpressionOrig : "${" + origName + "}";
            return !cur.equals(orig);
        }

        String usageText() {
            if (isBuiltIn) return usageCount == 0 ? "Built-in" : usageCount + "x";
            if (!defined && !isProperty) return "Undefined (" + usageCount + "x)";
            return usageCount == 0 ? "Unused" : usageCount + "x";
        }

        boolean isUnused() {
            return usageCount == 0;
        }

        boolean nameChanged() {
            return !name.equals(origName);
        }

        boolean valueChanged() {
            return !value.equals(origValue);
        }
    }

    private final List<VarRow> allRows = new ArrayList<VarRow>();
    private final List<FunctionVariables.Entry> builtInFunctions = new ArrayList<FunctionVariables.Entry>();
    private final JTabbedPane tabs = new JTabbedPane();
    private final JTextField filter = new JTextField(20);
    private final JCheckBox onlyUnused = new JCheckBox("Unused only");
    private final JLabel summary = new JLabel(" ");
    private final JLabel editNotice = new JLabel(" ");

    private final JButton addBtn = StudioUi.primaryButton("Add");
    private final JButton copyBtn = StudioUi.secondaryButton("Copy");
    private final JButton exportBtn = StudioUi.secondaryButton("Export");
    private final JButton editBtn = StudioUi.secondaryButton("Edit");
    private final JButton saveBtn = StudioUi.secondaryButton("Save");
    private final JButton refreshBtn = StudioUi.secondaryButton("Refresh");

    private final SectionTableModel[] models = new SectionTableModel[Section.values().length];
    private final JTable[] tables = new JTable[Section.values().length];
    private boolean editing;

    public static void open() {
        if (GuiPackage.getInstance() == null) return;
        if (instance == null || !instance.isDisplayable()) instance = new VariableInspectorDialog();
        instance.load();
        instance.setVisible(true);
        instance.toFront();
    }

    private VariableInspectorDialog() {
        super(Gui.frame(), "Studio - Variable Inspector", false);
        setSize(960, 600);
        setLocationRelativeTo(Gui.frame());

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, StudioUi.GAP, 4));
        top.setOpaque(false);
        top.add(new JLabel("Filter:"));
        top.add(filter);
        top.add(onlyUnused);
        top.add(summary);

        Section[] sections = Section.values();
        for (int i = 0; i < sections.length; i++) {
            final Section sec = sections[i];
            models[i] = new SectionTableModel(sec);
            final JTable tbl = new JTable(models[i]);
            tbl.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
            StudioUi.styleTable(tbl);
            tbl.setDefaultRenderer(Object.class, StudioUi.paddedCellRenderer());
            if (sec == Section.FUNCTIONS) {
                tbl.getColumnModel().getColumn(0).setPreferredWidth(180);
                tbl.getColumnModel().getColumn(1).setPreferredWidth(360);
                tbl.getColumnModel().getColumn(2).setPreferredWidth(320);
            } else {
                tbl.getColumnModel().getColumn(0).setPreferredWidth(160);
                tbl.getColumnModel().getColumn(1).setPreferredWidth(180);
                tbl.getColumnModel().getColumn(2).setPreferredWidth(240);
                tbl.getColumnModel().getColumn(3).setPreferredWidth(170);
                tbl.getColumnModel().getColumn(4).setPreferredWidth(90);
            }
            tbl.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && !editing) {
                        int r = tbl.getSelectedRow();
                        if (r >= 0) {
                            VarRow row = models[sec.ordinal()].rows.get(r);
                            if (row.node != null) Gui.select(row.node);
                        }
                    }
                }
                @Override public void mousePressed(MouseEvent e) { maybeShowContextMenu(e, tbl, models[sec.ordinal()], sec); }
                @Override public void mouseReleased(MouseEvent e) { maybeShowContextMenu(e, tbl, models[sec.ordinal()], sec); }
            });
            tables[i] = tbl;
            tabs.addTab(sec.title, StudioUi.smoothScroll(tbl));
        }

        JPanel bottom = new JPanel(new BorderLayout(StudioUi.GAP, 0));
        bottom.setOpaque(false);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, StudioUi.GAP, 2));
        btns.setOpaque(false);
        btns.add(addBtn);
        btns.add(copyBtn);
        btns.add(exportBtn);
        btns.add(editBtn);
        btns.add(saveBtn);
        btns.add(refreshBtn);
        editNotice.setForeground(StudioUi.mutedForeground());
        bottom.add(btns, BorderLayout.WEST);
        bottom.add(editNotice, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout(StudioUi.GAP, StudioUi.GAP));
        root.setBorder(StudioUi.outerBorder());
        root.add(top, BorderLayout.NORTH);
        root.add(tabs, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);

        DocumentListener dl = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { applyFilters(); }
            public void removeUpdate(DocumentEvent e) { applyFilters(); }
            public void changedUpdate(DocumentEvent e) { applyFilters(); }
        };
        filter.getDocument().addDocumentListener(dl);
        onlyUnused.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { applyFilters(); } });
        tabs.addChangeListener(new ChangeListener() {
            @Override public void stateChanged(ChangeEvent e) {
                if (editing) setEditing(false);
                updateSectionUi();
            }
        });

        addBtn.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { addForCurrentSection(); } });
        copyBtn.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { copyCurrentSection(); } });
        exportBtn.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { exportCurrentSection(); } });
        editBtn.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { toggleEdit(); } });
        saveBtn.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { saveEdits(); } });
        refreshBtn.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { load(); } });

        updateButtons();
    }

    private Section activeSection() {
        int idx = Math.max(0, tabs.getSelectedIndex());
        return Section.values()[idx];
    }

    private JTable activeTable() {
        return tables[activeSection().ordinal()];
    }

    private SectionTableModel activeModel() {
        return models[activeSection().ordinal()];
    }

    // ------------------------------------------------------------------ data
    private void load() {
        setEditing(false);
        allRows.clear();
        VariableIndex ix = VariableIndex.scan();
        Map<String, List<Ref>> refs = ix.refsByName();
        Map<String, List<Ref>> propRefs = ix.propRefsByName();
        Set<String> seenKeys = new LinkedHashSet<String>();

        for (Def d : ix.defs) {
            Section sec = classify(d.source);
            boolean isProp = d.source == Source.PROPERTY;
            boolean isScript = d.source == Source.JSR223;
            boolean isCsv = d.source == Source.CSV;
            boolean isUdv = d.source == Source.USER_DEFINED;
            String key = (isProp ? "P:" : sec.name() + ":") + d.name + "@" + (d.node != null ? System.identityHashCode(d.node) : 0);
            if (!seenKeys.add(key)) continue;

            int usage = isProp
                    ? countRefs(propRefs.get(d.name))
                    : countVarUsage(d.name, refs);
            allRows.add(new VarRow(sec, d.source, d.node, d.name, d.value, d.source.label,
                    usage, true, isProp, isScript, isCsv, isUdv));
        }

        // Include JMeter properties referenced via ${__P(name)} / props.get("name") that aren't defined via props.put
        Set<String> definedProps = new LinkedHashSet<String>();
        for (VarRow r : allRows) if (r.isProperty) definedProps.add(r.name);
        for (Map.Entry<String, List<Ref>> en : propRefs.entrySet()) {
            if (definedProps.contains(en.getKey())) continue;
            List<Ref> rlist = en.getValue();
            JMeterTreeNode firstNode = rlist.isEmpty() ? null : rlist.get(0).node;
            allRows.add(new VarRow(Section.PROPERTIES, Source.PROPERTY, firstNode, en.getKey(),
                    "(JMeter property)", Source.PROPERTY.label, rlist.size(), true, true, false, false, false));
        }

        // Include undefined ${var} references under Parameters so user still sees unmapped variables
        for (String u : ix.undefined()) {
            List<Ref> rlist = refs.get(u);
            JMeterTreeNode firstNode = (rlist == null || rlist.isEmpty()) ? null : rlist.get(0).node;
            int cnt = rlist == null ? 0 : rlist.size();
            allRows.add(new VarRow(Section.PARAMETERS, Source.USER_DEFINED, firstNode, u,
                    "", "Undefined reference", cnt, false, false, false, false, false));
        }

        // Default built-in Function Variables (script JMX path, CSV data folder/file paths, time, date, 12-digit random, etc.)
        builtInFunctions.clear();
        builtInFunctions.addAll(FunctionVariables.discoverFromOpenPlan());
        Map<String, Integer> fnUsage = FunctionVariables.countExpressionUsages(builtInFunctions);
        for (FunctionVariables.Entry fe : builtInFunctions) {
            int usage = fnUsage.get(fe.name) != null ? fnUsage.get(fe.name) : 0;
            usage += countVarUsage(fe.name, refs);
            allRows.add(new VarRow(Section.FUNCTIONS, Source.FUNCTION, null, fe.name, fe.value,
                    fe.sourceLabel, usage, true, false, false, false, false, fe.defaultKey, fe.expression, true));
        }

        applyFilters();
    }

    private static int countRefs(List<Ref> list) {
        return list == null ? 0 : list.size();
    }

    private static int countVarUsage(String name, Map<String, List<Ref>> refs) {
        int total = countRefs(refs.get(name));
        String prefix = name + "_";
        for (Map.Entry<String, List<Ref>> en : refs.entrySet()) {
            String k = en.getKey();
            if (k.startsWith(prefix) && (k.matches(Pattern.quote(name) + "(?:_g\\d*|_\\d+(?:_g\\d+)?|_matchNr|_ALL)$"))) {
                total += en.getValue().size();
            }
        }
        return total;
    }

    private static Section classify(Source s) {
        switch (s) {
            case CSV: return Section.CSV;
            case JSON:
            case REGEX:
            case BOUNDARY:
            case XPATH:
            case EXTRACTOR:
            case FOREACH:
                return Section.CORRELATION;
            case PROPERTY: return Section.PROPERTIES;
            case JSR223: return Section.SCRIPTS;
            case FUNCTION: return Section.FUNCTIONS;
            default: return Section.PARAMETERS;
        }
    }

    private void applyFilters() {
        String q = filter.getText().trim().toLowerCase();
        boolean unusedOnly = onlyUnused.isSelected();

        for (Section sec : Section.values()) {
            SectionTableModel m = models[sec.ordinal()];
            m.rows.clear();
            for (VarRow r : allRows) {
                if (sec == Section.ALL && r.isBuiltIn) continue;
                if (sec != Section.ALL && r.primarySection != sec) continue;
                if (unusedOnly && sec != Section.FUNCTIONS && !r.isUnused()) continue;
                if (!q.isEmpty()) {
                    boolean hit = r.name.toLowerCase().contains(q)
                            || r.expression().toLowerCase().contains(q)
                            || r.value.toLowerCase().contains(q)
                            || r.sourceLabel.toLowerCase().contains(q);
                    if (!hit) continue;
                }
                m.rows.add(r);
            }
            m.fireTableDataChanged();
        }
        updateSectionUi();
    }

    private void updateSectionUi() {
        Section sec = activeSection();
        SectionTableModel m = activeModel();
        if (sec == Section.FUNCTIONS) {
            onlyUnused.setVisible(false);
            summary.setText("  " + m.rows.size() + " function(s)");
        } else {
            onlyUnused.setVisible(true);
            int unusedCnt = 0;
            for (VarRow r : m.rows) if (r.isUnused()) unusedCnt++;
            summary.setText("  " + m.rows.size() + " variable(s)  |  " + unusedCnt + " unused");
        }
        updateButtons();
    }

    private void updateButtons() {
        Section sec = activeSection();
        boolean readOnlyEdit = sec == Section.SCRIPTS;
        boolean canAdd = sec != Section.ALL && sec != Section.SCRIPTS && !editing;
        addBtn.setEnabled(canAdd);
        editBtn.setEnabled(!readOnlyEdit);
        editBtn.setText(editing ? "Cancel Edit" : "Edit");
        saveBtn.setEnabled(editing && !readOnlyEdit);
        if (sec == Section.SCRIPTS) {
            editNotice.setText("Script variables are view-only  ");
        } else if (editing) {
            if (sec == Section.FUNCTIONS) {
                editNotice.setText("Edit Name or Function Expression, then click Save  ");
            } else {
                editNotice.setText(sec == Section.CSV
                        ? "Edit Name, Expression, or Column (e.g. Column 2), then click Save  "
                        : "Edit Name or Expression (both stay in sync), then click Save  ");
            }
        } else if (sec == Section.FUNCTIONS) {
            editNotice.setText("Click Edit to customize Name/Function, Copy, or Add to plan  ");
        } else {
            editNotice.setText("Double-click any row to jump to element  ");
        }
    }

    private void setEditing(boolean on) {
        Section sec = activeSection();
        if (on && sec == Section.SCRIPTS) return;
        JTable tbl = activeTable();
        if (!on && tbl.isEditing() && tbl.getCellEditor() != null) {
            tbl.getCellEditor().cancelCellEditing();
        }
        editing = on;
        if (!on) {
            for (VarRow r : allRows) {
                r.name = r.origName;
                r.value = r.origValue;
                r.customExpression = r.customExpressionOrig;
            }
            activeModel().fireTableDataChanged();
        }
        updateButtons();
    }

    private void toggleEdit() {
        setEditing(!editing);
    }

    // --------------------------------------------------------------- actions
    private void addForCurrentSection() {
        Section sec = activeSection();
        switch (sec) {
            case CSV:
                ParameterizeDialog.openForStore(VariableStore.Store.CSV);
                load();
                break;
            case PARAMETERS:
                ParameterizeDialog.openForStore(VariableStore.Store.USER_DEFINED);
                load();
                break;
            case PROPERTIES:
                ParameterizeDialog.openForStore(VariableStore.Store.PROPERTIES);
                load();
                break;
            case CORRELATION:
                addCorrelationExtractor();
                break;
            case FUNCTIONS:
                addFunctionVariable();
                break;
            default:
                break;
        }
    }

    private void addCorrelationExtractor() {
        List<JMeterTreeNode> samplers = Gui.samplers();
        if (samplers.isEmpty()) {
            Gui.error(this, "No samplers found in the test plan to attach the extractor to.");
            return;
        }
        String[] samplerNames = new String[samplers.size()];
        for (int i = 0; i < samplers.size(); i++) samplerNames[i] = samplers.get(i).getName();
        JComboBox<String> samplerBox = new JComboBox<String>(samplerNames);
        JComboBox<String> typeBox = new JComboBox<String>(new String[]{"JSON Extractor", "Regular Expression Extractor", "Boundary Extractor", "XPath Extractor"});
        Set<String> used = new LinkedHashSet<String>();
        for (VarRow r : allRows) used.add(r.name.toLowerCase());
        JTextField nameField = new JTextField(ParameterizeDialog.nextUniqueName(used), 22);
        JTextField exprField = new JTextField(22);
        JTextField rightField = new JTextField(22);
        JTextField matchField = new JTextField("1", 8);

        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Sampler:"), g);
        g.gridx = 1; g.weightx = 1; p.add(samplerBox, g); row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Extractor type:"), g);
        g.gridx = 1; g.weightx = 1; p.add(typeBox, g); row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Variable name:"), g);
        g.gridx = 1; g.weightx = 1; p.add(nameField, g); row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Expression / Left boundary:"), g);
        g.gridx = 1; g.weightx = 1; p.add(exprField, g); row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Right boundary (Boundary only):"), g);
        g.gridx = 1; g.weightx = 1; p.add(rightField, g); row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Match No.:"), g);
        g.gridx = 1; g.weightx = 1; p.add(matchField, g);

        if (JOptionPane.showConfirmDialog(this, p, "Add Correlation Variable", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        String vn = nameField.getText().trim();
        String expr = exprField.getText().trim();
        if (!vn.matches("[A-Za-z_0-9][A-Za-z_0-9.\\-]*")) { Gui.error(this, "Invalid variable name."); return; }
        if (expr.isEmpty()) { Gui.error(this, "Expression is required."); return; }

        JMeterTreeNode target = samplers.get(samplerBox.getSelectedIndex());
        String matchNo = matchField.getText().trim().isEmpty() ? "1" : matchField.getText().trim();
        String dv = vn + "_not_found";
        try {
            TestElement ex;
            switch (typeBox.getSelectedIndex()) {
                case 0:
                    ex = Gui.create("org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor",
                            "org.apache.jmeter.extractor.json.jsonpath.gui.JSONPostProcessorGui", "JSON Extractor - " + vn);
                    ex.setProperty("JSONPostProcessor.referenceNames", vn);
                    ex.setProperty("JSONPostProcessor.jsonPathExprs", expr);
                    ex.setProperty("JSONPostProcessor.match_numbers", matchNo);
                    ex.setProperty("JSONPostProcessor.defaultValues", dv);
                    ex.setProperty("JSONPostProcessor.compute_concat", false);
                    break;
                case 2:
                    ex = Gui.create("org.apache.jmeter.extractor.BoundaryExtractor",
                            "org.apache.jmeter.extractor.gui.BoundaryExtractorGui", "Boundary Extractor - " + vn);
                    ex.setProperty("BoundaryExtractor.useHeaders", "false");
                    ex.setProperty("BoundaryExtractor.refname", vn);
                    ex.setProperty("BoundaryExtractor.lboundary", expr);
                    ex.setProperty("BoundaryExtractor.rboundary", rightField.getText());
                    ex.setProperty("BoundaryExtractor.default", dv);
                    ex.setProperty("BoundaryExtractor.match_number", matchNo);
                    break;
                case 3:
                    ex = Gui.create("org.apache.jmeter.extractor.XPathExtractor",
                            "org.apache.jmeter.extractor.gui.XPathExtractorGui", "XPath Extractor - " + vn);
                    ex.setProperty("XPathExtractor.refname", vn);
                    ex.setProperty("XPathExtractor.xpathQuery", expr);
                    ex.setProperty("XPathExtractor.default", dv);
                    ex.setProperty("XPathExtractor.matchNumber", matchNo);
                    break;
                default:
                    ex = Gui.create("org.apache.jmeter.extractor.RegexExtractor",
                            "org.apache.jmeter.extractor.gui.RegexExtractorGui", "Regex Extractor - " + vn);
                    ex.setProperty("RegexExtractor.useHeaders", "false");
                    ex.setProperty("RegexExtractor.refname", vn);
                    ex.setProperty("RegexExtractor.regex", expr);
                    ex.setProperty("RegexExtractor.template", "$1$");
                    ex.setProperty("RegexExtractor.default", dv);
                    ex.setProperty("RegexExtractor.match_number", matchNo);
                    break;
            }
            GuiPackage.getInstance().getTreeModel().addComponent(ex, target);
            Gui.refreshAfterModel();
            load();
        } catch (Exception exErr) {
            Gui.error(this, "Could not add extractor: " + exErr.getMessage());
        }
    }

    private void addFunctionVariable() {
        JTable tbl = activeTable();
        SectionTableModel m = activeModel();
        int[] sel = tbl.getSelectedRows();

        // Batch add when multiple rows are selected in Function Variables
        if (sel.length > 1) {
            JComboBox<String> modeBox = new JComboBox<String>(new String[]{
                    "Store JMeter expression (${__...})",
                    "Store resolved path / current value"
            });
            JComboBox<VariableStore.Store> storeBox = new JComboBox<VariableStore.Store>(new VariableStore.Store[]{
                    VariableStore.Store.USER_DEFINED, VariableStore.Store.PROPERTIES
            });
            JPanel p = new JPanel(new GridBagLayout());
            GridBagConstraints g = new GridBagConstraints();
            g.insets = new Insets(4, 4, 4, 4); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL;
            g.gridx = 0; g.gridy = 0; g.gridwidth = 2;
            p.add(new JLabel("Add " + sel.length + " selected function variable(s) to the Test Plan:"), g);
            g.gridwidth = 1; g.gridy = 1; p.add(new JLabel("Value to store:"), g);
            g.gridx = 1; g.weightx = 1; p.add(modeBox, g);
            g.gridx = 0; g.gridy = 2; g.weightx = 0; p.add(new JLabel("Store in:"), g);
            g.gridx = 1; g.weightx = 1; p.add(storeBox, g);

            if (JOptionPane.showConfirmDialog(this, p, "Add Function Variables",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
                return;
            }
            boolean useValue = modeBox.getSelectedIndex() == 1;
            List<VariableStore.Var> list = new ArrayList<VariableStore.Var>();
            for (int r : sel) {
                VarRow row = m.rows.get(r);
                VariableStore.Var v = new VariableStore.Var(row.name);
                v.values.add(useValue ? row.value : row.expression());
                list.add(v);
            }
            storeFunctionVars((VariableStore.Store) storeBox.getSelectedItem(), list);
            return;
        }

        List<FunctionVariables.Entry> presets = builtInFunctions.isEmpty()
                ? FunctionVariables.discoverFromOpenPlan()
                : builtInFunctions;
        if (presets.isEmpty()) return;

        int initialIdx = 0;
        if (sel.length == 1) {
            VarRow selected = m.rows.get(sel[0]);
            for (int i = 0; i < presets.size(); i++) {
                if (presets.get(i).name.equals(selected.name)) {
                    initialIdx = i;
                    break;
                }
            }
        }

        String[] presetLabels = new String[presets.size()];
        for (int i = 0; i < presets.size(); i++) {
            FunctionVariables.Entry e = presets.get(i);
            presetLabels[i] = e.name + "  (" + e.sourceLabel + ")";
        }

        final JComboBox<String> presetBox = new JComboBox<String>(presetLabels);
        final JTextField nameField = new JTextField(26);
        final JTextField exprField = new JTextField(32);
        final JTextField valPreview = new JTextField(32);
        valPreview.setEditable(false);
        final JComboBox<String> modeBox = new JComboBox<String>(new String[]{
                "Use Expression (${__...})",
                "Use Resolved Value / Path"
        });
        final JComboBox<VariableStore.Store> storeBox = new JComboBox<VariableStore.Store>(new VariableStore.Store[]{
                VariableStore.Store.USER_DEFINED, VariableStore.Store.PROPERTIES
        });

        final List<FunctionVariables.Entry> finalPresets = presets;
        Runnable syncPreset = new Runnable() {
            @Override public void run() {
                FunctionVariables.Entry e = finalPresets.get(Math.max(0, presetBox.getSelectedIndex()));
                nameField.setText(e.name);
                exprField.setText(e.expression);
                valPreview.setText(e.value);
            }
        };
        presetBox.setSelectedIndex(initialIdx);
        syncPreset.run();
        presetBox.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { syncPreset.run(); }
        });

        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Function preset:"), g);
        g.gridx = 1; g.weightx = 1; p.add(presetBox, g); row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Variable name:"), g);
        g.gridx = 1; g.weightx = 1; p.add(nameField, g); row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Expression:"), g);
        g.gridx = 1; g.weightx = 1; p.add(exprField, g); row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Detected / Preview value:"), g);
        g.gridx = 1; g.weightx = 1; p.add(valPreview, g); row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Value to store:"), g);
        g.gridx = 1; g.weightx = 1; p.add(modeBox, g); row++;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(new JLabel("Store in:"), g);
        g.gridx = 1; g.weightx = 1; p.add(storeBox, g);

        if (JOptionPane.showConfirmDialog(this, p, "Add Function Variable",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        String vn = nameField.getText().trim();
        if (!vn.matches("[A-Za-z_0-9][A-Za-z_0-9.\\-]*")) {
            Gui.error(this, "Invalid variable name. Use letters, digits, _ . -");
            return;
        }
        String chosenVal = modeBox.getSelectedIndex() == 1 ? valPreview.getText() : exprField.getText().trim();
        VariableStore.Var var = new VariableStore.Var(vn);
        var.values.add(chosenVal);
        List<VariableStore.Var> single = new ArrayList<VariableStore.Var>();
        single.add(var);
        storeFunctionVars((VariableStore.Store) storeBox.getSelectedItem(), single);
    }

    private void storeFunctionVars(VariableStore.Store store, List<VariableStore.Var> vars) {
        try {
            JMeterTreeNode anchor = VariableStore.anchor(null);
            String msg = VariableStore.store(store, vars, false, anchor, anchor);
            if (msg != null) {
                load();
                Gui.info(this, msg);
            }
        } catch (Exception ex) {
            Gui.error(this, "Could not save function variable: " + ex.getMessage());
        }
    }

    private void maybeShowContextMenu(MouseEvent e, final JTable tbl, final SectionTableModel m, final Section sec) {
        if (!e.isPopupTrigger()) return;
        int viewRow = tbl.rowAtPoint(e.getPoint());
        if (viewRow >= 0 && !tbl.isRowSelected(viewRow)) {
            tbl.setRowSelectionInterval(viewRow, viewRow);
        }
        final int[] sel = tbl.getSelectedRows();
        if (sel.length == 0) return;

        JPopupMenu menu = new JPopupMenu();
        JMenuItem copyExpr = new JMenuItem("Copy Expression");
        copyExpr.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent ev) { copySelectedRows(m, sel, 1); }
        });
        menu.add(copyExpr);

        JMenuItem copyVal = new JMenuItem("Copy Value / Path");
        copyVal.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent ev) { copySelectedRows(m, sel, 2); }
        });
        menu.add(copyVal);

        JMenuItem copyName = new JMenuItem("Copy Name");
        copyName.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent ev) { copySelectedRows(m, sel, 0); }
        });
        menu.add(copyName);

        if (sec == Section.FUNCTIONS) {
            menu.addSeparator();
            JMenuItem addToPlan = new JMenuItem("Add to User Defined Variables");
            addToPlan.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent ev) { addFunctionVariable(); }
            });
            menu.add(addToPlan);
        }

        final VarRow firstRow = m.rows.get(sel[0]);
        if (firstRow.node != null) {
            menu.addSeparator();
            JMenuItem goTo = new JMenuItem("Go to Element in Tree");
            goTo.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent ev) { Gui.select(firstRow.node); }
            });
            menu.add(goTo);
        }
        menu.show(tbl, e.getX(), e.getY());
    }

    private void copySelectedRows(SectionTableModel m, int[] sel, int col) {
        StringBuilder sb = new StringBuilder();
        for (int r : sel) {
            if (r < 0 || r >= m.rows.size()) continue;
            VarRow row = m.rows.get(r);
            if (sb.length() > 0) sb.append('\n');
            if (col == 0) sb.append(row.name);
            else if (col == 2) sb.append(row.value);
            else sb.append(row.expression());
        }
        if (sb.length() > 0) {
            Gui.copy(sb.toString());
            Toast.show(this, "Copied " + sel.length + (col == 2 ? " value(s)" : col == 0 ? " name(s)" : " expression(s)"));
        }
    }

    private void copyCurrentSection() {
        JTable tbl = activeTable();
        SectionTableModel m = activeModel();
        int[] sel = tbl.getSelectedRows();
        StringBuilder sb = new StringBuilder();
        if (sel.length > 0) {
            for (int r : sel) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(m.rows.get(r).expression());
            }
        } else {
            for (VarRow r : m.rows) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(r.expression());
            }
        }
        if (sb.length() == 0) {
            Gui.info(this, "No variables to copy in '" + activeSection().title + "'.");
            return;
        }
        Gui.copy(sb.toString());
        Gui.info(this, "Copied " + (sel.length > 0 ? sel.length : m.rows.size()) + " expression(s) from '" + activeSection().title + "'.");
    }

    private void exportCurrentSection() {
        Section sec = activeSection();
        SectionTableModel m = activeModel();
        if (m.rows.isEmpty()) {
            Gui.info(this, "No variables to export in '" + sec.title + "'.");
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(sec.title.toLowerCase().replaceAll("[^a-z0-9]+", "_") + ".csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try (FileWriter w = new FileWriter(fc.getSelectedFile())) {
            if (sec == Section.FUNCTIONS) {
                w.write("Name,Expression,Value\n");
                for (VarRow r : m.rows) {
                    w.write(csv(r.name) + "," + csv(r.expression()) + "," + csv(r.value) + "\n");
                }
            } else {
                w.write("Name,Expression,Value,Source,Usage\n");
                for (VarRow r : m.rows) {
                    w.write(csv(r.name) + "," + csv(r.expression()) + "," + csv(r.value) + "," + csv(r.sourceLabel) + "," + csv(r.usageText()) + "\n");
                }
            }
            Gui.info(this, "Exported " + m.rows.size() + " row(s) from '" + sec.title + "'.");
        } catch (IOException ex) {
            Gui.error(this, ex.getMessage());
        }
    }

    private void saveEdits() {
        JTable tbl = activeTable();
        if (tbl.isEditing() && tbl.getCellEditor() != null) {
            tbl.getCellEditor().stopCellEditing();
        }
        Section sec = activeSection();
        SectionTableModel m = activeModel();

        if (sec == Section.FUNCTIONS) {
            for (VarRow r : m.rows) {
                if (r.nameChanged() && !r.name.matches("[A-Za-z_0-9][A-Za-z_0-9.\\-]*")) {
                    Gui.error(this, "Invalid variable name: '" + r.name + "'. Use letters, digits, _ . -");
                    return;
                }
                if (r.expression().trim().isEmpty()) {
                    Gui.error(this, "Function expression cannot be empty for '" + r.name + "'.");
                    return;
                }
            }
            int changes = 0;
            for (VarRow r : m.rows) {
                if (!r.nameChanged() && !r.expressionChanged()) continue;
                if (r.isBuiltIn) {
                    FunctionVariables.saveOverride(r.defaultKey, r.name, r.expression());
                    changes++;
                    if (r.nameChanged()) {
                        Refactor.rename(r.origName, r.name, true, true);
                    }
                    if (r.expressionChanged() && r.customExpressionOrig != null && !r.customExpressionOrig.isEmpty()) {
                        Refactor.replaceText(r.customExpressionOrig, r.expression());
                    }
                } else if (!r.isScript) {
                    if (r.nameChanged()) changes += Refactor.rename(r.origName, r.name, true, true);
                    if (r.expressionChanged() && r.customExpressionOrig != null) {
                        changes += Refactor.replaceText(r.customExpressionOrig, r.expression());
                    }
                }
            }
            Gui.refreshAfterModel();
            editing = false;
            load();
            Gui.info(this, changes > 0 ? "Saved " + changes + " function variable change(s)." : "No changes detected.");
            return;
        }

        // Validate edited names first
        for (VarRow r : m.rows) {
            if (r.isScript || r.isBuiltIn) continue;
            if (r.nameChanged() && !r.name.matches("[A-Za-z_0-9][A-Za-z_0-9.\\-]*")) {
                Gui.error(this, "Invalid variable name: '" + r.name + "'. Use letters, digits, _ . -");
                return;
            }
        }

        int changes = 0;
        // 1. Apply renames (script + definitions + ${} references)
        Map<String, String> renamedMap = new LinkedHashMap<String, String>();
        for (VarRow r : m.rows) {
            if (r.isScript || r.isBuiltIn || !r.nameChanged()) continue;
            if (r.isProperty) {
                changes += Refactor.renameProperty(r.origName, r.name);
            } else {
                changes += Refactor.rename(r.origName, r.name, true, true);
            }
            renamedMap.put(r.origName, r.name);
        }

        // 2. Apply CSV column alignment changes (group by CSVDataSet node)
        Map<JMeterTreeNode, Map<String, Integer>> csvEdits = new LinkedHashMap<JMeterTreeNode, Map<String, Integer>>();
        for (VarRow r : m.rows) {
            if (!r.isCsv || r.node == null || !r.valueChanged()) continue;
            Integer targetCol = parseColumnNumber(r.value);
            if (targetCol == null || targetCol < 1) {
                Gui.error(this, "Invalid CSV column for '" + r.name + "': '" + r.value + "'. Use e.g. Column 1, Column 2.");
                return;
            }
            Map<String, Integer> map = csvEdits.get(r.node);
            if (map == null) csvEdits.put(r.node, map = new LinkedHashMap<String, Integer>());
            map.put(r.name, targetCol);
        }
        for (Map.Entry<JMeterTreeNode, Map<String, Integer>> en : csvEdits.entrySet()) {
            if (applyCsvAlignment(en.getKey(), en.getValue())) changes++;
        }

        // 3. Apply UDV value edits
        for (VarRow r : m.rows) {
            if (!r.isUdv || r.node == null || !r.valueChanged()) continue;
            if (updateUdvValue(r.node.getTestElement(), r.name, r.value)) changes++;
        }

        Gui.refreshAfterModel();
        editing = false;
        load();
        Gui.info(this, changes > 0 ? "Saved changes (" + changes + " update(s) applied across the script)." : "No changes detected.");
    }

    private static boolean applyCsvAlignment(JMeterTreeNode csvNode, Map<String, Integer> targetCols) {
        TestElement el = csvNode.getTestElement();
        if (el == null) return false;
        String delim = el.getPropertyAsString("delimiter", ",");
        if ("\\t".equals(delim)) delim = "\t";
        if (delim.isEmpty()) delim = ",";
        String raw = el.getPropertyAsString("variableNames");
        if (raw.isEmpty()) return false;

        List<String> current = new ArrayList<String>();
        for (String p : raw.split(Pattern.quote(delim))) current.add(p.trim());

        List<String> reordered = reorderCsvColumns(current, targetCols);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < reordered.size(); i++) {
            if (i > 0) sb.append(delim);
            sb.append(reordered.get(i));
        }
        String updated = sb.toString();
        if (updated.equals(raw)) return false;
        el.setProperty("variableNames", updated);
        return true;
    }

    /** Reorders CSV variable names according to requested 1-based column numbers (e.g. a->2 swaps a,b to b,a). */
    static List<String> reorderCsvColumns(List<String> current, Map<String, Integer> targetCols) {
        int n = current.size();
        if (n <= 1 || targetCols == null || targetCols.isEmpty()) return new ArrayList<String>(current);

        // If exactly one variable's column changed, swap it with the variable currently at that column
        if (targetCols.size() == 1) {
            Map.Entry<String, Integer> single = targetCols.entrySet().iterator().next();
            int fromIdx = current.indexOf(single.getKey());
            int toIdx = Math.max(0, Math.min(n - 1, single.getValue() - 1));
            List<String> out = new ArrayList<String>(current);
            if (fromIdx >= 0 && toIdx != fromIdx) {
                String displaced = out.get(toIdx);
                out.set(toIdx, out.get(fromIdx));
                out.set(fromIdx, displaced);
            }
            return out;
        }

        // General multi-column alignment
        String[] slots = new String[n];
        List<String> unplaced = new ArrayList<String>();
        for (String name : current) {
            Integer col = targetCols.get(name);
            if (col != null) {
                int idx = Math.max(0, Math.min(n - 1, col - 1));
                while (idx < n && slots[idx] != null) idx++;
                if (idx >= n) {
                    idx = 0;
                    while (idx < n && slots[idx] != null) idx++;
                }
                if (idx < n) slots[idx] = name;
                else unplaced.add(name);
            } else {
                unplaced.add(name);
            }
        }
        int u = 0;
        for (int i = 0; i < n && u < unplaced.size(); i++) {
            if (slots[i] == null) slots[i] = unplaced.get(u++);
        }
        List<String> out = new ArrayList<String>(n);
        for (String s : slots) if (s != null) out.add(s);
        return out;
    }

    static Integer parseColumnNumber(String text) {
        if (text == null) return null;
        Matcher m = Pattern.compile("(\\d+)").matcher(text.trim());
        if (!m.find()) return null;
        try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException ex) { return null; }
    }

    private static boolean updateUdvValue(TestElement el, String varName, String newVal) {
        if (el instanceof Arguments) {
            return setArgValue((Arguments) el, varName, newVal);
        }
        if (el instanceof TestPlan) {
            JMeterProperty p = el.getProperty("TestPlan.user_defined_variables");
            if (p != null && p.getObjectValue() instanceof Arguments) {
                return setArgValue((Arguments) p.getObjectValue(), varName, newVal);
            }
        }
        return false;
    }

    private static boolean setArgValue(Arguments args, String name, String val) {
        PropertyIterator it = args.getArguments().iterator();
        while (it.hasNext()) {
            Object o = it.next().getObjectValue();
            if (o instanceof Argument && name.equals(((Argument) o).getName())) {
                ((Argument) o).setValue(val);
                return true;
            }
        }
        return false;
    }

    private static String csv(Object o) {
        return "\"" + String.valueOf(o == null ? "" : o).replace("\"", "\"\"") + "\"";
    }

    // ----------------------------------------------------------- table model
    private final class SectionTableModel extends AbstractTableModel {
        private final Section section;
        private final String[] cols;
        final List<VarRow> rows = new ArrayList<VarRow>();

        SectionTableModel(Section section) {
            this.section = section;
            this.cols = section == Section.FUNCTIONS
                    ? new String[]{"Name", "Expression", "Value"}
                    : new String[]{"Name", "Expression", "Value", "Source", "Usage"};
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }

        @Override public boolean isCellEditable(int r, int c) {
            if (!editing || section == Section.SCRIPTS) return false;
            VarRow row = rows.get(r);
            if (row.isScript) return false;
            if (section == Section.FUNCTIONS) {
                return c == 0 || c == 1; // Name and Function Expression editable
            }
            if (row.isBuiltIn) return false;
            if (c == 0 || c == 1) return true; // Name and Expression stay in two-way sync
            if (c == 2) return row.isCsv || row.isUdv; // CSV Column N or UDV Value editable
            return false;
        }

        @Override public Object getValueAt(int r, int c) {
            VarRow row = rows.get(r);
            switch (c) {
                case 0: return row.name;
                case 1: return row.expression();
                case 2: return row.value;
                case 3: return row.sourceLabel;
                default: return row.usageText();
            }
        }

        @Override public void setValueAt(Object val, int r, int c) {
            VarRow row = rows.get(r);
            if (section == Section.FUNCTIONS) {
                if (c == 0) {
                    String clean = ParameterizeDialog.stripExpressionSyntax(val == null ? "" : val.toString());
                    if (!clean.isEmpty()) {
                        row.name = clean;
                        fireTableCellUpdated(r, 0);
                    }
                } else if (c == 1) {
                    String expr = val == null ? "" : val.toString().trim();
                    if (!expr.isEmpty()) {
                        row.customExpression = expr;
                        fireTableCellUpdated(r, 1);
                    }
                }
                return;
            }
            if (c == 0 || c == 1) {
                String clean = ParameterizeDialog.stripExpressionSyntax(val == null ? "" : val.toString());
                if (!clean.isEmpty()) {
                    row.name = clean;
                    fireTableCellUpdated(r, 0);
                    fireTableCellUpdated(r, 1);
                }
            } else if (c == 2) {
                String s = val == null ? "" : val.toString().trim();
                if (row.isCsv) {
                    Integer num = parseColumnNumber(s);
                    row.value = num != null ? "Column " + num : s;
                } else {
                    row.value = val == null ? "" : val.toString();
                }
                fireTableCellUpdated(r, 2);
            }
        }
    }
}
