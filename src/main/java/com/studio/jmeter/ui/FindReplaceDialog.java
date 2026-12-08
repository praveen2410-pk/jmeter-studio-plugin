package com.studio.jmeter.ui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/** Find &amp; replace inside one text component (selection-aware). */
final class FindReplaceDialog extends JDialog {
    private final JTextComponent target;
    private final JTextField find = new JTextField(24), repl = new JTextField(24);
    private final JCheckBox regex = new JCheckBox("Regex"), matchCase = new JCheckBox("Match case");
    private final JLabel status = new JLabel(" ");

    static void open(JTextComponent c) {
        new FindReplaceDialog(c).setVisible(true);
    }

    private FindReplaceDialog(JTextComponent c) {
        super(SwingUtilities.getWindowAncestor(c), "Find & Replace", ModalityType.MODELESS);
        this.target = c;
        JPanel f = new JPanel(new GridLayout(2, 2, 6, 6));
        f.add(new JLabel("Find:")); f.add(find);
        f.add(new JLabel("Replace with:")); f.add(repl);
        JPanel opts = new JPanel(new FlowLayout(FlowLayout.LEFT));
        opts.add(regex); opts.add(matchCase);
        JPanel btn = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton next = new JButton("Find next"), rep = new JButton("Replace"), all = new JButton("Replace all");
        btn.add(next); btn.add(rep); btn.add(all);
        next.addActionListener(new ActionListener() { @Override public void actionPerformed(ActionEvent e) { findNext(); } });
        rep.addActionListener(new ActionListener() { @Override public void actionPerformed(ActionEvent e) { replaceOne(); } });
        all.addActionListener(new ActionListener() { @Override public void actionPerformed(ActionEvent e) { replaceAll(); } });
        JPanel south = new JPanel(new BorderLayout());
        south.add(opts, BorderLayout.NORTH); south.add(btn, BorderLayout.CENTER); south.add(status, BorderLayout.SOUTH);
        JPanel root = new JPanel(new BorderLayout(6, 6));
        root.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(f, BorderLayout.NORTH); root.add(south, BorderLayout.SOUTH);
        setContentPane(root);
        String sel = c.getSelectedText();
        if (sel != null && !sel.contains("\n")) find.setText(sel);
        pack();
        setLocationRelativeTo(c);
        getRootPane().setDefaultButton(next);
    }

    private Pattern pattern() {
        try {
            int fl = (matchCase.isSelected() ? 0 : Pattern.CASE_INSENSITIVE) | (regex.isSelected() ? 0 : Pattern.LITERAL);
            return Pattern.compile(find.getText(), fl);
        } catch (PatternSyntaxException e) { status.setText("Invalid regex: " + e.getDescription()); return null; }
    }

    private void findNext() {
        Pattern p = pattern();
        if (p == null || find.getText().isEmpty()) return;
        String t = target.getText();
        Matcher m = p.matcher(t);
        int from = target.getSelectionEnd();
        if (m.find(Math.min(from, t.length())) || m.find(0)) {
            target.requestFocusInWindow();
            target.select(m.start(), m.end());
            status.setText(" ");
        } else status.setText("Not found");
    }

    private void replaceOne() {
        Pattern p = pattern();
        if (p == null) return;
        String sel = target.getSelectedText();
        if (sel != null && p.matcher(sel).matches() && target.isEditable()) {
            String r = regex.isSelected() ? p.matcher(sel).replaceFirst(repl.getText()) : repl.getText();
            TextComponentDecorator.replace(target, target.getSelectionStart(), target.getSelectionEnd(), r);
        }
        findNext();
    }

    private void replaceAll() {
        Pattern p = pattern();
        if (p == null || !target.isEditable()) return;
        String t = target.getText();
        Matcher m = p.matcher(t);
        int n = 0;
        while (m.find()) n++;
        if (n == 0) { status.setText("Not found"); return; }
        String r = regex.isSelected() ? p.matcher(t).replaceAll(repl.getText()) : p.matcher(t).replaceAll(Matcher.quoteReplacement(repl.getText()));
        TextComponentDecorator.replace(target, 0, t.length(), r);
        status.setText(n + " replacement(s)");
    }
}
