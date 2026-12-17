package com.studio.jmeter.align;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Configuration and formatting rules for aligning JMeter element names
 * (supports 01, T01, T001, T1, 1, and custom prefix/separator/padding patterns).
 */
public final class AlignPattern {
    public enum Preset {
        PAD_2("01, 02, 03", "", 2, "_"),
        T_PAD_2("T01, T02, T03", "T", 2, "_"),
        T_PAD_3("T001, T002, T003", "T", 3, "_"),
        T_1("T1, T2, T3", "T", 1, "_"),
        NUM_1("1, 2, 3", "", 1, "_"),
        CUSTOM("Custom", "", 2, "_");

        public final String label;
        public final String prefix;
        public final int padWidth;
        public final String separator;

        Preset(String label, String prefix, int padWidth, String separator) {
            this.label = label;
            this.prefix = prefix;
            this.padWidth = padWidth;
            this.separator = separator;
        }

        @Override public String toString() { return label; }
    }

    /**
     * Strips leading numbering prefixes such as:
     * "01_Login", "01 - Login", "T01_Login", "T001.Login", "T1_Login", "TC_01_Login", "01_02_Cart".
     * Does not strip digits that are part of a word like "2FA_Verify" or "3DS_Auth".
     */
    private static final Pattern LEADING_NUMBER_PREFIX = Pattern.compile(
            "^(?:[A-Za-z]{1,6}[-_.]?)?\\d+(?:[-_.]\\d+)*(?:[-_.\\s]+|$)");

    private static final Pattern LEADING_TOKEN = Pattern.compile(
            "^((?:[A-Za-z]{1,6}[-_.]?)?\\d+)(?=[-_\\.\\s]|$)");

    private static final Pattern DETECT_TWO_LEVEL_PATTERN = Pattern.compile(
            "^([A-Za-z]{0,6}\\d+)([-_.\\s]+)([A-Za-z]{0,6})(\\d+)([-_.\\s]+|$)");

    private static final Pattern DETECT_PATTERN = Pattern.compile(
            "^([A-Za-z]{0,6})(\\d+)([-_.\\s]+|$)");

    public final String prefix;
    public final int padWidth; // 0 = auto based on max number
    public final String separator;
    public final int startAt;
    public final int step;
    public final boolean skipDisabled;
    public final boolean stripExistingPrefix;
    public final boolean includeParentPrefix;

    public AlignPattern(String prefix, int padWidth, String separator,
                        int startAt, int step,
                        boolean skipDisabled, boolean stripExistingPrefix, boolean includeParentPrefix) {
        this.prefix = prefix == null ? "" : prefix;
        this.padWidth = Math.max(0, Math.min(6, padWidth));
        this.separator = separator == null ? "" : separator;
        this.startAt = Math.max(0, startAt);
        this.step = Math.max(1, step);
        this.skipDisabled = skipDisabled;
        this.stripExistingPrefix = stripExistingPrefix;
        this.includeParentPrefix = includeParentPrefix;
    }

    public static AlignPattern defaults() {
        return new AlignPattern("", 2, "_", 1, 1, true, true, false);
    }

    /** Formats a sequence number with the configured prefix and zero-padding. */
    public String formatToken(int number, int autoWidth) {
        int width = padWidth == 0 ? Math.max(1, autoWidth) : padWidth;
        String numStr = String.valueOf(number);
        if (width > 1 && numStr.length() < width) {
            StringBuilder sb = new StringBuilder(width);
            for (int i = numStr.length(); i < width; i++) sb.append('0');
            sb.append(numStr);
            numStr = sb.toString();
        }
        return prefix + numStr;
    }

    /** Formats the full element name for the given index and parent prefix. */
    public String formatName(String originalName, int number, int autoWidth, String parentToken) {
        String base = originalName == null ? "" : originalName.trim();
        if (stripExistingPrefix) {
            base = stripLeadingPrefix(base);
        }
        String token = formatToken(number, autoWidth);
        String fullPrefix = token;
        if (includeParentPrefix && parentToken != null && !parentToken.isEmpty()) {
            fullPrefix = parentToken + separator + token;
        }
        if (base.isEmpty()) {
            return fullPrefix;
        }
        return fullPrefix + separator + base;
    }

    public static String stripLeadingPrefix(String name) {
        if (name == null || name.isEmpty()) return "";
        Matcher m = LEADING_NUMBER_PREFIX.matcher(name.trim());
        if (m.find()) {
            return name.trim().substring(m.end()).trim();
        }
        return name.trim();
    }

    public static String extractLeadingToken(String name) {
        if (name == null || name.isEmpty()) return "";
        Matcher m = LEADING_TOKEN.matcher(name.trim());
        return m.find() ? m.group(1) : "";
    }

    /**
     * Auto-detects prefix, zero-padding width, and separator from existing element names
     * (e.g. T01_Login, T001 - Pay, 01_Home, T1_Step, 1_Step). Falls back to 01_ if none found.
     */
    public static AlignPattern detectFrom(java.util.List<String> names) {
        if (names != null) {
            for (String raw : names) {
                if (raw == null) continue;
                String s = raw.trim();
                Matcher two = DETECT_TWO_LEVEL_PATTERN.matcher(s);
                if (two.find()) {
                    String sep1 = two.group(2);
                    String pfx = two.group(3);
                    String digits = two.group(4);
                    String sep2 = two.group(5);
                    if (!(sep2.isEmpty() && s.length() > two.end())) {
                        int pad = digits.startsWith("0") ? Math.max(2, digits.length()) : 1;
                        String effectiveSep = sep2.isEmpty() ? sep1 : sep2;
                        return new AlignPattern(pfx, pad, effectiveSep, 1, 1, true, true, true);
                    }
                }
            }
            for (String raw : names) {
                if (raw == null) continue;
                String s = raw.trim();
                Matcher m = DETECT_PATTERN.matcher(s);
                if (m.find()) {
                    String pfx = m.group(1);
                    String digits = m.group(2);
                    String sep = m.group(3);
                    // Avoid treating word-embedded digits like "2FA_Verify" as a numbering prefix
                    if (sep.isEmpty() && s.length() > m.end()) continue;
                    int pad = digits.startsWith("0") ? Math.max(2, digits.length()) : 1;
                    String effectiveSep = sep.isEmpty() ? "_" : sep;
                    return new AlignPattern(pfx, pad, effectiveSep, 1, 1, true, true, false);
                }
            }
        }
        return defaults();
    }
}
