package com.studio.jmeter.git;

import com.studio.jmeter.git.GitService.CmdResult;
import com.studio.jmeter.git.GitService.CommitEntry;
import com.studio.jmeter.git.JmxBackupStore.Snapshot;
import com.studio.jmeter.ui.Gui;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableModel;
import org.apache.jmeter.gui.GuiPackage;

/**
 * Clean single-view Studio > Git & JMX Backup dialog.
 * - Setup panel collapsed by default.
 * - Daily actions: Commit & Push (↑) and Pull (↓).
 * - Styled File / Branch / Remote / Status pills.
 * - Optional collapsible CLI below JMX History for manual commands in the script/backup folder.
 */
public final class GitBackupDialog extends JDialog {
    private static GitBackupDialog instance;

    private final BackupSettings settings = new BackupSettings();
    private final JmxBackupStore localStore = new JmxBackupStore();

    // Styled header pills
    private final JLabel filePill = new JLabel();
    private final JLabel branchPill = new JLabel();
    private final JLabel remotePill = new JLabel();
    private final JLabel statusPrefixLabel = new JLabel("Last auto-backup: ");
    private final JLabel statusBadge = new JLabel("Ready");

    private final JButton btnToggleSetup = new JButton("Setup \u25BC");
    private final JPanel setupPanel = new JPanel(new GridBagLayout());

    // Setup fields
    private final JTextField remoteField = new JTextField(26);
    private final JComboBox<String> branchBox = new JComboBox<String>();
    private final JTextField userField = new JTextField(14);
    private final JPasswordField tokenField = new JPasswordField(14);
    private final JCheckBox chkAutoSave = new JCheckBox("Auto-backup & sync on Save");
    private final JCheckBox chkAutoRun = new JCheckBox("Auto-commit & push on Run");

    private final JButton btnInitRepo = new JButton("Init Repo");
    private final JButton btnSaveRemote = new JButton("Save Remote");
    private final JButton btnSwitchBranch = new JButton("Switch");
    private final JButton btnNewBranch = new JButton("New Branch");

    // Daily action bar
    private final JTextField commitMsgField = new JTextField(26);
    private final JButton btnCommitPush = new JButton("\u2191 Commit & Push");
    private final JButton btnPull = new JButton("\u2193 Pull");
    private final JButton btnRestore = new JButton("Restore Selected");
    private final JComboBox<String> historyMode = new JComboBox<String>(
            new String[]{"Git History (JMX)", "Local Backups (Offline)"});

    private final DefaultTableModel historyModel = new DefaultTableModel(
            new Object[]{"Version / Time", "Source / Trigger", "Author / Size", "Details"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable historyTable = new JTable(historyModel);

    // Collapsible CLI below JMX History
    private final JButton btnToggleCli = new JButton(">_ CLI \u25BC");
    private final JPanel cliPanel = new JPanel(new BorderLayout(4, 4));
    private final JTextField cliInput = new JTextField(32);
    private final JTextArea cliOutput = new JTextArea(6, 60);

    private List<CommitEntry> currentCommits = Collections.emptyList();
    private List<Snapshot> currentSnapshots = Collections.emptyList();
    private boolean setupExpanded = false;
    private boolean cliExpanded = false;

    public static void open() {
        if (instance != null && instance.isDisplayable()) {
            instance.refreshAll();
            instance.toFront();
            instance.requestFocus();
            return;
        }
        instance = new GitBackupDialog();
        instance.setVisible(true);
    }

    private GitBackupDialog() {
        super(Gui.frame(), "Studio - Git & JMX Backup", false);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(820, 480));

        loadSettingsIntoUi();
        buildUi();
        setSetupExpanded(false);
        setCliExpanded(false);
        pack();
        setLocationRelativeTo(Gui.frame());
        refreshAll();
    }

    private void loadSettingsIntoUi() {
        chkAutoSave.setSelected(settings.isAutoOnSave());
        chkAutoRun.setSelected(settings.isAutoOnRun());
        userField.setText(settings.getGitUsername());
        tokenField.setText(settings.getGitToken());
    }

    private void saveSettingsFromUi() {
        settings.setAutoOnSave(chkAutoSave.isSelected());
        settings.setAutoOnRun(chkAutoRun.isSelected());
        settings.setGitUsername(userField.getText());
        settings.setGitToken(new String(tokenField.getPassword()));
    }

    private GitService git() {
        return new GitService(
                settings.getGitExecutable(),
                settings.getGitUsername(),
                settings.getGitToken());
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        // Top styled header
        JPanel header = new JPanel(new BorderLayout(8, 4));
        JPanel pillsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        Font pillFont = filePill.getFont().deriveFont(Font.BOLD, 12f);
        filePill.setFont(pillFont);
        branchPill.setFont(pillFont);
        remotePill.setFont(pillFont);
        filePill.setOpaque(true);
        branchPill.setOpaque(true);
        remotePill.setOpaque(true);
        filePill.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        branchPill.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        remotePill.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));

