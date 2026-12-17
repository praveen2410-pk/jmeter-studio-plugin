package com.studio.jmeter.pacing;

import com.studio.jmeter.pacing.DynamicPacingApplier.ApplyOptions;
import com.studio.jmeter.pacing.PacingModel.PacingMode;
import com.studio.jmeter.pacing.PacingModel.Result;
import com.studio.jmeter.pacing.ThreadGroupInspector.Snapshot;
import com.studio.jmeter.pacing.ThreadGroupInspector.TransactionSummary;
import com.studio.jmeter.pacing.ThreadGroupValidator.RunHandle;
import com.studio.jmeter.pacing.ThreadGroupValidator.SampleRow;
import com.studio.jmeter.pacing.ThreadGroupValidator.Summary;
import com.studio.jmeter.remote.RemoteHostStore;
import com.studio.jmeter.ui.Gui;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Compact, centered Little's Law Dynamic Pacing setup dialog for a selected Thread Group.
 */
public final class DynamicPacingDialog extends JDialog {
    private static final Logger log = LoggerFactory.getLogger(DynamicPacingDialog.class);

    private final JMeterTreeNode tgNode;
    private Snapshot snapshot;
    private RunHandle activeValidation;
    private Result lastResult;

    private final JLabel titleLabel = new JLabel("Dynamic Pacing Setup");
    private final JLabel subLabel = new JLabel(" ");
    private final JButton detailsBtn = new JButton("Details");

    private final JTextField usersField = new JTextField("10", 12);
    private final JTextField volumeField = new JTextField("1200", 12);
    private final JTextField durationField = new JTextField("600", 12);
    private final JTextField responseSecField = new JTextField("1.00", 7);
    private final JTextField thinkSecField = new JTextField("0.00", 12);

    private final JButton validateBtn = new JButton("Validate");
    private final JLabel validateNote = new JLabel(" ");

    private final JCheckBox jitterBox = new JCheckBox("+/- 10% Random Jitter", false);
    private final JRadioButton singleRadio = new JRadioButton("Single Machine", true);
    private final JRadioButton distributedRadio = new JRadioButton("Distributed Slaves", false);
    private final JPanel distRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    private int detectedSlaves;
    private final JCheckBox syncTgBox = new JCheckBox("Update Thread Group Users, Ramp-Up & Duration", true);
    private final JButton calculateBtn = new JButton("Calculate");

    private final JLabel tpsValueLbl = new JLabel("-");
    private final JLabel usersValueLbl = new JLabel("-");
    private final JLabel cycleValueLbl = new JLabel("-");
    private final JLabel waitValueLbl = new JLabel("-");
    private final JLabel warningBanner = new JLabel(" ");
    private final JButton minUsersBtn = new JButton("Set Min Users");

    private final JButton removeBtn = new JButton("Remove Pacing");
    private final JButton applyBtn = new JButton("Apply Pacing");
    private final JButton closeBtn = new JButton("Close");

    public static void openFor(JMeterTreeNode tgNode) {
        if (tgNode == null || !(tgNode.getTestElement() instanceof AbstractThreadGroup)) {
            Gui.error(Gui.frame(), "Select a Thread Group first.");
            return;
        }
        DynamicPacingDialog dlg = new DynamicPacingDialog(tgNode);
        dlg.setVisible(true);
    }

    private DynamicPacingDialog(JMeterTreeNode tgNode) {
        super(Gui.frame(), "Dynamic Pacing Setup", false);
        this.tgNode = tgNode;

        thinkSecField.setEditable(false);
        thinkSecField.setToolTipText("Auto-calculated from Timers / Flow Control Pauses in this Thread Group");

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(buildHeaderCard(), BorderLayout.NORTH);
        root.add(buildMainBody(), BorderLayout.CENTER);
        root.add(buildFooter(), BorderLayout.SOUTH);

        setContentPane(root);
        setResizable(false);
        pack();
        setSize(new Dimension(Math.max(500, getWidth()), getHeight()));
        setLocationRelativeTo(Gui.frame());

        wireEvents();
        inspectThreadGroup();
        prefillFromLoadedResults();
        recalculate(true);
    }

