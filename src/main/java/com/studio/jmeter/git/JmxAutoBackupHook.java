package com.studio.jmeter.git;

import com.studio.jmeter.git.GitService.CmdResult;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hooks into JMeter Save and Run actions to perform non-blocking JMX-only
 * local snapshots and automatic Git commit & push (when configured).
 */
public final class JmxAutoBackupHook {
    private static final Logger log = LoggerFactory.getLogger(JmxAutoBackupHook.class);
    private static volatile boolean installed;
    private static volatile String lastStatus = "Ready";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "studio-jmx-backup");
            t.setDaemon(true);
            return t;
        }
    });

    private JmxAutoBackupHook() { }

    public static String getLastStatus() {
        return lastStatus;
    }

    public static void install() {
        if (installed) return;
        installed = true;
        try {
            ActionRouter router = ActionRouter.getInstance();
            ActionListener listener = new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    if (e == null) return;
                    String cmd = e.getActionCommand();
                    if (ActionNames.SAVE.equals(cmd)
                            || ActionNames.SAVE_AS.equals(cmd)
                            || ActionNames.SAVE_ALL_AS.equals(cmd)) {
                        GuiPackage gp = GuiPackage.getInstance();
                        if (gp != null && gp.getTestPlanFile() != null) {
                            ToolbarUndoRedoInstaller.onPlanSaved(new File(gp.getTestPlanFile()));
                        }
                        triggerBackup("save");
                    } else if (ActionNames.OPEN.equals(cmd)) {
                        GuiPackage gp = GuiPackage.getInstance();
                        if (gp != null && gp.getTestPlanFile() != null) {
                            ToolbarUndoRedoInstaller.onPlanOpened(new File(gp.getTestPlanFile()));
                        }
                    } else if (ActionNames.ACTION_START.equals(cmd)
                            || ActionNames.ACTION_START_NO_TIMERS.equals(cmd)) {
                        triggerBackup("run");
                    }
                }
            };
            router.addPostActionListener(org.apache.jmeter.gui.action.Save.class, listener);
            router.addPostActionListener(org.apache.jmeter.gui.action.Load.class, listener);
            router.addPostActionListener(org.apache.jmeter.gui.action.Start.class, listener);
        } catch (Throwable t) {
            log.debug("Could not install JMX auto-backup hook", t);
        }
    }

    private static void triggerBackup(final String trigger) {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTestPlanFile() == null) return;
        final File jmxFile = new File(gp.getTestPlanFile());
        if (!JmxBackupStore.isJmxFile(jmxFile)) return;

        EXECUTOR.submit(new Runnable() {
            @Override public void run() {
                runAutoBackup(jmxFile, trigger, new BackupSettings());
            }
        });
    }

    public static void runAutoBackup(File jmxFile, String trigger, BackupSettings settings) {
        if (!JmxBackupStore.isJmxFile(jmxFile) || settings == null) return;

        boolean enabled = ("save".equals(trigger) && settings.isAutoOnSave())
                || ("run".equals(trigger) && settings.isAutoOnRun());
        if (!enabled) return;

        // 1. Always take deduplicated local JMX snapshot (works without Git)
        try {
            new JmxBackupStore().backup(jmxFile, trigger);
            lastStatus = "Local backup (" + trigger + ") OK";
        } catch (Exception e) {
            log.warn("Local JMX backup failed for {}: {}", jmxFile.getName(), e.getMessage());
            lastStatus = "Local backup failed: " + e.getMessage();
        }

        // 2. If Git is available and this JMX is in a Git repo, commit JMX-only & push if remote exists
        try {
            GitService git = new GitService(
                    settings.getGitExecutable(),
                    settings.getGitUsername(),
                    settings.getGitToken());
            if (!git.checkGitInstalled().ok) return;

            File root = git.findRepoRoot(jmxFile);
            if (root == null) return;

            CmdResult commit = git.stageAndCommitJmx(root, jmxFile,
                    "chore(jmx): auto-backup on " + trigger + " (" + jmxFile.getName() + ")");
            if (!commit.ok) {
                lastStatus = "Git commit failed (see jmeter.log)";
                return;
            }
            if (!commit.changed) {
                lastStatus = "JMX unchanged (skipped commit)";
                return;
            }

            String origin = git.originUrl(root);
            if (!origin.isEmpty()) {
                CmdResult push = git.push(root);
                if (push.ok) {
                    lastStatus = "Auto-committed & pushed (" + trigger + ")";
                } else {
                    log.warn("Git auto-push failed on {}: {}", trigger, push.output);
                    lastStatus = "Committed locally; push failed (see jmeter.log)";
                }
            } else {
                lastStatus = "Auto-committed locally (" + trigger + ")";
            }
        } catch (Exception e) {
            log.warn("Auto Git backup error on {}: {}", trigger, e.getMessage());
            lastStatus = "Git backup error (see jmeter.log)";
        }
    }
}