        pillsRow.add(filePill);
        pillsRow.add(branchPill);
        pillsRow.add(remotePill);
        header.add(pillsRow, BorderLayout.CENTER);
        header.add(btnToggleSetup, BorderLayout.EAST);

        JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        statusPrefixLabel.setFont(statusPrefixLabel.getFont().deriveFont(Font.PLAIN, 12f));
        statusBadge.setFont(statusBadge.getFont().deriveFont(Font.BOLD, 12f));
        statusBadge.setOpaque(true);
        statusBadge.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
        statusRow.add(statusPrefixLabel);
        statusRow.add(statusBadge);
        header.add(statusRow, BorderLayout.SOUTH);

        buildSetupPanel();

        JPanel north = new JPanel(new BorderLayout(6, 6));
        north.add(header, BorderLayout.NORTH);
        north.add(setupPanel, BorderLayout.CENTER);
        root.add(north, BorderLayout.NORTH);

        // Main Action Bar + History Table + Collapsible CLI
        JPanel mainPanel = new JPanel(new BorderLayout(6, 6));
        JPanel actionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        commitMsgField.setText("chore(jmx): update test plan");
        btnCommitPush.setFont(btnCommitPush.getFont().deriveFont(Font.BOLD));
        btnPull.setFont(btnPull.getFont().deriveFont(Font.BOLD));
        actionBar.add(new JLabel("Message:"));
        actionBar.add(commitMsgField);
        actionBar.add(btnCommitPush);
        actionBar.add(btnPull);
        mainPanel.add(actionBar, BorderLayout.NORTH);

        historyTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyTable.setRowHeight(24);
        JScrollPane scroll = new JScrollPane(historyTable);
        scroll.setPreferredSize(new Dimension(780, 230));
        scroll.setBorder(BorderFactory.createTitledBorder("JMX Backup History"));
        mainPanel.add(scroll, BorderLayout.CENTER);

        buildCliPanel();

        JPanel southContainer = new JPanel(new BorderLayout(4, 6));
        JPanel footer = new JPanel(new BorderLayout());
        JPanel leftFoot = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        leftFoot.add(new JLabel("View:"));
        leftFoot.add(historyMode);
        JButton btnOpenFolder = new JButton("Open Backup Folder");
        leftFoot.add(btnOpenFolder);
        leftFoot.add(btnToggleCli);

        JPanel rightFoot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        JButton btnRefresh = new JButton("Refresh");
        rightFoot.add(btnRestore);
        rightFoot.add(btnRefresh);

        footer.add(leftFoot, BorderLayout.WEST);
        footer.add(rightFoot, BorderLayout.EAST);
        southContainer.add(footer, BorderLayout.NORTH);
        southContainer.add(cliPanel, BorderLayout.CENTER);

        mainPanel.add(southContainer, BorderLayout.SOUTH);
        root.add(mainPanel, BorderLayout.CENTER);
        setContentPane(root);

