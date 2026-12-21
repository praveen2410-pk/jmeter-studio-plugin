package com.studio.jmeter.git;

import java.util.prefs.Preferences;

/**
 * Persisted settings for JMX-only local snapshots and Git auto-backup.
 */
public final class BackupSettings {
    private static final String KEY_AUTO_SAVE = "autoOnSave";
    private static final String KEY_AUTO_RUN = "autoOnRun";
    private static final String KEY_GIT_USER = "gitUser";
    private static final String KEY_GIT_TOKEN_ENC = "gitTokenEnc";
    private static final String KEY_GIT_EXECUTABLE = "gitExecutable";

    private final Preferences prefs;

    public BackupSettings() {
        this(Preferences.userNodeForPackage(BackupSettings.class));
    }

    public BackupSettings(Preferences prefs) {
        this.prefs = prefs;
    }

    public boolean isAutoOnSave() { return prefs.getBoolean(KEY_AUTO_SAVE, false); }
    public void setAutoOnSave(boolean v) { prefs.putBoolean(KEY_AUTO_SAVE, v); }

    public boolean isAutoOnRun() { return prefs.getBoolean(KEY_AUTO_RUN, false); }
    public void setAutoOnRun(boolean v) { prefs.putBoolean(KEY_AUTO_RUN, v); }

    public String getGitUsername() { return prefs.get(KEY_GIT_USER, ""); }
    public void setGitUsername(String v) { prefs.put(KEY_GIT_USER, v == null ? "" : v.trim()); }

    public String getGitToken() { return CredentialVault.decrypt(prefs.get(KEY_GIT_TOKEN_ENC, "")); }
    public void setGitToken(String plainToken) {
        prefs.put(KEY_GIT_TOKEN_ENC, CredentialVault.encrypt(plainToken == null ? "" : plainToken.trim()));
    }

    public String getGitExecutable() { return prefs.get(KEY_GIT_EXECUTABLE, ""); }
    public void setGitExecutable(String v) { prefs.put(KEY_GIT_EXECUTABLE, v == null ? "" : v.trim()); }
}
