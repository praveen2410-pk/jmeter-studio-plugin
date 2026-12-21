package com.studio.jmeter.git;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lightweight wrapper around the system `git` CLI.
 * Works cleanly even when `git` is not installed, redacts tokens in logs,
 * and strictly stages/commits only `.jmx` files.
 */
public final class GitService {
    private static final Logger log = LoggerFactory.getLogger(GitService.class);
    private static final int LOCAL_TIMEOUT_SEC = 15;
    private static final int NETWORK_TIMEOUT_SEC = 60;

    public static final class CmdResult {
        public final boolean ok;
        public final int exitCode;
        public final String output;
        public final boolean changed;

        public CmdResult(boolean ok, int exitCode, String output, boolean changed) {
            this.ok = ok;
            this.exitCode = exitCode;
            this.output = output == null ? "" : output.trim();
            this.changed = changed;
        }
    }

    public static final class CommitEntry {
        public final String hash;
        public final String shortHash;
        public final String date;
        public final String author;
        public final String message;

        public CommitEntry(String hash, String shortHash, String date, String author, String message) {
            this.hash = hash;
            this.shortHash = shortHash;
            this.date = date;
            this.author = author;
            this.message = message;
        }
    }

    private final String gitExecutable;
    private final String username;
    private final String token;

    public GitService() {
        this("", "", "");
    }

    public GitService(String gitExecutable) {
        this(gitExecutable, "", "");
    }

    public GitService(String gitExecutable, String username, String token) {
        this.gitExecutable = gitExecutable == null ? "" : gitExecutable.trim();
        this.username = username == null ? "" : username.trim();
        this.token = token == null ? "" : token.trim();
    }

    private String gitBin() {
        return gitExecutable.isEmpty() ? "git" : gitExecutable;
    }

    public CmdResult checkGitInstalled() {
        return run(null, LOCAL_TIMEOUT_SEC, false, "--version");
    }

    public File findRepoRoot(File fileOrDir) {
        if (fileOrDir == null) return null;
        File dir = fileOrDir.isDirectory() ? fileOrDir : fileOrDir.getParentFile();
        if (dir == null || !dir.isDirectory()) return null;
        CmdResult r = run(dir, LOCAL_TIMEOUT_SEC, false, "rev-parse", "--show-toplevel");
        if (!r.ok || r.output.isEmpty()) return null;
        return new File(r.output);
    }

    public String currentBranch(File repoRoot) {
        CmdResult r = run(repoRoot, LOCAL_TIMEOUT_SEC, false, "rev-parse", "--abbrev-ref", "HEAD");
        return r.ok ? r.output : "";
    }

    public List<String> listBranches(File repoRoot) {
        if (repoRoot == null) return Collections.emptyList();
        CmdResult r = run(repoRoot, LOCAL_TIMEOUT_SEC, false, "branch", "--format=%(refname:short)");
        if (!r.ok || r.output.isEmpty()) return Collections.emptyList();
        List<String> out = new ArrayList<String>();
        for (String line : r.output.split("\\r?\\n")) {
            String b = line.trim();
            if (!b.isEmpty()) out.add(b);
        }
        return out;
    }

    public CmdResult createAndCheckoutBranch(File repoRoot, String branchName) {
        if (branchName == null || branchName.trim().isEmpty()) {
            return new CmdResult(false, -1, "Branch name cannot be empty.", false);
        }
        return run(repoRoot, LOCAL_TIMEOUT_SEC, false, "checkout", "-b", branchName.trim());
    }

    public CmdResult checkoutBranch(File repoRoot, String branchName) {
        if (branchName == null || branchName.trim().isEmpty()) {
            return new CmdResult(false, -1, "Branch name cannot be empty.", false);
        }
        return run(repoRoot, LOCAL_TIMEOUT_SEC, false, "checkout", branchName.trim());
    }

    public String originUrl(File repoRoot) {
        CmdResult r = run(repoRoot, LOCAL_TIMEOUT_SEC, false, "remote", "get-url", "origin");
        return r.ok ? r.output : "";
    }

