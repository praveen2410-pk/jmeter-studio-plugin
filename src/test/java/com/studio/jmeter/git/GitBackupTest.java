package com.studio.jmeter.git;

import com.studio.jmeter.git.GitService.CmdResult;
import com.studio.jmeter.git.GitService.CommitEntry;
import com.studio.jmeter.git.JmxBackupStore.BackupResult;
import com.studio.jmeter.git.JmxBackupStore.Snapshot;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.prefs.Preferences;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class GitBackupTest {

    @Test
    void undoRedoStoreCapsAtFiveStepsAndRestoresFiles(@TempDir File dir) throws Exception {
        File jmx = new File(dir, "plan.jmx");
        Files.write(jmx.toPath(), "<jmeterTestPlan>v0</jmeterTestPlan>".getBytes(StandardCharsets.UTF_8));

        JmxUndoRedoStore store = new JmxUndoRedoStore(5);
        store.recordBaselineIfNeeded(jmx);
        assertFalse(store.canUndo(jmx));
        assertFalse(store.canRedo(jmx));

        // Save 6 times -> undo stack capped at 5 (v1..v5), current is v6
        for (int i = 1; i <= 6; i++) {
            Files.write(jmx.toPath(), ("<jmeterTestPlan>v" + i + "</jmeterTestPlan>").getBytes(StandardCharsets.UTF_8));
            assertTrue(store.onSaved(jmx));
        }
        assertEquals(5, store.undoCount(jmx));
        assertEquals(0, store.redoCount(jmx));

        assertTrue(store.undo(jmx));
        assertEquals("<jmeterTestPlan>v5</jmeterTestPlan>",
                new String(Files.readAllBytes(jmx.toPath()), StandardCharsets.UTF_8));
        assertEquals(4, store.undoCount(jmx));
        assertEquals(1, store.redoCount(jmx));

        assertTrue(store.redo(jmx));
        assertEquals("<jmeterTestPlan>v6</jmeterTestPlan>",
                new String(Files.readAllBytes(jmx.toPath()), StandardCharsets.UTF_8));
        assertEquals(5, store.undoCount(jmx));
        assertEquals(0, store.redoCount(jmx));

        // Undo once then save a new edit -> redo stack must clear
        assertTrue(store.undo(jmx));
        assertEquals(1, store.redoCount(jmx));
        Files.write(jmx.toPath(), "<jmeterTestPlan>v7</jmeterTestPlan>".getBytes(StandardCharsets.UTF_8));
        assertTrue(store.onSaved(jmx));
        assertEquals(0, store.redoCount(jmx));
    }

    @Test
    void credentialVaultEncryptsAndRedactsSecrets() {
        String secret = "ATBB-my-secret-token-12345";
        String enc = CredentialVault.encrypt(secret);
        assertFalse(enc.isEmpty());
        assertNotEquals(secret, enc);
        assertEquals(secret, CredentialVault.decrypt(enc));
        assertEquals("auth failed for *** on origin",
                CredentialVault.redact("auth failed for " + secret + " on origin", secret));
    }

    @Test
    void localBackupRejectsNonJmxAndDeduplicatesAndPrunes(@TempDir File dir) throws Exception {
        File txt = new File(dir, "notes.txt");
        Files.write(txt.toPath(), "hello".getBytes(StandardCharsets.UTF_8));
        JmxBackupStore store = new JmxBackupStore(2);

        assertFalse(store.backup(txt, "save").created);

        File jmx = new File(dir, "login.jmx");
        Files.write(jmx.toPath(), "<jmeterTestPlan>v1</jmeterTestPlan>".getBytes(StandardCharsets.UTF_8));

        BackupResult r1 = store.backup(jmx, "save");
        assertTrue(r1.created);
        assertEquals(1, store.listSnapshots(jmx).size());

        // Identical content should not create a duplicate snapshot
        BackupResult rDup = store.backup(jmx, "run");
        assertFalse(rDup.created);
        assertEquals(1, store.listSnapshots(jmx).size());

        Thread.sleep(15);
        Files.write(jmx.toPath(), "<jmeterTestPlan>v2</jmeterTestPlan>".getBytes(StandardCharsets.UTF_8));
        assertTrue(store.backup(jmx, "save").created);

        Thread.sleep(15);
        Files.write(jmx.toPath(), "<jmeterTestPlan>v3</jmeterTestPlan>".getBytes(StandardCharsets.UTF_8));
        assertTrue(store.backup(jmx, "run").created);

        List<Snapshot> snaps = store.listSnapshots(jmx);
        assertEquals(2, snaps.size());

        store.restoreSnapshot(snaps.get(1).file, jmx);
        String restored = new String(Files.readAllBytes(jmx.toPath()), StandardCharsets.UTF_8);
        assertEquals("<jmeterTestPlan>v2</jmeterTestPlan>", restored);
    }

    @Test
    void missingGitExecutableFailsGracefullyAndLocalAutoBackupStillWorks(@TempDir File dir) throws Exception {
        GitService missingGit = new GitService("nonexistent-git-executable-12345");
        assertFalse(missingGit.checkGitInstalled().ok);

        File jmx = new File(dir, "api.jmx");
        Files.write(jmx.toPath(), "<jmeterTestPlan>offline</jmeterTestPlan>".getBytes(StandardCharsets.UTF_8));

        Preferences prefs = Preferences.userRoot().node("com/studio/jmeter/git/test/" + System.nanoTime());
        try {
            BackupSettings settings = new BackupSettings(prefs);
            assertFalse(settings.isAutoOnSave(), "Auto backup on Save must be off by default");
            assertFalse(settings.isAutoOnRun(), "Auto backup on Run must be off by default");
            JmxAutoBackupHook.runAutoBackup(jmx, "save", settings);
            assertEquals(0, new JmxBackupStore().listSnapshots(jmx).size());

            settings.setAutoOnSave(true);
            settings.setGitUsername("tester");
            settings.setGitToken("secret-tok");
            assertEquals("secret-tok", settings.getGitToken());
            settings.setGitExecutable("nonexistent-git-executable-12345");

            JmxAutoBackupHook.runAutoBackup(jmx, "save", settings);
            assertEquals(1, new JmxBackupStore().listSnapshots(jmx).size());
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    void gitServiceCommitsOnlyJmxSupportsBranchesHistoryAndRestore(@TempDir File dir) throws Exception {
        GitService git = new GitService();
        Assumptions.assumeTrue(git.checkGitInstalled().ok, "git CLI not installed in test environment");

        assertTrue(git.initRepo(dir).ok);
        assertTrue(new File(dir, ".gitignore").isFile());

        File jmx = new File(dir, "checkout.jmx");
        File jtl = new File(dir, "results.jtl");
        Files.write(jmx.toPath(), "<jmeterTestPlan>v1</jmeterTestPlan>".getBytes(StandardCharsets.UTF_8));
        Files.write(jtl.toPath(), "timeStamp,elapsed\n1,10\n".getBytes(StandardCharsets.UTF_8));

        CmdResult c1 = git.stageAndCommitJmx(dir, jmx, "initial jmx");
        assertTrue(c1.ok, c1.output);
        assertTrue(c1.changed);

        // Create and switch to a feature branch
        assertTrue(git.createAndCheckoutBranch(dir, "feat/jmx-backup").ok);
        assertEquals("feat/jmx-backup", git.currentBranch(dir));

        CmdResult cNoOp = git.stageAndCommitJmx(dir, jmx, "no change");
        assertTrue(cNoOp.ok);
        assertFalse(cNoOp.changed);

        Files.write(jmx.toPath(), "<jmeterTestPlan>v2</jmeterTestPlan>".getBytes(StandardCharsets.UTF_8));
        CmdResult c2 = git.stageAndCommitJmx(dir, jmx, "updated jmx");
        assertTrue(c2.ok, c2.output);
        assertTrue(c2.changed);

        List<CommitEntry> history = git.jmxHistory(dir, jmx, 10);
        assertEquals(2, history.size());
        assertEquals("updated jmx", history.get(0).message);
        assertEquals("initial jmx", history.get(1).message);

        assertTrue(git.restoreJmxAtCommit(dir, jmx, history.get(1).hash).ok);
        String restored = new String(Files.readAllBytes(jmx.toPath()), StandardCharsets.UTF_8);
        assertEquals("<jmeterTestPlan>v1</jmeterTestPlan>", restored);
    }
}