    private JPanel buildHeaderCard() {
        JPanel header = new JPanel(new BorderLayout(8, 2));
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEtchedBorder(),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));

        JPanel left = new JPanel(new GridLayout(2, 1, 0, 2));
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 13f));
        Color muted = UIManager.getColor("Label.disabledForeground");
        if (muted != null) subLabel.setForeground(muted);
        left.add(titleLabel);
        left.add(subLabel);

        header.add(left, BorderLayout.CENTER);
        header.add(detailsBtn, BorderLayout.EAST);
        return header;
    }

    private JPanel buildMainBody() {
        JPanel body = new JPanel(new BorderLayout(0, 8));

        JPanel formCard = new JPanel(new GridBagLayout());
        formCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEtchedBorder(),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));

        GridBagConstraints g = new GridBagConstraints();
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;
        g.weightx = 0.5;

        // Row 0: Users / Thread | Target Volume
        g.gridy = 0; g.gridx = 0; g.insets = new Insets(0, 0, 10, 10);
        formCard.add(fieldBlock("Users / Thread", usersField), g);
        g.gridx = 1; g.insets = new Insets(0, 10, 10, 0);
        formCard.add(fieldBlock("Target Volume", volumeField), g);

        // Row 1: Duration (seconds) | Response Time (sec - 1 iteration) + Validate
        g.gridy = 1; g.gridx = 0; g.insets = new Insets(0, 0, 10, 10);
        formCard.add(fieldBlock("Duration (seconds)", durationField), g);

        JPanel respRow = new JPanel(new BorderLayout(6, 0));
        respRow.setOpaque(false);
        respRow.add(responseSecField, BorderLayout.CENTER);
        respRow.add(validateBtn, BorderLayout.EAST);
        JPanel respWrap = fieldBlock("Response Time (sec - 1 iteration)", respRow);
        validateNote.setFont(validateNote.getFont().deriveFont(11f));
        Color muted = UIManager.getColor("Label.disabledForeground");
        if (muted != null) validateNote.setForeground(muted);
        respWrap.add(validateNote, BorderLayout.SOUTH);
        g.gridx = 1; g.insets = new Insets(0, 10, 10, 0);
        formCard.add(respWrap, g);

        // Row 2: Think Time (sec) read-only | Optional Jitter
        g.gridy = 2; g.gridx = 0; g.insets = new Insets(0, 0, 10, 10);
        formCard.add(fieldBlock("Think Time (sec) - Timer in Thread Group", thinkSecField), g);

        jitterBox.setOpaque(false);
        JPanel optWrap = new JPanel(new BorderLayout());
        optWrap.setOpaque(false);
        optWrap.add(jitterBox, BorderLayout.SOUTH);
        g.gridx = 1; g.insets = new Insets(0, 10, 10, 0);
        formCard.add(optWrap, g);

        // Row 3: Optional Distributed Slaves radio (only visible when remote_hosts has slaves)
        List<String> slaves = RemoteHostStore.configuredDistributedSlaves();
        detectedSlaves = slaves.size();
        ButtonGroup modeGrp = new ButtonGroup();
        modeGrp.add(singleRadio);
        modeGrp.add(distributedRadio);
        singleRadio.setOpaque(false);
        distributedRadio.setOpaque(false);
        distributedRadio.setText("Distributed Slaves (" + detectedSlaves + ")");
        distRow.setOpaque(false);
        distRow.add(new JLabel("Run Mode:"));
        distRow.add(singleRadio);
        distRow.add(distributedRadio);
        distRow.setVisible(detectedSlaves > 0);
        g.gridy = 3; g.gridx = 0; g.gridwidth = 2; g.insets = new Insets(0, 0, 8, 0);
        formCard.add(distRow, g);

        // Row 4: Calculate centered
        JPanel calcActions = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 2));
        calcActions.setOpaque(false);
        calcActions.add(calculateBtn);
        g.gridy = 4; g.gridx = 0; g.gridwidth = 2; g.insets = new Insets(2, 0, 0, 0);
        formCard.add(calcActions, g);

        body.add(formCard, BorderLayout.CENTER);
        body.add(buildResultCard(), BorderLayout.SOUTH);
        return body;
    }

    private JPanel buildResultCard() {
        JPanel card = new JPanel(new BorderLayout(0, 6));
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEtchedBorder(),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));

        JPanel metrics = new JPanel(new GridLayout(1, 4, 10, 0));
        metrics.add(metricBlock("TARGET TPS", tpsValueLbl));
        metrics.add(metricBlock("USERS", usersValueLbl));
        metrics.add(metricBlock("PACING CYCLE", cycleValueLbl));
        metrics.add(metricBlock("END WAIT / GAP", waitValueLbl));

        JPanel warnRow = new JPanel(new BorderLayout(8, 0));
        warningBanner.setFont(warningBanner.getFont().deriveFont(Font.BOLD, 11.5f));
        warningBanner.setForeground(new Color(180, 40, 40));
        warnRow.add(warningBanner, BorderLayout.CENTER);
        warnRow.add(minUsersBtn, BorderLayout.EAST);

        card.add(metrics, BorderLayout.CENTER);
        card.add(warnRow, BorderLayout.SOUTH);
        return card;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout(8, 6));
        footer.add(syncTgBox, BorderLayout.NORTH);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.add(removeBtn);
        btns.add(applyBtn);
        btns.add(closeBtn);
        footer.add(btns, BorderLayout.SOUTH);
        return footer;
    }

    private static JPanel fieldBlock(String title, java.awt.Component comp) {
        JPanel p = new JPanel(new BorderLayout(0, 4));
        JLabel lbl = new JLabel(title);
        lbl.setFont(lbl.getFont().deriveFont(Font.BOLD, 11f));
        p.add(lbl, BorderLayout.NORTH);
        p.add(comp, BorderLayout.CENTER);
        return p;
    }

    private static JPanel metricBlock(String label, JLabel valueLbl) {
        JPanel p = new JPanel(new GridLayout(2, 1, 0, 2));
        JLabel title = new JLabel(label);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 10f));
        Color muted = UIManager.getColor("Label.disabledForeground");
        if (muted != null) title.setForeground(muted);
        valueLbl.setFont(valueLbl.getFont().deriveFont(Font.BOLD, 13f));
        p.add(title);
        p.add(valueLbl);
        return p;
    }

    private void wireEvents() {
        DocumentListener dl = new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { recalculate(false); }
            public void removeUpdate(DocumentEvent e) { recalculate(false); }
            public void changedUpdate(DocumentEvent e) { recalculate(false); }
        };
        usersField.getDocument().addDocumentListener(dl);
        volumeField.getDocument().addDocumentListener(dl);
        durationField.getDocument().addDocumentListener(dl);
        responseSecField.getDocument().addDocumentListener(dl);

        jitterBox.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) { recalculate(false); }
        });
        ActionListener distListener = new ActionListener() {
            public void actionPerformed(ActionEvent e) { recalculate(false); }
        };
        singleRadio.addActionListener(distListener);
        distributedRadio.addActionListener(distListener);
        calculateBtn.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) { recalculate(true); }
        });
        validateBtn.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) { toggleValidation(); }
        });
        detailsBtn.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) { showDetailsDialog(); }
        });
        minUsersBtn.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) { applyMinUsers(); }
        });
        applyBtn.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) { applyPacing(); }
        });
        removeBtn.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) { removePacing(); }
        });
        closeBtn.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent e) { stopValidation(); dispose(); }
        });
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { stopValidation(); }
        });
    }

    private void inspectThreadGroup() {
        snapshot = ThreadGroupInspector.inspect(tgNode);
        titleLabel.setText("Dynamic Pacing Setup - " + snapshot.threadGroupName);
        String pacingTag = snapshot.hasExistingStudioPacing ? "  |  Pacing Active" : "";
        subLabel.setText(String.format(Locale.US, "Samplers: %d  |  Timers: %d%s",
                snapshot.enabledSamplers, snapshot.timers.size(), pacingTag));

        usersField.setText(String.valueOf(snapshot.threads));
        if (snapshot.durationSec > 0) durationField.setText(String.valueOf(snapshot.durationSec));
        thinkSecField.setText(fmtSec(snapshot.totalThinkTimeMs / 1000.0));
        removeBtn.setEnabled(snapshot.hasExistingStudioPacing);
    }

    private void prefillFromLoadedResults() {
        Summary loaded = ThreadGroupValidator.collectLoadedResultsFallback(tgNode);
        if (!loaded.rows.isEmpty()) {
            responseSecField.setText(fmtSec(loaded.totalResponseTimeMs / 1000.0));
            validateNote.setText(loaded.samplerCount + " from results");
        }
    }

    private void toggleValidation() {
        if (activeValidation != null) {
            stopValidation();
            return;
        }
        validateBtn.setText("Stop");
        applyBtn.setEnabled(false);
        validateNote.setText("Running Validate...");

        try {
            activeValidation = ThreadGroupValidator.startValidation(tgNode, new ThreadGroupValidator.Callback() {
                @Override public void onSample(SampleRow row, long runningTotalMs) {
                    responseSecField.setText(fmtSec(runningTotalMs / 1000.0));
                    validateNote.setText(fmtSec(runningTotalMs / 1000.0) + " s...");
                    recalculate(false);
                }

                @Override public void onComplete(Summary summary) {
                    activeValidation = null;
                    validateBtn.setText("Validate");
                    applyBtn.setEnabled(true);
                    if (summary.samplerCount > 0) {
                        responseSecField.setText(fmtSec(summary.totalResponseTimeMs / 1000.0));
                        validateNote.setText(summary.samplerCount + " OK"
                                + (summary.errorCount > 0 ? " (" + summary.errorCount + " err)" : ""));
                    } else {
                        validateNote.setText(summary.stopped ? "Stopped" : "0 samplers");
                    }
                    recalculate(true);
                }
            });
        } catch (Exception ex) {
            activeValidation = null;
            validateBtn.setText("Validate");
            applyBtn.setEnabled(true);
            validateNote.setText("Failed");
            Gui.error(this, "Could not run validation: " + ex.getMessage());
        }
    }

    private void stopValidation() {
        if (activeValidation != null) activeValidation.stop();
    }

    private boolean isDistributedActive() {
        return detectedSlaves > 0 && distributedRadio.isSelected();
    }

    private void recalculate(boolean logSummary) {
        int rawUsers = parseInt(usersField.getText(), 0);
        double volume = parseDouble(volumeField.getText(), 0.0);
        double durSec = parseDouble(durationField.getText(), 0.0);
        double respSec = parseDouble(responseSecField.getText(), 0.0);
        double thinkSec = parseDouble(thinkSecField.getText(), 0.0);
        double jitter = jitterBox.isSelected() ? 10.0 : 0.0;
        int samplers = snapshot != null ? snapshot.enabledSamplers : 1;

        int slaves = isDistributedActive() ? detectedSlaves : 1;
        int perSlaveUsers = rawUsers <= 0 ? 0 : Math.max(1, (int) Math.ceil((double) rawUsers / slaves));
        double perSlaveVolume = volume / slaves;

        lastResult = PacingModel.calculateFromVolume(perSlaveUsers, perSlaveVolume, durSec, respSec, thinkSec, samplers, jitter);

        if (lastResult.targetCycleMs > 0) {
            double totalTps = lastResult.iterationsPerSec * slaves;
            tpsValueLbl.setText(String.format(Locale.US, "%.2f / sec", totalTps));
            if (slaves > 1) {
                int shownPerSlave = perSlaveUsers <= 0 ? lastResult.minRequiredThreads : perSlaveUsers;
                usersValueLbl.setText(shownPerSlave + " / slave (" + (shownPerSlave * slaves) + " total)");
            } else {
                usersValueLbl.setText(rawUsers <= 0
                        ? lastResult.minRequiredThreads + " (Auto)"
                        : String.valueOf(rawUsers));
            }
            cycleValueLbl.setText(fmtSec(lastResult.targetCycleMs / 1000.0) + " s");
            waitValueLbl.setText(lastResult.jitterMinCycleMs < lastResult.jitterMaxCycleMs
                    ? fmtSec(lastResult.pacingGapMs / 1000.0) + " s (±10%)"
                    : fmtSec(lastResult.pacingGapMs / 1000.0) + " s");
            if (logSummary) {
                log.info("[Studio Dynamic Pacing] {} (slaves={}) -> {}", tgNode.getName(), slaves, lastResult.summaryStatus);
            }
        } else {
            tpsValueLbl.setText("-");
            usersValueLbl.setText("-");
            cycleValueLbl.setText("-");
            waitValueLbl.setText("-");
        }

        boolean showWarn = rawUsers > 0 && lastResult.targetCycleMs > 0 && !lastResult.feasible;
        warningBanner.setText(showWarn ? lastResult.summaryStatus : " ");
        warningBanner.setVisible(showWarn);
        minUsersBtn.setVisible(showWarn && lastResult.minRequiredThreads > 0);
        if (minUsersBtn.isVisible()) {
            minUsersBtn.setText("Set " + (lastResult.minRequiredThreads * slaves) + " Users");
        }
    }

    private void applyMinUsers() {
        if (lastResult == null || lastResult.minRequiredThreads <= 0) return;
        int slaves = isDistributedActive() ? detectedSlaves : 1;
        usersField.setText(String.valueOf(lastResult.minRequiredThreads * slaves));
        recalculate(true);
    }

    private void applyPacing() {
        recalculate(true);
        if (lastResult == null || lastResult.targetCycleMs <= 0) {
            Gui.error(this, "Enter valid Target Volume and Duration (seconds).");
            return;
        }
        int slaves = isDistributedActive() ? detectedSlaves : 1;
        int rawUsers = parseInt(usersField.getText(), 0);
        int perSlaveUsers = rawUsers <= 0
                ? lastResult.minRequiredThreads
                : Math.max(1, (int) Math.ceil((double) rawUsers / slaves));
        long durSec = Math.max(0L, Math.round(parseDouble(durationField.getText(), 0.0)));
        int rampUp = lastResult.suggestedRampUpSec;

        try {
            String desc = DynamicPacingApplier.apply(tgNode, lastResult,
                    new ApplyOptions(PacingMode.DYNAMIC_FLOW_CONTROL, perSlaveUsers, rampUp, durSec, syncTgBox.isSelected()));
            if (rawUsers <= 0) usersField.setText(String.valueOf(perSlaveUsers * slaves));
            log.info("[Studio Dynamic Pacing] Applied to '{}' (slaves={}): {}", tgNode.getName(), slaves, desc);
            inspectThreadGroup();
            recalculate(false);
            String extra = slaves > 1
                    ? String.format("\nDistributed across %d slaves: %d thread(s) per slave (%d total).",
                            slaves, perSlaveUsers, perSlaveUsers * slaves)
                    : "";
            Gui.info(this, "Applied to '" + tgNode.getName() + "':\n" + desc + extra);
        } catch (Exception ex) {
            Gui.error(this, "Failed to apply pacing: " + ex.getMessage());
        }
    }

    private void removePacing() {
        int removed = DynamicPacingApplier.removeStudioPacing(tgNode);
        inspectThreadGroup();
        recalculate(false);
        Gui.info(this, removed > 0
                ? "Removed " + removed + " Studio Pacing element(s) from '" + tgNode.getName() + "'."
                : "No Studio Pacing elements found.");
    }

    private void showDetailsDialog() {
        JDialog d = new JDialog(this, "Thread Group Transactions - " + tgNode.getName(), true);
        d.setSize(520, 340);
        d.setLocationRelativeTo(this);

        DefaultTableModel tm = new DefaultTableModel(
                new String[]{"Transaction Name", "Samplers Count", "Timers / Wait (ms)"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        if (snapshot != null) {
            for (TransactionSummary tx : snapshot.transactions) {
                tm.addRow(new Object[]{tx.name, tx.samplerCount, tx.timerDelayMs});
            }
        }
        JTable txTable = new JTable(tm);
        txTable.setRowHeight(24);
        txTable.getColumnModel().getColumn(0).setPreferredWidth(250);
        txTable.getColumnModel().getColumn(1).setPreferredWidth(110);
        txTable.getColumnModel().getColumn(2).setPreferredWidth(130);

        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        panel.add(new JScrollPane(txTable), BorderLayout.CENTER);
        d.setContentPane(panel);
        d.setVisible(true);
    }

    private static String fmtSec(double sec) {
        return String.format(Locale.US, "%.2f", Math.max(0.0, sec));
    }

    private static double parseDouble(String s, double def) {
        try { return Double.parseDouble(s.trim()); } catch (Exception ex) { return def; }
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception ex) { return def; }
    }
}
