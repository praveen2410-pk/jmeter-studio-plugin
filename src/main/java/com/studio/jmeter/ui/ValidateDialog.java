package com.studio.jmeter.ui;

import com.studio.jmeter.beautify.Beautifier.Language;
import com.studio.jmeter.beautify.Issue;
import com.studio.jmeter.beautify.Linter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.JTextComponent;

/**
 * Syntax check with a guided fix flow: the problem is highlighted in the editor, the message says what is wrong,
 * and the user can fix it, skip it (not a real error) or fix everything at once.
 */
final class ValidateDialog extends JDialog {
    private final JTextComponent c;
    private final Language lang;
    private final boolean whole;
    private int from, to;
    private List<Issue> issues = new ArrayList<Issue>();
    private int idx;
    private boolean historySaved;
    private Object tag;

    private final JLabel head = new JLabel(" "), where = new JLabel(" "), fixInfo = new JLabel(" ");
    private final JTextArea msg = new JTextArea(3, 40);
    private final JButton prev = new JButton("< Previous"), skip = new JButton("Skip >"), fix = new JButton("Fix this"), fixAll = new JButton("Fix all");
    private final JCheckBox warnings = new JCheckBox("Also fix style warnings (e.g. missing ;)", true);

    static void open(JTextComponent c, Language lang, int from, int to, boolean whole) {
        new ValidateDialog(c, lang, from, to, whole).setVisible(true);
    }

    private ValidateDialog(JTextComponent c, Language lang, int from, int to, boolean whole) {
        super(SwingUtilities.getWindowAncestor(c), "Studio - Validate & Fix (" + lang.label + ")", ModalityType.MODELESS);
        this.c = c; this.lang = lang; this.from = from; this.to = to; this.whole = whole;
        msg.setEditable(false); msg.setLineWrap(true); msg.setWrapStyleWord(true); msg.setOpaque(false);
        msg.setFont(msg.getFont().deriveFont(Font.BOLD));
        head.setFont(head.getFont().deriveFont(Font.BOLD, 13f));
        JPanel info = new JPanel(new BorderLayout(4, 4));
        JPanel top = new JPanel(new GridLayout(2, 1));
        top.add(head); top.add(where);
        info.add(top, BorderLayout.NORTH);
        info.add(new JScrollPane(msg), BorderLayout.CENTER);
        info.add(fixInfo, BorderLayout.SOUTH);
        JPanel btn = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton close = new JButton("Close");
        btn.add(prev); btn.add(skip); btn.add(fix); btn.add(fixAll); btn.add(close);
        JPanel south = new JPanel(new BorderLayout());
        south.add(warnings, BorderLayout.NORTH); south.add(btn, BorderLayout.CENTER);
        JPanel root = new JPanel(new BorderLayout(6, 6));
        root.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(info, BorderLayout.CENTER); root.add(south, BorderLayout.SOUTH);
        setContentPane(root);
        setSize(640, 300);
        java.awt.Window w = SwingUtilities.getWindowAncestor(c);
        if (w != null) setLocation(Math.max(0, w.getX() + w.getWidth() - 660), Math.max(0, w.getY() + w.getHeight() - 340));
        prev.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { idx = Math.max(0, idx - 1); showIssue(); } });
        skip.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { idx++; showIssue(); } });
        fix.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { fixThis(); } });
        fixAll.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { fixEverything(); } });
        close.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { dispose(); } });
        addWindowListener(new WindowAdapter() { @Override public void windowClosed(WindowEvent e) { clearHighlight(); } });
        relint();
        showIssue();
    }

    private String region() {
        String all = c.getText();
        if (whole) { from = 0; to = all.length(); }
        to = Math.min(to, all.length());
        from = Math.min(from, to);
        return all.substring(from, to);
    }

    private void relint() { issues = Linter.lint(region(), lang); }

    private void clearHighlight() {
        if (tag != null) { c.getHighlighter().removeHighlight(tag); tag = null; }
    }

    private void showIssue() {
        clearHighlight();
        boolean end = idx >= issues.size();
        if (issues.isEmpty()) {
            head.setText("No syntax problems found");
            head.setForeground(new Color(0x2E7D32));
            where.setText(" "); msg.setText("The " + lang.label + " is valid.");
            fixInfo.setText(" ");
        } else if (end) {
            head.setText("End of the list - " + issues.size() + " issue(s) were skipped");
            head.setForeground(Color.DARK_GRAY);
            where.setText(" "); msg.setText("Use 'Previous' to go back, 'Fix all' to apply every suggested fix, or close this window.");
            fixInfo.setText(" ");
        } else {
            Issue is = issues.get(idx);
            head.setText("Issue " + (idx + 1) + " of " + issues.size() + (is.warning ? "  -  WARNING (style)" : "  -  SYNTAX ERROR"));
            head.setForeground(is.warning ? new Color(0xE65100) : new Color(0xC62828));
            where.setText("Position: " + Issue.where(c.getText(), from + is.start) + "   (highlighted in the editor)");
            msg.setText(is.message);
            fixInfo.setText(is.fixable() ? "Suggested fix: " + is.fixLabel : "No automatic fix for this one - correct the highlighted spot manually, then press Skip.");
            highlight(is);
        }
        Issue cur = !end && !issues.isEmpty() ? issues.get(idx) : null;
        prev.setEnabled(idx > 0 && !issues.isEmpty());
        skip.setEnabled(cur != null);
        fix.setEnabled(cur != null && cur.fixable() && c.isEditable());
        boolean anyFix = false;
        for (Issue i : issues) if (i.fixable()) anyFix = true;
        fixAll.setEnabled(anyFix && c.isEditable());
    }

    private void highlight(Issue is) {
        int len = c.getDocument().getLength();
        int hs = Math.min(len, from + is.start), he = Math.min(len, from + Math.max(is.end, is.start + 1));
        if (he <= hs) { hs = Math.max(0, len - 1); he = len; }
        try {
            tag = c.getHighlighter().addHighlight(hs, he, new DefaultHighlighter.DefaultHighlightPainter(is.warning ? new Color(255, 183, 77, 170) : new Color(239, 83, 80, 170)));
            c.setCaretPosition(hs);
            c.scrollRectToVisible(c.modelToView(hs));
        } catch (BadLocationException ignore) { }
    }

    private void fixThis() {
        if (idx >= issues.size()) return;
        Issue is = issues.get(idx);
        if (!is.fixable()) return;
        clearHighlight();
        region();
        TextComponentDecorator.replace(c, from + is.fixStart, from + is.fixEnd, is.fixText, historySaved ? null : "Before syntax fix");
        historySaved = true;
        to += is.fixText.length() - (is.fixEnd - is.fixStart);
        relint();
        showIssue();
    }

    private void fixEverything() {
        clearHighlight();
        String text = region();
        String fixed = Linter.fixAll(text, lang, warnings.isSelected());
        if (!fixed.equals(text)) {
            TextComponentDecorator.replace(c, from, to, fixed, historySaved ? null : "Before syntax fix");
            historySaved = true;
            to = from + fixed.length();
        }
        relint();
        idx = 0;
        showIssue();
        if (!issues.isEmpty()) msg.setText(msg.getText() + "\n\n(" + issues.size() + " issue(s) remain - they cannot be fixed automatically.)");
    }

    @Override public void dispose() { clearHighlight(); super.dispose(); }
}
