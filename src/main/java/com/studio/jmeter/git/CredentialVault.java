package com.studio.jmeter.git;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts/decrypts Git tokens locally using AES-GCM, redacts secrets from logs,
 * and provides temporary GIT_ASKPASS scripts so passwords never appear in URLs or .git/config.
 */
public final class CredentialVault {
    private static final String ALGO = "AES/GCM/NoPadding";
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;

    private CredentialVault() { }

    public static String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) return "";
        try {
            byte[] iv = new byte[IV_LEN];
            new SecureRandom().nextBytes(iv);
            Cipher c = Cipher.getInstance(ALGO);
            c.init(Cipher.ENCRYPT_MODE, machineKey(), new GCMParameterSpec(TAG_BITS, iv));
            byte[] enc = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + enc.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(enc, 0, out, iv.length, enc.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            return "";
        }
    }

    public static String decrypt(String cipherText) {
        if (cipherText == null || cipherText.trim().isEmpty()) return "";
        try {
            byte[] all = Base64.getDecoder().decode(cipherText.trim());
            if (all.length <= IV_LEN) return "";
            byte[] iv = Arrays.copyOfRange(all, 0, IV_LEN);
            byte[] enc = Arrays.copyOfRange(all, IV_LEN, all.length);
            Cipher c = Cipher.getInstance(ALGO);
            c.init(Cipher.DECRYPT_MODE, machineKey(), new GCMParameterSpec(TAG_BITS, iv));
            return new String(c.doFinal(enc), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static String redact(String text, String secret) {
        if (text == null) return "";
        if (secret == null || secret.isEmpty()) return text;
        return text.replace(secret, "***");
    }

    /**
     * Creates a temporary GIT_ASKPASS script for non-interactive Git auth.
     * Caller must delete the returned file in a finally block.
     */
    public static File prepareAskPass(ProcessBuilder pb, String username, String token) throws IOException {
        Map<String, String> env = pb.environment();
        env.put("GIT_TERMINAL_PROMPT", "0");
        if (token == null || token.isEmpty()) return null;

        boolean win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        File script = File.createTempFile("studio-git-askpass-", win ? ".bat" : ".sh");
        String user = username == null ? "" : username;

        String body;
        if (win) {
            body = "@echo off\r\n"
                 + "echo %~1 | findstr /I \"username\" >nul\r\n"
                 + "if %errorlevel%==0 (\r\n"
                 + "  echo " + escapeBat(user) + "\r\n"
                 + ") else (\r\n"
                 + "  echo " + escapeBat(token) + "\r\n"
                 + ")\r\n";
        } else {
            body = "#!/bin/sh\n"
                 + "case \"$1\" in\n"
                 + "  *Username*|*username*) printf '%s\\n' '" + escapeSh(user) + "' ;;\n"
                 + "  *) printf '%s\\n' '" + escapeSh(token) + "' ;;\n"
                 + "esac\n";
        }
        FileOutputStream out = new FileOutputStream(script);
        try {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        } finally {
            out.close();
        }
        script.setExecutable(true, true);
        env.put("GIT_ASKPASS", script.getAbsolutePath());
        return script;
    }

    private static SecretKeySpec machineKey() throws Exception {
        String seed = System.getProperty("user.name", "u") + "|"
                + System.getProperty("user.home", "h") + "|"
                + System.getProperty("os.name", "o") + "|studio-jmeter-v1";
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(seed.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(Arrays.copyOf(hash, 16), "AES");
    }

    private static String escapeBat(String s) {
        return s.replace("^", "^^").replace("&", "^&").replace("|", "^|")
                .replace("<", "^<").replace(">", "^>").replace("%", "%%");
    }

    private static String escapeSh(String s) {
        return s.replace("'", "'\"'\"'");
    }
}
