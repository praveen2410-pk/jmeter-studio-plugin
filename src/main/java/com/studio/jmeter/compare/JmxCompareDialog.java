package com.studio.jmeter.compare;

import com.studio.jmeter.beautify.Beautifier;
import com.studio.jmeter.compare.JmxCompare.ChangeDetail;
import com.studio.jmeter.compare.JmxCompare.ChangeKind;
import com.studio.jmeter.compare.JmxCompare.CompareResult;
import com.studio.jmeter.compare.JmxCompare.Options;
import com.studio.jmeter.compare.JmxCompare.SamplerDiff;
import com.studio.jmeter.compare.JmxCompare.Status;
import com.studio.jmeter.compare.JmxMerger.CorrelationDictionary;
import com.studio.jmeter.compare.JmxMerger.MergeReport;
import com.studio.jmeter.compare.JmxScript.Param;
import com.studio.jmeter.compare.JmxScript.SamplerDef;
import com.studio.jmeter.ui.Gui;
import com.studio.jmeter.ui.StudioUi;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;

/**
 * Sleek Dark Liquid Glass JMX Comparison dialog:
 * frosted top card, dot summary strip, 28px sortable table with pastel status pills,
 * Thread Group / Transaction stepping, side-by-side Enhanced vs Recorded URL inspection, CSV export, and merge.
 */
public final class JmxCompareDialog extends JDialog {
    private static final String ALL_TG = "All Thread Groups";
    private static final String ALL_TX = "All Transactions";

    private static JmxCompareDialog instance;
    private static File lastDir;
    private static String lastRecordedPath = "";

    private final JRadioButton useOpenPlan = new JRadioButton("Loaded Plan", true);
    private final JRadioButton useBaselineFile = new JRadioButton("Enhanced File:", false);
    private final JTextField baselinePath = new JTextField(22);
    private final JButton browseBaseline = StudioUi.secondaryButton("Browse...");

    private final JTextField recordedPath = new JTextField(24);
    private final JButton browseRecorded = StudioUi.secondaryButton("Choose Recorded .jmx...");
    private final JLabel recordedFileSize = new JLabel("");
    private final JButton compareBtn = StudioUi.secondaryButton("Compare");
    private final JCheckBox hideMatchedChk = new JCheckBox("Hide matched (parameterized)", true);
    private final JCheckBox exportAddedOnlyChk = new JCheckBox("Export ADDED only", true);
    private final JButton exportCsvBtn = StudioUi.primaryButton("Export CSV...");

    private final JComboBox<String> tgFilter = new JComboBox<String>(new String[]{ALL_TG});
    private final JComboBox<String> txFilter = new JComboBox<String>(new String[]{ALL_TX});
    private final JButton prevTxBtn = StudioUi.secondaryButton("<");
    private final JButton nextTxBtn = StudioUi.secondaryButton(">");
    private final JComboBox<String> showFilter = new JComboBox<String>(new String[]{
            "All Statuses",
            "New APIs (ADDED)",
            "Duplicate Calls (DUPLICATE)",
            "Modified (All)",
            "Modified: Payload / Body",
            "Modified: Path / Query",
            "Modified: Headers",
            "Removed (REMOVED)"
    });
    private final JTextField searchField = new JTextField(14);

    private final JLabel dotAdded = new JLabel("0 Added");
    private final JLabel dotModified = new JLabel("0 Modified");
    private final JLabel dotDuplicate = new JLabel("0 Duplicate");
    private final JLabel dotRemoved = new JLabel("0 Removed");
    private final JLabel dotMatched = new JLabel("0 Matched");
    private final JLabel summaryLabel = new JLabel("Choose a newly recorded .jmx file and click Compare.");

    private final DefaultTableModel summaryModel = roModel(new String[]{
            "Status", "Thread Group", "Transaction", "Method", "Endpoint / Path", "Changes", "Skipped Variables (${...})"
    });
    private final JTable summaryTable = new JTable(summaryModel);

    private final DefaultTableModel detailModel = roModel(new String[]{
            "Category", "Location", "Enhanced (Baseline)", "Recorded (New)"
    });
    private final JTable detailTable = new JTable(detailModel);

    private final JLabel diffSummaryLine = new JLabel("Select a row above to compare Enhanced vs Recorded URL and payload details.");
    private final JTextArea enhancedPreview = monoArea();
    private final JTextArea recordedPreview = monoArea();

    private JmxScript lastEnhanced;
    private CompareResult lastResult;
    private boolean updatingScopeCombos;
    private final List<SamplerDiff> shownDiffs = new ArrayList<SamplerDiff>();
    private final List<ChangeDetail> shownDetails = new ArrayList<ChangeDetail>();

    public static void open() {
        if (GuiPackage.getInstance() == null) return;
        if (instance == null || !instance.isDisplayable()) instance = new JmxCompareDialog();
        instance.refreshOnOpen();
        instance.setVisible(true);
        instance.toFront();
    }

