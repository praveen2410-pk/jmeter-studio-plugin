package com.studio.jmeter.beautify;

/** Thrown when a payload cannot be parsed. {@link #offset} is a character offset (or -1 if unknown). */
public class FormatException extends Exception {
    private static final long serialVersionUID = 1L;
    public final int offset;

    public FormatException(String message, int offset) {
        super(message);
        this.offset = offset;
    }

    static int offsetOf(String s, int line, int col) {
        int l = 1, i = 0;
        while (i < s.length() && l < line) {
            if (s.charAt(i) == '\n') l++;
            i++;
        }
        return Math.min(s.length(), i + Math.max(0, col - 1));
    }
}