        // Listeners
        btnToggleSetup.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { setSetupExpanded(!setupExpanded); }
        });
        btnToggleCli.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { setCliExpanded(!cliExpanded); }
        });
        btnInitRepo.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { onInitRepo(); }
        });
        btnSaveRemote.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { onSaveRemote(); }
        });
        btnSwitchBranch.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { onSwitchBranch(); }
        });
        btnNewBranch.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { onNewBranch(); }
        });
        btnCommitPush.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { onCommitAndPush(); }
        });
        btnPull.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { onPull(); }
        });
        btnRestore.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { onRestore(); }
        });
        btnOpenFolder.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { onOpenBackupFolder(); }
        });
        btnRefresh.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { refreshAll(); }
        });
        historyMode.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { refreshHistoryTable(); }
        });
    }

    private void buildSetupPanel() {
        setupPanel.setBorder(BorderFactory.createTitledBorder("One-Time Setup (JMX Only)"));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(3, 6, 3, 6);
        gc.anchor = GridBagConstraints.WEST;

        // Row 0: Remote URL
        gc.gridx = 0; gc.gridy = 0;
        setupPanel.add(new JLabel("Repo URL:"), gc);
        gc.gridx = 1; gc.gridwidth = 2; gc.fill = GridBagConstraints.HORIZONTAL; gc.weightx = 1.0;
        setupPanel.add(remoteField, gc);
        gc.gridx = 3; gc.gridwidth = 1; gc.fill = GridBagConstraints.NONE; gc.weightx = 0;
        JPanel repoBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        repoBtns.add(btnInitRepo);
        repoBtns.add(btnSaveRemote);
        setupPanel.add(repoBtns, gc);

        // Row 1: Branch
        gc.gridx = 0; gc.gridy = 1;
        setupPanel.add(new JLabel("Branch:"), gc);
        gc.gridx = 1; gc.fill = GridBagConstraints.HORIZONTAL;
        setupPanel.add(branchBox, gc);
        gc.gridx = 2; gc.gridwidth = 2; gc.fill = GridBagConstraints.NONE;
        JPanel brBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        brBtns.add(btnSwitchBranch);
        brBtns.add(btnNewBranch);
        setupPanel.add(brBtns, gc);

        // Row 2: Credentials
        gc.gridx = 0; gc.gridy = 2; gc.gridwidth = 1;
        setupPanel.add(new JLabel("Username:"), gc);
        gc.gridx = 1; gc.fill = GridBagConstraints.HORIZONTAL;
        setupPanel.add(userField, gc);
        gc.gridx = 2; gc.fill = GridBagConstraints.NONE;
        setupPanel.add(new JLabel("Token / App Password:"), gc);
        gc.gridx = 3; gc.fill = GridBagConstraints.HORIZONTAL;
        setupPanel.add(tokenField, gc);

        // Row 3: Automation + Save Setup
        gc.gridx = 0; gc.gridy = 3; gc.gridwidth = 3; gc.fill = GridBagConstraints.NONE;
        JPanel autoRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        autoRow.add(chkAutoSave);
        autoRow.add(chkAutoRun);
        setupPanel.add(autoRow, gc);

        gc.gridx = 3; gc.gridwidth = 1; gc.anchor = GridBagConstraints.EAST;
        JButton btnSaveSetup = new JButton("Save Setup");
        btnSaveSetup.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                saveSettingsFromUi();
                refreshAll();
                setStatus("Setup saved (token encrypted locally)", false);
            }
        });
        setupPanel.add(btnSaveSetup, gc);
    }

    private void buildCliPanel() {
        cliPanel.setBorder(BorderFactory.createTitledBorder("Manual Command Runner (runs in script/backup folder)"));
        JPanel cmdRow = new JPanel(new BorderLayout(6, 0));
        cmdRow.add(new JLabel("Command:"), BorderLayout.WEST);
        cmdRow.add(cliInput, BorderLayout.CENTER);
        JButton btnRunCli = new JButton("Run");
        cmdRow.add(btnRunCli, BorderLayout.EAST);

        cliOutput.setEditable(false);
        cliOutput.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        cliPanel.add(cmdRow, BorderLayout.NORTH);
        cliPanel.add(new JScrollPane(cliOutput), BorderLayout.CENTER);

        ActionListener runAction = new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { onRunManualCommand(); }
        };
        btnRunCli.addActionListener(runAction);
        cliInput.addActionListener(runAction);
    }

    private void setSetupExpanded(boolean expanded) {
        setupExpanded = expanded;
        setupPanel.setVisible(expanded);
        btnToggleSetup.setText(expanded ? "Setup \u25B2" : "Setup \u25BC");
        pack();
    }

    private void setCliExpanded(boolean expanded) {
        cliExpanded = expanded;
        cliPanel.setVisible(expanded);
        btnToggleCli.setText(expanded ? ">_ CLI \u25B2" : ">_ CLI \u25BC");
        pack();
    }

    private boolean isDarkTheme() {
        Color bg = UIManager.getColor("Panel.background");
        if (bg == null) return false;
        int luma = (int) (0.299 * bg.getRed() + 0.587 * bg.getGreen() + 0.114 * bg.getBlue());
        return luma < 128;
    }

    private void stylePill(JLabel label, String text, Color lightBg, Color lightFg, Color darkBg, Color darkFg) {
        boolean dark = isDarkTheme();
        label.setText(text);
        label.setBackground(dark ? darkBg : lightBg);
        label.setForeground(dark ? darkFg : lightFg);
    }

    private void setStatus(String text, boolean isError) {
        String msg = (text == null || text.trim().isEmpty()) ? "Ready" : text.trim();
        String lower = msg.toLowerCase(Locale.ROOT);
        boolean error = isError || lower.contains("fail") || lower.contains("error") || lower.contains("conflict");
        boolean busy = lower.endsWith("...");

        if (error) {
            stylePill(statusBadge, msg,
                    new Color(253, 232, 232), new Color(180, 35, 24),
                    new Color(95, 32, 32), new Color(255, 138, 128));
        } else if (busy) {
            stylePill(statusBadge, msg,
                    new Color(254, 243, 199), new Color(146, 64, 14),
                    new Color(88, 66, 20), new Color(253, 224, 71));
        } else {
            stylePill(statusBadge, msg,
                    new Color(220, 252, 231), new Color(21, 128, 61),
                    new Color(22, 78, 45), new Color(134, 239, 172));
        }
    }

    private File activeJmxFile() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTestPlanFile() == null) return null;
        return new File(gp.getTestPlanFile());
    }

    private void refreshAll() {
        saveSettingsFromUi();
        File jmx = activeJmxFile();
        String jmxName = (jmx != null && JmxBackupStore.isJmxFile(jmx)) ? jmx.getName() : "(unsaved)";
        stylePill(filePill, "File: " + jmxName,
                new Color(226, 232, 240), new Color(30, 41, 59),
                new Color(51, 65, 85), new Color(241, 245, 249));

        setStatus(JmxAutoBackupHook.getLastStatus(), false);

        GitService gs = git();
        boolean gitInstalled = gs.checkGitInstalled().ok;
        File root = (gitInstalled && jmx != null) ? gs.findRepoRoot(jmx) : null;

        if (!gitInstalled) {
            stylePill(branchPill, "Branch: Offline",
                    new Color(241, 245, 249), new Color(100, 116, 139),
                    new Color(51, 65, 85), new Color(148, 163, 184));
            stylePill(remotePill, "Local Backups Only",
                    new Color(254, 243, 199), new Color(146, 64, 14),
                    new Color(88, 66, 20), new Color(253, 224, 71));
            setGitControlsEnabled(false, false, false);
            historyMode.setSelectedIndex(1);
            historyMode.setEnabled(false);
            refreshHistoryTable();
            return;
        }

        historyMode.setEnabled(true);
        if (root == null) {
            stylePill(branchPill, "Branch: None",
                    new Color(241, 245, 249), new Color(100, 116, 139),
                    new Color(51, 65, 85), new Color(148, 163, 184));
            stylePill(remotePill, "Not a Git Repo",
                    new Color(254, 243, 199), new Color(146, 64, 14),
                    new Color(88, 66, 20), new Color(253, 224, 71));
            setGitControlsEnabled(jmx != null, false, false);
            branchBox.removeAllItems();
            remoteField.setText("");
            refreshHistoryTable();
            return;
        }

        String branch = gs.currentBranch(root);
        String origin = gs.originUrl(root);
        remoteField.setText(origin);
        branchBox.removeAllItems();
        for (String b : gs.listBranches(root)) branchBox.addItem(b);
        if (!branch.isEmpty()) branchBox.setSelectedItem(branch);

        stylePill(branchPill, "Branch: " + (branch.isEmpty() ? "(new)" : branch),
                new Color(219, 234, 254), new Color(29, 78, 216),
                new Color(30, 58, 138), new Color(147, 197, 253));

        if (origin.isEmpty()) {
            stylePill(remotePill, "Local Git Repo",
                    new Color(254, 243, 199), new Color(146, 64, 14),
                    new Color(88, 66, 20), new Color(253, 224, 71));
        } else {
            stylePill(remotePill, "Remote Connected",
                    new Color(220, 252, 231), new Color(21, 128, 61),
                    new Color(22, 78, 45), new Color(134, 239, 172));
        }

        setGitControlsEnabled(false, true, !origin.isEmpty());
        refreshHistoryTable();
    }

    private void setGitControlsEnabled(boolean canInit, boolean inRepo, boolean hasRemote) {
        btnInitRepo.setEnabled(canInit);
        btnSaveRemote.setEnabled(inRepo);
        branchBox.setEnabled(inRepo);
        btnSwitchBranch.setEnabled(inRepo);
        btnNewBranch.setEnabled(inRepo);
        btnCommitPush.setEnabled(inRepo);
        btnPull.setEnabled(inRepo && hasRemote);
    }

    private void refreshHistoryTable() {
        historyModel.setRowCount(0);
        File jmx = activeJmxFile();
        if (jmx == null || !JmxBackupStore.isJmxFile(jmx)) return;

        boolean showGit = historyMode.getSelectedIndex() == 0 && historyMode.isEnabled();
        if (showGit) {
            GitService gs = git();
            File root = gs.findRepoRoot(jmx);
            currentCommits = root != null ? gs.jmxHistory(root, jmx, 30) : Collections.<CommitEntry>emptyList();
            for (CommitEntry c : currentCommits) {
                historyModel.addRow(new Object[]{c.shortHash, c.date, c.author, c.message});
            }
        } else {
            currentSnapshots = localStore.listSnapshots(jmx);
            for (Snapshot s : currentSnapshots) {
                historyModel.addRow(new Object[]{
                        s.timestamp, s.trigger,
                        (s.sizeBytes < 1024 ? s.sizeBytes + " B" : (s.sizeBytes / 1024) + " KB"),
                        s.file.getName()
                });
            }
        }
    }

    private void onInitRepo() {
        File jmx = activeJmxFile();
        if (jmx == null || jmx.getParentFile() == null) {
            Gui.error(this, "Save your Test Plan as a .jmx file first.");
            return;
        }
        CmdResult r = git().initRepo(jmx.getParentFile());
        setStatus(r.ok ? "Git repository initialized" : r.output, !r.ok);
        if (!r.ok) Gui.error(this, r.output);
        refreshAll();
    }

    private void onSaveRemote() {
        File root = git().findRepoRoot(activeJmxFile());
        if (root == null) return;
        String url = remoteField.getText().trim();
        if (url.contains("@") && url.startsWith("http") && url.indexOf(':') < url.indexOf('@')) {
            Gui.error(this, "Do not put passwords inside the URL. Enter username & token in the fields below.");
            return;
        }
        CmdResult r = git().setOriginRemote(root, url);
        setStatus(r.ok ? "Remote origin saved" : r.output, !r.ok);
        if (!r.ok) Gui.error(this, r.output);
        refreshAll();
    }

    private void onSwitchBranch() {
        File root = git().findRepoRoot(activeJmxFile());
        Object sel = branchBox.getSelectedItem();
        if (root == null || sel == null) return;
        CmdResult r = git().checkoutBranch(root, sel.toString());
        setStatus(r.ok ? "Switched to " + sel : r.output, !r.ok);
        if (!r.ok) Gui.error(this, r.output);
        refreshAll();
    }

    private void onNewBranch() {
        File root = git().findRepoRoot(activeJmxFile());
        if (root == null) return;
        String name = JOptionPane.showInputDialog(this, "New branch name (e.g. feat/login-test):");
        if (name == null || name.trim().isEmpty()) return;
        CmdResult r = git().createAndCheckoutBranch(root, name.trim());
        setStatus(r.ok ? "Switched to " + name.trim() : r.output, !r.ok);
        if (!r.ok) Gui.error(this, r.output);
        refreshAll();
    }

    private void onCommitAndPush() {
        final String msg = commitMsgField.getText();
        runGitAsync("Committing & pushing JMX...", new GitTask() {
            @Override public CmdResult exec(GitService gs, File root, File jmx) {
                CmdResult c = gs.stageAndCommitJmx(root, jmx, msg);
                if (!c.ok) return c;
                String origin = gs.originUrl(root);
                if (origin.isEmpty()) return c;
                CmdResult p = gs.push(root);
                return new CmdResult(p.ok, p.exitCode,
                        p.ok ? (c.changed ? "Committed & pushed JMX" : "Pushed to remote") : p.output, c.changed);
            }
        });
    }

    private void onPull() {
        runGitAsync("Pulling latest JMX...", new GitTask() {
            @Override public CmdResult exec(GitService gs, File root, File jmx) {
                return gs.pull(root, jmx);
            }
        });
    }

    private void onRestore() {
        int row = historyTable.getSelectedRow();
        if (row < 0) {
            Gui.info(this, "Select a version from the history table to restore.");
            return;
        }
        final File jmx = activeJmxFile();
        if (jmx == null) return;

        boolean isGit = historyMode.getSelectedIndex() == 0 && historyMode.isEnabled();
        if (isGit) {
            if (row >= currentCommits.size()) return;
            final CommitEntry c = currentCommits.get(row);
            int ok = JOptionPane.showConfirmDialog(this,
                    "Restore " + jmx.getName() + " from commit " + c.shortHash + "?\n(Re-open the .jmx in JMeter afterward.)",
                    "Confirm Restore", JOptionPane.YES_NO_OPTION);
            if (ok != JOptionPane.YES_OPTION) return;
            runGitAsync("Restoring " + c.shortHash + "...", new GitTask() {
                @Override public CmdResult exec(GitService gs, File root, File f) {
                    return gs.restoreJmxAtCommit(root, f, c.hash);
                }
            });
        } else {
            if (row >= currentSnapshots.size()) return;
            Snapshot s = currentSnapshots.get(row);
            int ok = JOptionPane.showConfirmDialog(this,
                    "Restore " + jmx.getName() + " from " + s.file.getName() + "?\n(Re-open the .jmx in JMeter afterward.)",
                    "Confirm Restore", JOptionPane.YES_NO_OPTION);
            if (ok != JOptionPane.YES_OPTION) return;
            try {
                localStore.restoreSnapshot(s.file, jmx);
                setStatus("Restored " + s.file.getName(), false);
            } catch (Exception ex) {
                setStatus("Restore failed: " + ex.getMessage(), true);
                Gui.error(this, "Restore failed: " + ex.getMessage());
            }
        }
    }

    private void onOpenBackupFolder() {
        File jmx = activeJmxFile();
        if (jmx == null) return;
        File folder = localStore.backupFolderFor(jmx);
        if (folder == null || !folder.exists()) {
            folder = jmx.getParentFile();
        }
        if (folder == null || !folder.exists()) return;
        try {
            Desktop.getDesktop().open(folder);
        } catch (Exception ex) {
            Gui.info(this, "Folder: " + folder.getAbsolutePath());
        }
    }

    private void onRunManualCommand() {
        final String cmd = cliInput.getText().trim();
        if (cmd.isEmpty()) return;
        cliInput.setText("");
        File jmx = activeJmxFile();
        final File workDir = (jmx != null && jmx.getParentFile() != null) ? jmx.getParentFile() : new File(".");
        cliOutput.append("> " + cmd + "\n");

        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() {
                boolean win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
                ProcessBuilder pb = win
                        ? new ProcessBuilder("cmd.exe", "/c", cmd)
                        : new ProcessBuilder("/bin/sh", "-c", cmd);
                pb.directory(workDir);
                pb.redirectErrorStream(true);
                try {
                    Process p = pb.start();
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    InputStream in = p.getInputStream();
                    byte[] tmp = new byte[4096];
                    int n;
                    while ((n = in.read(tmp)) >= 0) buf.write(tmp, 0, n);
                    boolean done = p.waitFor(30, TimeUnit.SECONDS);
                    if (!done) {
                        p.destroyForcibly();
                        return "[Timed out after 30s]\n";
                    }
                    return new String(buf.toByteArray(), StandardCharsets.UTF_8)
                            + "\n[exit " + p.exitValue() + "]\n";
                } catch (Exception ex) {
                    return "[Error: " + ex.getMessage() + "]\n";
                }
            }

            @Override protected void done() {
                try {
                    cliOutput.append(get());
                    cliOutput.setCaretPosition(cliOutput.getDocument().getLength());
                } catch (Exception ignore) { }
            }
        }.execute();
    }

    private interface GitTask {
        CmdResult exec(GitService gs, File root, File jmx);
    }

    private void runGitAsync(String statusMsg, final GitTask task) {
        final File jmx = activeJmxFile();
        if (jmx == null || !JmxBackupStore.isJmxFile(jmx)) {
            Gui.error(this, "Save your Test Plan as a .jmx file first.");
            return;
        }
        saveSettingsFromUi();
        setStatus(statusMsg, false);
        new SwingWorker<CmdResult, Void>() {
            @Override protected CmdResult doInBackground() {
                GitService gs = git();
                File root = gs.findRepoRoot(jmx);
                if (root == null) return new CmdResult(false, -1, "Not inside a Git repository.", false);
                return task.exec(gs, root, jmx);
            }

            @Override protected void done() {
                try {
                    CmdResult r = get();
                    setStatus(r.output.isEmpty() ? (r.ok ? "Done" : "Failed") : r.output, !r.ok);
                    if (!r.ok) Gui.error(GitBackupDialog.this, r.output);
                } catch (Exception ex) {
                    setStatus("Error: " + ex.getMessage(), true);
                }
                refreshAll();
            }
        }.execute();
    }
}