    private JmxCompareDialog() {
        super(Gui.frame(), "Studio - Smart JMX Comparison", false);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1240, 800);
        setLocationRelativeTo(Gui.frame());
        if (!lastRecordedPath.isEmpty()) {
            recordedPath.setText(lastRecordedPath);
            updateRecordedSizeLabel(new File(lastRecordedPath));
        }

        ButtonGroup bg = new ButtonGroup();
        bg.add(useOpenPlan);
        bg.add(useBaselineFile);
        useOpenPlan.setOpaque(false);
        useBaselineFile.setOpaque(false);
        hideMatchedChk.setOpaque(false);
        exportAddedOnlyChk.setOpaque(false);
        baselinePath.setEnabled(false);
        browseBaseline.setEnabled(false);

        ActionListener modeToggle = new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                boolean fileMode = useBaselineFile.isSelected();
                baselinePath.setEnabled(fileMode);
                browseBaseline.setEnabled(fileMode);
            }
        };
        useOpenPlan.addActionListener(modeToggle);
        useBaselineFile.addActionListener(modeToggle);

        browseBaseline.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { chooseJmx(baselinePath); }
        });
        browseRecorded.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                if (chooseJmx(recordedPath)) runCompare();
            }
        });
        compareBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { runCompare(); }
        });
        exportCsvBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { exportCsv(exportAddedOnlyChk.isSelected()); }
        });
        hideMatchedChk.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { applyFilter(); }
        });

        tgFilter.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                if (updatingScopeCombos) return;
                populateTransactionsForSelectedTg();
                applyFilter();
            }
        });
        txFilter.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                if (!updatingScopeCombos) applyFilter();
            }
        });
        prevTxBtn.setMargin(new Insets(4, 9, 4, 9));
        nextTxBtn.setMargin(new Insets(4, 9, 4, 9));
        prevTxBtn.setToolTipText("Previous Transaction");
        nextTxBtn.setToolTipText("Next Transaction");
        prevTxBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { stepTransaction(-1); }
        });
        nextTxBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { stepTransaction(1); }
        });

        showFilter.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { applyFilter(); }
        });
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { applyFilter(); }
            public void removeUpdate(DocumentEvent e) { applyFilter(); }
            public void changedUpdate(DocumentEvent e) { applyFilter(); }
        });

        // Frosted glass header card
        JPanel top = StudioUi.cardPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;

        // Row 0: Baseline
        g.gridx = 0; g.gridy = 0;
        top.add(new JLabel("Enhanced (Main):"), g);
        g.gridx = 1;
        top.add(useOpenPlan, g);
        g.gridx = 2;
        top.add(useBaselineFile, g);
        g.gridx = 3; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        top.add(baselinePath, g);
        g.gridx = 4; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        top.add(browseBaseline, g);

        // Row 1: Recorded file + Compare + Export CSV toolbar
        g.gridx = 0; g.gridy = 1;
        top.add(new JLabel("Recorded (.jmx):"), g);
        g.gridx = 1; g.gridwidth = 2; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        top.add(recordedPath, g);
        g.gridx = 3; g.gridwidth = 2; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        JPanel go = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        go.setOpaque(false);
        recordedFileSize.setForeground(StudioUi.mutedForeground());
        go.add(browseRecorded);
        go.add(recordedFileSize);
        go.add(compareBtn);
        go.add(hideMatchedChk);
        go.add(exportAddedOnlyChk);
        go.add(exportCsvBtn);
        top.add(go, g);

        // Row 2: Thread Group / Transaction stepping & filters
        JPanel scopeBar = new JPanel(new FlowLayout(FlowLayout.LEFT, StudioUi.GAP, 2));
        scopeBar.setOpaque(false);
        scopeBar.add(new JLabel("Thread Group:"));
        scopeBar.add(tgFilter);
        scopeBar.add(new JLabel("Transaction:"));
        scopeBar.add(txFilter);
        scopeBar.add(prevTxBtn);
        scopeBar.add(nextTxBtn);
        scopeBar.add(new JLabel("Filter:"));
        scopeBar.add(showFilter);
        scopeBar.add(new JLabel("Search:"));
        scopeBar.add(searchField);
        g.gridx = 0; g.gridy = 2; g.gridwidth = 5; g.fill = GridBagConstraints.HORIZONTAL;
        top.add(scopeBar, g);

        // Dot summary strip
        JPanel sumBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 3));
        sumBar.setOpaque(false);
        configureDot(dotAdded, StudioUi.validDotColor());
        configureDot(dotModified, StudioUi.warnDotColor());
        configureDot(dotDuplicate, StudioUi.duplicateDotColor());
        configureDot(dotRemoved, StudioUi.errorDotColor());
        configureDot(dotMatched, StudioUi.mutedForeground());
        summaryLabel.setForeground(StudioUi.mutedForeground());
        sumBar.add(dotAdded);
        sumBar.add(dotModified);
        sumBar.add(dotDuplicate);
        sumBar.add(dotRemoved);
        sumBar.add(dotMatched);
        sumBar.add(summaryLabel);

        JPanel northStack = new JPanel(new BorderLayout(0, 6));
        northStack.setOpaque(false);
        northStack.add(top, BorderLayout.CENTER);
        northStack.add(sumBar, BorderLayout.SOUTH);

        // Spacious sortable JTable
        StudioUi.styleTable(summaryTable);
        summaryTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        summaryTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        summaryTable.setAutoCreateRowSorter(true);
        summaryTable.setDefaultRenderer(Object.class, new SummaryRenderer());
        summaryTable.getColumnModel().getColumn(0).setPreferredWidth(165);
        summaryTable.getColumnModel().getColumn(1).setPreferredWidth(155);
        summaryTable.getColumnModel().getColumn(2).setPreferredWidth(205);
        summaryTable.getColumnModel().getColumn(3).setPreferredWidth(65);
        summaryTable.getColumnModel().getColumn(4).setPreferredWidth(320);
        summaryTable.getColumnModel().getColumn(5).setPreferredWidth(380);
        summaryTable.getColumnModel().getColumn(6).setPreferredWidth(220);

        summaryTable.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            @Override public void valueChanged(ListSelectionEvent e) {
                if (!e.getValueIsAdjusting()) showSelectedDetails();
            }
        });
        summaryTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int vr = summaryTable.getSelectedRow();
                if (e.getClickCount() == 2 && vr >= 0) {
                    int mr = summaryTable.convertRowIndexToModel(vr);
                    if (mr >= 0 && mr < shownDiffs.size()) {
                        SamplerDiff sd = shownDiffs.get(mr);
                        if (sd.enhanced != null && sd.enhanced.treeNode != null) Gui.select(sd.enhanced.treeNode);
                    }
                }
            }
        });

        // Detail panel
        StudioUi.styleTable(detailTable);
        detailTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        detailTable.setDefaultRenderer(Object.class, new DetailRenderer());
        detailTable.getColumnModel().getColumn(0).setPreferredWidth(185);
        detailTable.getColumnModel().getColumn(1).setPreferredWidth(220);
        detailTable.getColumnModel().getColumn(2).setPreferredWidth(420);
        detailTable.getColumnModel().getColumn(3).setPreferredWidth(420);

        JScrollPane enhScroll = StudioUi.smoothScroll(enhancedPreview);
        JScrollPane recScroll = StudioUi.smoothScroll(recordedPreview);

        JPanel leftBox = new JPanel(new BorderLayout(0, 4));
        leftBox.setOpaque(false);
        JLabel enhTitle = new JLabel("Enhanced URL (Current Test Plan)");
        enhTitle.setFont(enhTitle.getFont().deriveFont(Font.BOLD));
        leftBox.add(enhTitle, BorderLayout.NORTH);
        leftBox.add(enhScroll, BorderLayout.CENTER);

        JPanel rightBox = new JPanel(new BorderLayout(0, 4));
        rightBox.setOpaque(false);
        JLabel recTitle = new JLabel("Recorded URL (Imported .jmx)");
        recTitle.setFont(recTitle.getFont().deriveFont(Font.BOLD));
        rightBox.add(recTitle, BorderLayout.NORTH);
        rightBox.add(recScroll, BorderLayout.CENTER);

        JSplitPane sideSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftBox, rightBox);
        sideSplit.setResizeWeight(0.5);
        sideSplit.setBorder(null);
        sideSplit.setContinuousLayout(true);

        JPanel sidePanel = new JPanel(new BorderLayout(0, 6));
        sidePanel.setOpaque(false);
        sidePanel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        diffSummaryLine.setForeground(StudioUi.mutedForeground());
        sidePanel.add(diffSummaryLine, BorderLayout.NORTH);
        sidePanel.add(sideSplit, BorderLayout.CENTER);

        JTabbedPane detailTabs = new JTabbedPane();
        detailTabs.addTab("URL & Request Comparison (Side-by-Side)", sidePanel);
        detailTabs.addTab("Field & Path Changes", StudioUi.smoothScroll(detailTable));
        detailTabs.setMinimumSize(new Dimension(220, 160));

        JScrollPane summaryScroll = StudioUi.smoothScroll(summaryTable);
        summaryScroll.setMinimumSize(new Dimension(220, 160));

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, summaryScroll, detailTabs);
        split.setResizeWeight(0.55);
        split.setBorder(null);
        split.setContinuousLayout(true);

        // Bottom actions
        JPanel bottom = new JPanel(new BorderLayout(StudioUi.GAP, 0));
        bottom.setOpaque(false);
        JPanel leftBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, StudioUi.GAP, 2));
        leftBtns.setOpaque(false);
        leftBtns.add(btn("Import & Auto-Correlate Selected...", new Runnable() { public void run() { mergeSelected(false); } }));
        leftBtns.add(btn("Import All Additions...", new Runnable() { public void run() { mergeSelected(true); } }));

        JPanel rightBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, StudioUi.GAP, 2));
        rightBtns.setOpaque(false);
        rightBtns.add(btn("Copy Summary", new Runnable() { public void run() { copySummary(); } }));
        rightBtns.add(btn("Refresh", new Runnable() { public void run() { refreshOpenPlanLabel(); runCompare(); } }));
        bottom.add(leftBtns, BorderLayout.WEST);
        bottom.add(rightBtns, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout(StudioUi.GAP, StudioUi.GAP));
        root.setBorder(StudioUi.outerBorder());
        root.add(northStack, BorderLayout.NORTH);
        root.add(split, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
    }

    private static void configureDot(JLabel label, Color color) {
        label.setIcon(StudioUi.dotIcon(color, 8));
        label.setIconTextGap(5);
    }

    private void refreshOnOpen() {
        refreshOpenPlanLabel();
        if (useOpenPlan.isSelected()) {
            lastEnhanced = JmxScript.fromOpenPlan();
            populateScopeCombos();
        }
        String rec = recordedPath.getText().trim();
        if (!rec.isEmpty() && new File(rec).isFile()) {
            updateRecordedSizeLabel(new File(rec));
            runCompare();
        } else {
            lastResult = null;
            summaryModel.setRowCount(0);
            shownDiffs.clear();
            detailModel.setRowCount(0);
            shownDetails.clear();
            enhancedPreview.setText("");
            recordedPreview.setText("");
            updateDotStrip(0, 0, 0, 0, 0, 0);
            summaryLabel.setText("Choose a newly recorded .jmx file and click Compare.");
        }
    }

    private void refreshOpenPlanLabel() {
        GuiPackage gp = GuiPackage.getInstance();
        String name = (gp != null && gp.getTestPlanFile() != null)
                ? new File(gp.getTestPlanFile()).getName() : "Current Test Plan";
        useOpenPlan.setText("Loaded Plan (" + name + ")");
    }

    private boolean chooseJmx(JTextField target) {
        JFileChooser fc = new JFileChooser(lastDir != null ? lastDir : defaultDir());
        fc.setFileFilter(new FileNameExtensionFilter("JMeter Test Plan (*.jmx)", "jmx"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return false;
        File f = fc.getSelectedFile();
        lastDir = f.getParentFile();
        target.setText(f.getAbsolutePath());
        if (target == recordedPath) {
            lastRecordedPath = f.getAbsolutePath();
            updateRecordedSizeLabel(f);
        }
        return true;
    }

    private void updateRecordedSizeLabel(File f) {
        if (f != null && f.isFile()) {
            long b = f.length();
            String sz = b < 1024 ? b + " B"
                    : (b < 1024 * 1024 ? String.format(Locale.US, "%.1f KB", b / 1024.0)
                    : String.format(Locale.US, "%.2f MB", b / (1024.0 * 1024.0)));
            recordedFileSize.setText("(" + sz + ")");
        } else {
            recordedFileSize.setText("");
        }
    }

    private static File defaultDir() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp != null && gp.getTestPlanFile() != null) {
            File p = new File(gp.getTestPlanFile()).getParentFile();
            if (p != null && p.isDirectory()) return p;
        }
        return new File(System.getProperty("user.home"));
    }

    private void runCompare() {
        final String recPath = recordedPath.getText().trim();
        lastRecordedPath = recPath;
        if (recPath.isEmpty()) {
            Gui.info(this, "Choose a newly recorded .jmx file first.");
            return;
        }
        final File recFile = new File(recPath);
        if (!recFile.isFile()) {
            Gui.error(this, "Recorded .jmx file not found:\n" + recPath);
            return;
        }
        updateRecordedSizeLabel(recFile);

        final boolean openPlanMode = useOpenPlan.isSelected();
        final JmxScript openSnapshot;
        final File baseFile;
        if (openPlanMode) {
            openSnapshot = JmxScript.fromOpenPlan();
            baseFile = null;
        } else {
            openSnapshot = null;
            String base = baselinePath.getText().trim();
            baseFile = new File(base);
            if (!baseFile.isFile()) {
                Gui.error(this, "Baseline .jmx file not found:\n" + base);
                return;
            }
        }

        compareBtn.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        summaryLabel.setText("Comparing JMX scripts...");

        SwingWorker<CompareResult, Void> worker = new SwingWorker<CompareResult, Void>() {
            private JmxScript enhancedLoaded;

            @Override protected CompareResult doInBackground() throws Exception {
                enhancedLoaded = openPlanMode ? openSnapshot : JmxScript.fromFile(baseFile);
                JmxScript recorded = JmxScript.fromFile(recFile);
                Options opts = new Options();
                opts.skipCorrelated = true;
                opts.ignoreVolatileHeaders = true;
                opts.includeValueChanges = true;
                opts.ignoreDisabled = false;
                return JmxCompare.compare(enhancedLoaded, recorded, opts);
            }

            @Override protected void done() {
                compareBtn.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    lastResult = get();
                    lastEnhanced = enhancedLoaded;
                    if (openPlanMode && lastEnhanced.samplers.isEmpty()) {
                        Gui.info(JmxCompareDialog.this,
                                "No HTTP samplers found in the currently loaded JMeter plan. You can also select an Enhanced File.");
                    }
                    populateScopeCombos();
                    applyFilter();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    summaryLabel.setText("Comparison failed.");
                    Gui.error(JmxCompareDialog.this, "Failed to compare JMX scripts:\n" + cause.getMessage());
                }
            }
        };
        worker.execute();
    }

    private void populateScopeCombos() {
        updatingScopeCombos = true;
        try {
            Object prevTg = tgFilter.getSelectedItem();
            tgFilter.removeAllItems();
            tgFilter.addItem(ALL_TG);
            Set<String> tgs = new LinkedHashSet<String>();
            if (lastEnhanced != null) {
                for (SamplerDef s : lastEnhanced.samplers) tgs.add(s.threadGroup);
            } else if (lastResult != null) {
                for (SamplerDiff sd : lastResult.diffs) {
                    if (sd.enhanced != null) tgs.add(sd.enhanced.threadGroup);
                }
            }
            for (String tg : tgs) tgFilter.addItem(tg);
            if (prevTg != null && tgs.contains(prevTg.toString())) tgFilter.setSelectedItem(prevTg);
            else tgFilter.setSelectedIndex(0);

            populateTransactionsForSelectedTg();
        } finally {
            updatingScopeCombos = false;
        }
    }

    private void populateTransactionsForSelectedTg() {
        updatingScopeCombos = true;
        try {
            Object prevTx = txFilter.getSelectedItem();
            String selectedTg = tgFilter.getSelectedIndex() <= 0 ? null : String.valueOf(tgFilter.getSelectedItem());
            txFilter.removeAllItems();
            txFilter.addItem(ALL_TX);
            Set<String> txs = new LinkedHashSet<String>();
            if (lastEnhanced != null) {
                for (SamplerDef s : lastEnhanced.samplers) {
                    if (selectedTg != null && !selectedTg.equalsIgnoreCase(s.threadGroup)) continue;
                    txs.add(s.transaction);
                }
            } else if (lastResult != null) {
                for (SamplerDiff sd : lastResult.diffs) {
                    if (sd.enhanced == null) continue;
                    if (selectedTg != null && !selectedTg.equalsIgnoreCase(sd.enhanced.threadGroup)) continue;
                    txs.add(sd.enhanced.transaction);
                }
            }
            for (String tx : txs) txFilter.addItem(tx);
            if (prevTx != null && txs.contains(prevTx.toString())) txFilter.setSelectedItem(prevTx);
            else txFilter.setSelectedIndex(0);
        } finally {
            updatingScopeCombos = false;
        }
    }

    private void stepTransaction(int delta) {
        int count = txFilter.getItemCount();
        if (count <= 1) return;
        int cur = txFilter.getSelectedIndex();
        int next = cur + delta;
        if (next < 1) next = count - 1;
        if (next >= count) next = 1;
        txFilter.setSelectedIndex(next);
    }

    private void applyFilter() {
        summaryModel.setRowCount(0);
        shownDiffs.clear();
        detailModel.setRowCount(0);
        shownDetails.clear();
        enhancedPreview.setText("");
        recordedPreview.setText("");
        if (lastResult == null) return;

        String selectedTg = tgFilter.getSelectedIndex() <= 0 ? null : String.valueOf(tgFilter.getSelectedItem());
        String selectedTx = txFilter.getSelectedIndex() <= 0 ? null : String.valueOf(txFilter.getSelectedItem());
        int mode = showFilter.getSelectedIndex();
        boolean hideMatched = hideMatchedChk.isSelected();
        String q = searchField.getText().trim().toLowerCase();

        int scopeAdd = 0, scopeDup = 0, scopeMod = 0, scopeRem = 0, scopeMatch = 0, scopeSkipped = 0;

        for (SamplerDiff sd : lastResult.diffs) {
            if (!sd.matchesThreadGroup(selectedTg) || !sd.matchesTransaction(selectedTx)) continue;

            switch (sd.status) {
                case ADDED: scopeAdd++; break;
                case DUPLICATE: scopeDup++; break;
                case REMOVED: scopeRem++; break;
                case MODIFIED:
                case VALUE_CHANGED: scopeMod++; break;
                case MATCHED: scopeMatch++; break;
            }
            scopeSkipped += sd.skippedCorrelations.size();

            if (hideMatched && sd.status == Status.MATCHED && mode == 0) continue;
            if (!matchesShowMode(sd, mode)) continue;

            if (!q.isEmpty()) {
                String hay = (sd.threadGroup() + " " + sd.transaction() + " " + sd.method() + " "
                        + sd.displayPath() + " " + sd.displayName() + " " + sd.additionsSummary()).toLowerCase();
                if (!hay.contains(q)) continue;
            }
            shownDiffs.add(sd);
            summaryModel.addRow(new Object[]{
                    sd.status,
                    sd.threadGroup(),
                    sd.transaction(),
                    sd.method(),
                    sd.displayPath(),
                    sd.additionsSummary(),
                    sd.skippedSummary()
            });
        }

        updateDotStrip(scopeAdd, scopeMod, scopeDup, scopeRem, scopeMatch, scopeSkipped);

        if (!shownDiffs.isEmpty()) {
            summaryTable.setRowSelectionInterval(0, 0);
        } else {
            diffSummaryLine.setText("No matching items for the current filter.");
        }
    }

    private void updateDotStrip(int add, int mod, int dup, int rem, int match, int skipped) {
        dotAdded.setText(add + " Added");
        dotModified.setText(mod + " Modified");
        dotDuplicate.setText(dup + " Duplicate");
        dotRemoved.setText(rem + " Removed");
        dotMatched.setText(match + " Matched");
        summaryLabel.setText("•  " + shownDiffs.size() + " shown  (" + skipped + " correlated vars skipped)");
    }

    private static boolean matchesShowMode(SamplerDiff sd, int mode) {
        switch (mode) {
            case 0: return true;
            case 1: return sd.status == Status.ADDED;
            case 2: return sd.status == Status.DUPLICATE;
            case 3: return sd.status == Status.MODIFIED || sd.status == Status.VALUE_CHANGED;
            case 4: return (sd.status == Status.MODIFIED || sd.status == Status.VALUE_CHANGED) && sd.hasPayloadChanges();
            case 5: return (sd.status == Status.MODIFIED || sd.status == Status.VALUE_CHANGED) && sd.hasPathOrQueryChanges();
            case 6: return (sd.status == Status.MODIFIED || sd.status == Status.VALUE_CHANGED) && sd.hasHeaderChanges();
            case 7: return sd.status == Status.REMOVED;
            default: return true;
        }
    }

    private void showSelectedDetails() {
        detailModel.setRowCount(0);
        shownDetails.clear();
        int vr = summaryTable.getSelectedRow();
        if (vr < 0) {
            diffSummaryLine.setText("Select a row above to compare Enhanced vs Recorded URL and payload details.");
            enhancedPreview.setText("");
            recordedPreview.setText("");
            return;
        }
        int mr = summaryTable.convertRowIndexToModel(vr);
        if (mr < 0 || mr >= shownDiffs.size()) return;

        SamplerDiff sd = shownDiffs.get(mr);
        String line = "[" + sd.status.label + "]  " + sd.method() + " " + sd.displayPath();
        if (!"-".equals(sd.additionsSummary())) line += "   —   " + sd.additionsSummary();
        else if (!"-".equals(sd.skippedSummary())) line += "   —   Correlated: " + sd.skippedSummary();
        diffSummaryLine.setText(line);

        List<ChangeDetail> all = new ArrayList<ChangeDetail>();
        all.addAll(sd.additions);
        all.addAll(sd.removals);
        all.addAll(sd.valueChanges);
        all.addAll(sd.skippedCorrelations);
        for (ChangeDetail cd : all) {
            shownDetails.add(cd);
            detailModel.addRow(new Object[]{cd.kind, cd.location, cd.enhancedValue, cd.recordedValue});
        }
        enhancedPreview.setText(formatSampler(sd.enhanced));
        recordedPreview.setText(formatSampler(sd.recorded));
        enhancedPreview.setCaretPosition(0);
        recordedPreview.setCaretPosition(0);
    }

    private static String formatUrl(SamplerDef s) {
        if (s == null) return "(Not present)";
        if (s.rawPath.contains("://")) return s.rawPath;
        StringBuilder url = new StringBuilder();
        if (!s.protocol.isEmpty()) url.append(s.protocol).append("://");
        url.append(s.domain);
        if (!s.port.isEmpty()) url.append(':').append(s.port);
        if (!s.rawPath.isEmpty()) {
            if (!s.rawPath.startsWith("/") && url.length() > 0) url.append('/');
            url.append(s.rawPath);
        }
        return url.length() == 0 ? "/" : url.toString();
    }

    private static String formatSampler(SamplerDef s) {
        if (s == null) return "(Not present in this script)";
        StringBuilder b = new StringBuilder();
        b.append("URL:          ").append(s.method).append(' ').append(formatUrl(s)).append('\n');
        b.append("Thread Group: ").append(s.threadGroup).append('\n');
        b.append("Transaction:  ").append(s.transaction).append('\n');
        b.append("Sampler Name: ").append(s.name).append('\n');
        if (!s.treePath.isEmpty()) b.append("Tree Path:    ").append(s.treePath).append('\n');
        if (!s.params.isEmpty()) {
            b.append("\nParameters:\n");
            for (Param p : s.params) {
                b.append("  ").append(p.name).append(" = ").append(p.value)
                        .append(p.fromPath ? "  [path]" : "").append('\n');
            }
        }
        if (!s.headers.isEmpty()) {
            b.append("\nHeaders:\n");
            for (Map.Entry<String, String> h : s.headers.entrySet()) {
                b.append("  ").append(h.getKey()).append(": ").append(h.getValue()).append('\n');
            }
        }
        if (!s.bodyRaw.isEmpty()) {
            b.append("\nBody:\n");
            String body = s.bodyRaw;
            try {
                if (body.trim().startsWith("{") || body.trim().startsWith("[")) {
                    body = Beautifier.beautify(body, Beautifier.Language.JSON);
                }
            } catch (Exception ignore) { }
            b.append(body).append('\n');
        }
        return b.toString();
    }

    private void mergeSelected(boolean allAdditions) {
        if (lastResult == null) {
            Gui.info(this, "Run a comparison first.");
            return;
        }
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) {
            Gui.error(this, "Open a target JMeter test plan first.");
            return;
        }

        List<SamplerDiff> picks = new ArrayList<SamplerDiff>();
        if (allAdditions) {
            for (SamplerDiff sd : shownDiffs) {
                if (sd.status == Status.ADDED || (sd.status == Status.MODIFIED && !sd.additions.isEmpty())) {
                    picks.add(sd);
                }
            }
        } else {
            int[] rows = summaryTable.getSelectedRows();
            for (int vr : rows) {
                int mr = summaryTable.convertRowIndexToModel(vr);
                if (mr >= 0 && mr < shownDiffs.size()) {
                    SamplerDiff sd = shownDiffs.get(mr);
                    if (sd.status == Status.ADDED || (sd.status == Status.MODIFIED && !sd.additions.isEmpty())) {
                        picks.add(sd);
                    }
                }
            }
        }

        if (picks.isEmpty()) {
            Gui.info(this, allAdditions
                    ? "No ADDED or MODIFIED additions found in the current view."
                    : "Select one or more ADDED or MODIFIED rows first.");
            return;
        }

        int newApis = 0, modApis = 0;
        for (SamplerDiff sd : picks) {
            if (sd.status == Status.ADDED) newApis++;
            else modApis++;
        }

        List<JMeterTreeNode> containers = JmxMerger.containerTargets();
        JMeterTreeNode chosenParent = null;
        CorrelationDictionary dict = JmxMerger.CorrelationDictionary.build(lastResult, lastEnhanced);

        if (newApis > 0 && !containers.isEmpty()) {
            String[] labels = new String[containers.size()];
            int defIdx = 0;
            JMeterTreeNode cur = gp.getCurrentNode();
            for (int i = 0; i < containers.size(); i++) {
                labels[i] = Gui.path(containers.get(i));
                if (containers.get(i) == cur) defIdx = i;
            }
            JComboBox<String> targetBox = new JComboBox<String>(labels);
            targetBox.setSelectedIndex(defIdx);
            JCheckBox autoCorrelate = new JCheckBox(
                    "Auto-correlate & parameterize using " + dict.size() + " learned ${var} mappings", true);
            Object[] msg = {
                    "Import " + newApis + " new API(s) and merge " + modApis + " modified API addition(s) into the open plan.",
                    "Target container for new APIs:",
                    targetBox,
                    autoCorrelate
            };
            if (JOptionPane.showConfirmDialog(this, msg, "Import & Auto-Correlate", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
                return;
            }
            chosenParent = containers.get(targetBox.getSelectedIndex());
            if (!autoCorrelate.isSelected()) dict = JmxMerger.CorrelationDictionary.build(null, null);
        } else {
            JCheckBox autoCorrelate = new JCheckBox(
                    "Auto-correlate & parameterize using " + dict.size() + " learned ${var} mappings", true);
            Object[] msg = {
                    "Merge additions into " + modApis + " matched sampler(s) in the open plan?",
                    autoCorrelate
            };
            if (JOptionPane.showConfirmDialog(this, msg, "Merge Additions", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
                return;
            }
            if (!autoCorrelate.isSelected()) dict = JmxMerger.CorrelationDictionary.build(null, null);
        }

        try {
            MergeReport report = JmxMerger.mergeIntoOpenPlan(picks, chosenParent, dict);
            StringBuilder info = new StringBuilder(report.summary());
            if (!report.correlationsApplied.isEmpty()) {
                info.append("\n\nAuto-correlated:");
                int lim = Math.min(12, report.correlationsApplied.size());
                for (int i = 0; i < lim; i++) info.append("\n  • ").append(report.correlationsApplied.get(i));
                if (report.correlationsApplied.size() > lim) {
                    info.append("\n  ... and ").append(report.correlationsApplied.size() - lim).append(" more");
                }
            }
            if (!report.notes.isEmpty()) {
                info.append("\n\nNotes:");
                for (String n : report.notes) info.append("\n  • ").append(n);
            }
            Gui.info(this, info.toString());
            if (useOpenPlan.isSelected()) runCompare();
        } catch (Exception ex) {
            Gui.error(this, "Failed to merge into open plan:\n" + ex.getMessage());
        }
    }

    private void exportCsv(boolean additionsOnly) {
        if (lastResult == null) {
            Gui.info(this, "Run a comparison first.");
            return;
        }
        JFileChooser fc = new JFileChooser(lastDir != null ? lastDir : defaultDir());
        fc.setSelectedFile(new File(additionsOnly ? "jmx-new-additions.csv" : "jmx-full-diff.csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File out = fc.getSelectedFile();
        if (!out.getName().toLowerCase().endsWith(".csv")) out = new File(out.getParentFile(), out.getName() + ".csv");
        try {
            lastResult.exportCsv(out, additionsOnly);
            Gui.info(this, "Exported CSV to:\n" + out.getAbsolutePath());
        } catch (IOException ex) {
            Gui.error(this, "Failed to export CSV:\n" + ex.getMessage());
        }
    }

    private void copySummary() {
        if (lastResult == null) {
            Gui.info(this, "Run a comparison first.");
            return;
        }
        StringBuilder b = new StringBuilder();
        b.append("JMX Comparison: ").append(lastResult.enhancedLabel).append(" -> ").append(lastResult.recordedLabel).append('\n');
        b.append(dotAdded.getText()).append(" | ").append(dotModified.getText()).append(" | ")
                .append(dotDuplicate.getText()).append(" | ").append(dotRemoved.getText()).append(" | ")
                .append(dotMatched.getText()).append("\n\n");
        for (SamplerDiff sd : shownDiffs) {
            b.append("[").append(sd.status.name()).append("] ")
                    .append("[").append(sd.threadGroup()).append(" / ").append(sd.transaction()).append("] ")
                    .append(sd.method()).append(' ').append(sd.displayPath())
                    .append(" -> ").append(sd.additionsSummary()).append('\n');
        }
        Gui.copy(b.toString().trim());
        Gui.info(this, "Copied comparison summary to clipboard.");
    }

    // ------------------------------------------------------------- renderers & helpers
    private static final class SummaryRenderer extends DefaultTableCellRenderer {
        private final PastelBadgeRenderer badge = new PastelBadgeRenderer();

        @Override public Component getTableCellRendererComponent(JTable table, Object value,
                boolean isSelected, boolean hasFocus, int row, int column) {
            if (column == 0 && value instanceof Status) {
                Status st = (Status) value;
                return badge.configure(table, st.name(), st.label, isSelected);
            }
            Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (c instanceof JLabel) ((JLabel) c).setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
            return c;
        }
    }

    private static final class DetailRenderer extends DefaultTableCellRenderer {
        private final PastelBadgeRenderer badge = new PastelBadgeRenderer();

        @Override public Component getTableCellRendererComponent(JTable table, Object value,
                boolean isSelected, boolean hasFocus, int row, int column) {
            if (column == 0 && value instanceof ChangeKind) {
                ChangeKind k = (ChangeKind) value;
                String key = k.isAddition() ? "ADDED"
                        : (k.isRemoval() ? "REMOVED"
                        : (k == ChangeKind.DUPLICATE_API ? "DUPLICATE"
                        : (k == ChangeKind.MODIFIED_VALUE ? "VALUE_CHANGED" : "MATCHED")));
                return badge.configure(table, key, k.label, isSelected);
            }
            Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (c instanceof JLabel) ((JLabel) c).setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
            return c;
        }
    }

    private static final class PastelBadgeRenderer extends JPanel {
        private String label = "";
        private Color pillBg, pillFg, pillBorder;
        private Font boldFont;

        PastelBadgeRenderer() { setOpaque(true); }

        Component configure(JTable table, String key, String text, boolean isSelected) {
            this.label = text == null ? "" : text;
            Color[] colors = StudioUi.badgeColors(key);
            this.pillBg = colors[0];
            this.pillFg = colors[1];
            this.pillBorder = colors[2];
            setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
            Font base = table.getFont();
            this.boldFont = base != null ? base.deriveFont(Font.BOLD, Math.max(10.5f, base.getSize2D() - 0.5f)) : getFont();
            return this;
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(boldFont);
                FontMetrics fm = g2.getFontMetrics();
                int pw = Math.min(getWidth() - 12, fm.stringWidth(label) + 16);
                int ph = Math.min(getHeight() - 6, fm.getHeight() + 4);
                int px = 6;
                int py = (getHeight() - ph) / 2;

                RoundRectangle2D.Float rr = new RoundRectangle2D.Float(px, py, pw, ph, ph, ph);
                g2.setColor(pillBg);
                g2.fill(rr);
                g2.setColor(pillBorder);
                g2.draw(rr);

                g2.setColor(pillFg);
                int ty = py + (ph - fm.getHeight()) / 2 + fm.getAscent();
                g2.drawString(label, px + 8, ty);
            } finally {
                g2.dispose();
            }
        }
    }

    private static DefaultTableModel roModel(String[] cols) {
        return new DefaultTableModel(cols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
    }

    private static JTextArea monoArea() {
        JTextArea a = new JTextArea();
        a.setEditable(false);
        a.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        a.setLineWrap(false);
        a.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        return a;
    }

    private static JButton btn(String label, final Runnable r) {
        JButton b = StudioUi.secondaryButton(label);
        b.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { r.run(); }
        });
        return b;
    }
}