    public CmdResult initRepo(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return new CmdResult(false, -1, "Invalid directory.", false);
        }
        CmdResult r = run(dir, LOCAL_TIMEOUT_SEC, false, "init");
        if (r.ok) {
            try {
                ensureGitignore(dir);
            } catch (IOException e) {
                log.warn("Could not write .gitignore in {}: {}", dir.getAbsolutePath(), e.getMessage());
            }
        }
        return r;
    }

    public CmdResult setOriginRemote(File repoRoot, String url) {
        if (url == null || url.trim().isEmpty()) {
            return new CmdResult(false, -1, "Remote URL cannot be empty.", false);
        }
        String cleanUrl = url.trim();
        String existing = originUrl(repoRoot);
        if (existing.isEmpty()) {
            return run(repoRoot, LOCAL_TIMEOUT_SEC, false, "remote", "add", "origin", cleanUrl);
        }
        return run(repoRoot, LOCAL_TIMEOUT_SEC, false, "remote", "set-url", "origin", cleanUrl);
    }

    /**
     * Stages and commits ONLY the specified .jmx file.
     * Never stages .jtl, .log, or other non-JMX files.
     */
    public CmdResult stageAndCommitJmx(File repoRoot, File jmxFile, String message) {
        if (repoRoot == null || !repoRoot.isDirectory()) {
            return new CmdResult(false, -1, "Not inside a Git repository.", false);
        }
        if (!JmxBackupStore.isJmxFile(jmxFile)) {
            return new CmdResult(false, -1, "Only .jmx files can be backed up to Git.", false);
        }
        String rel = relativePath(repoRoot, jmxFile);
        if (rel == null) {
            return new CmdResult(false, -1, "JMX file is outside the Git repository.", false);
        }
        try {
            ensureGitignore(repoRoot);
        } catch (IOException ignore) { }

        CmdResult add = run(repoRoot, LOCAL_TIMEOUT_SEC, false, "add", "--", rel);
        if (!add.ok) return add;

        CmdResult diff = run(repoRoot, LOCAL_TIMEOUT_SEC, false, "diff", "--cached", "--quiet", "--", rel);
        if (diff.exitCode == 0) {
            return new CmdResult(true, 0, "No JMX changes to commit.", false);
        }

        String msg = (message == null || message.trim().isEmpty())
                ? "chore(jmx): backup " + jmxFile.getName()
                : message.trim();
        CmdResult commit = run(repoRoot, LOCAL_TIMEOUT_SEC, false, "commit", "-m", msg, "--", rel);
        return new CmdResult(commit.ok, commit.exitCode, commit.output, commit.ok);
    }

    public CmdResult push(File repoRoot) {
        String branch = currentBranch(repoRoot);
        if (branch.isEmpty() || "HEAD".equals(branch)) {
            return run(repoRoot, NETWORK_TIMEOUT_SEC, true, "push");
        }
        return run(repoRoot, NETWORK_TIMEOUT_SEC, true, "push", "-u", "origin", branch);
    }

    public CmdResult pull(File repoRoot, File jmxFile) {
        String rel = (repoRoot != null && jmxFile != null) ? relativePath(repoRoot, jmxFile) : null;
        boolean stashed = false;
        if (rel != null) {
            CmdResult dirty = run(repoRoot, LOCAL_TIMEOUT_SEC, false, "status", "--porcelain", "--", rel);
            if (dirty.ok && !dirty.output.isEmpty()) {
                CmdResult st = run(repoRoot, LOCAL_TIMEOUT_SEC, false, "stash", "push", "-m", "studio-auto-stash", "--", rel);
                stashed = st.ok && !st.output.contains("No local changes");
            }
        }
        CmdResult pulled = run(repoRoot, NETWORK_TIMEOUT_SEC, true, "pull", "--rebase");
        if (stashed) {
            CmdResult pop = run(repoRoot, LOCAL_TIMEOUT_SEC, false, "stash", "pop");
            if (!pop.ok) {
                return new CmdResult(false, pop.exitCode,
                        pulled.output + "\nStash re-apply conflict: " + pop.output, false);
            }
        }
        return pulled;
    }

    public List<CommitEntry> jmxHistory(File repoRoot, File jmxFile, int limit) {
        if (repoRoot == null || !JmxBackupStore.isJmxFile(jmxFile)) return Collections.emptyList();
        String rel = relativePath(repoRoot, jmxFile);
        if (rel == null) return Collections.emptyList();

        int max = Math.max(1, limit);
        CmdResult r = run(repoRoot, LOCAL_TIMEOUT_SEC, false,
                "log", "-n", String.valueOf(max),
                "--pretty=format:%H%x09%h%x09%ad%x09%an%x09%s",
                "--date=short", "--", rel);
        if (!r.ok || r.output.isEmpty()) return Collections.emptyList();

        List<CommitEntry> out = new ArrayList<CommitEntry>();
        String[] lines = r.output.split("\\r?\\n");
        for (String line : lines) {
            String[] cols = line.split("\t", 5);
            if (cols.length >= 5) {
                out.add(new CommitEntry(cols[0], cols[1], cols[2], cols[3], cols[4]));
            }
        }
        return out;
    }

    public CmdResult restoreJmxAtCommit(File repoRoot, File jmxFile, String commitHash) {
        if (repoRoot == null || !JmxBackupStore.isJmxFile(jmxFile) || commitHash == null || commitHash.trim().isEmpty()) {
            return new CmdResult(false, -1, "Invalid restore parameters.", false);
        }
        String rel = relativePath(repoRoot, jmxFile);
        if (rel == null) {
            return new CmdResult(false, -1, "JMX file is outside the Git repository.", false);
        }
        return run(repoRoot, LOCAL_TIMEOUT_SEC, false, "checkout", commitHash.trim(), "--", rel);
    }

    public static void ensureGitignore(File repoRoot) throws IOException {
        File gi = new File(repoRoot, ".gitignore");
        List<String> lines = new ArrayList<String>();
        if (gi.isFile()) {
            lines.addAll(Files.readAllLines(gi.toPath(), StandardCharsets.UTF_8));
        }
        List<String> required = Arrays.asList("*.jtl", "*.log", "backups/", JmxBackupStore.BACKUP_DIR_NAME + "/");
        boolean changed = false;
        for (String entry : required) {
            boolean found = false;
            for (String existing : lines) {
                if (existing.trim().equals(entry)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                lines.add(entry);
                changed = true;
            }
        }
        if (changed) {
            StringBuilder sb = new StringBuilder();
            for (String l : lines) sb.append(l).append('\n');
            FileOutputStream out = new FileOutputStream(gi);
            try {
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            } finally {
                out.close();
            }
        }
    }

    public static String relativePath(File repoRoot, File target) {
        try {
            Path root = repoRoot.getCanonicalFile().toPath();
            Path file = target.getCanonicalFile().toPath();
            if (!file.startsWith(root)) return null;
            return root.relativize(file).toString().replace('\\', '/');
        } catch (IOException e) {
            return null;
        }
    }

    private CmdResult run(File dir, int timeoutSec, boolean withAuth, String... args) {
        List<String> cmd = new ArrayList<String>(args.length + 1);
        cmd.add(gitBin());
        cmd.addAll(Arrays.asList(args));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        if (dir != null && dir.isDirectory()) pb.directory(dir);
        pb.redirectErrorStream(true);

        File askPass = null;
        try {
            if (withAuth) {
                askPass = CredentialVault.prepareAskPass(pb, username, token);
            }
            Process p = pb.start();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            InputStream in = p.getInputStream();
            byte[] tmp = new byte[4096];
            int n;
            while ((n = in.read(tmp)) >= 0) {
                buf.write(tmp, 0, n);
            }
            boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                String msg = "Git command timed out after " + timeoutSec + "s.";
                log.warn("{}", msg);
                return new CmdResult(false, -1, msg, false);
            }
            int code = p.exitValue();
            String rawOut = new String(buf.toByteArray(), StandardCharsets.UTF_8);
            String safeOut = CredentialVault.redact(rawOut, token);
            if (code != 0) {
                log.warn("Git command failed (exit {}): {} -> {}", code, args.length > 0 ? args[0] : "", safeOut);
            }
            return new CmdResult(code == 0, code, safeOut, false);
        } catch (IOException e) {
            String safeMsg = CredentialVault.redact(e.getMessage(), token);
            log.debug("Git not available or IO error: {}", safeMsg);
            return new CmdResult(false, -1, "Git not available: " + (safeMsg == null ? "not found" : safeMsg), false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new CmdResult(false, -1, "Git command interrupted.", false);
        } finally {
            if (askPass != null) askPass.delete();
        }
    }
}
