package com.studio.jmeter.ui;

import com.studio.jmeter.beautify.Beautifier;
import com.studio.jmeter.beautify.Beautifier.Language;
import com.studio.jmeter.beautify.FormatException;
import com.studio.jmeter.beautify.Json;
import com.studio.jmeter.beautify.Linter;
import com.studio.jmeter.vars.VariableIndex;
import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.AWTEventListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;
import javax.swing.Action;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;

/**
 * Adds the "Studio" submenu to the right-click menu of every JMeter text editor and hooks keyboard shortcuts
 * (Ctrl+Z / Ctrl+Y for Studio changes, ${ auto-complete).
 *
 * The selection is captured when the mouse is pressed - before the editor can move the caret - so "insert variable"
 * and "parameterize" always act on exactly the text the user selected.
 */
public final class TextComponentDecorator implements AWTEventListener {
    private static final String KEY = "studio.decorated", LANG = "studio.lang", UNDO = "studio.undo", REDO = "studio.redo",
            SEL = "studio.sel", APPLYING = "studio.applying";
    private static boolean installed;

    private enum Mode { BEAUTIFY, COMPACT, COPY }

    private TextComponentDecorator() { }

    public static synchronized void install() {
        if (installed) return;
        installed = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(new TextComponentDecorator(), AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
    }

    @Override public void eventDispatched(AWTEvent e) {
        try {
            if (e instanceof MouseEvent) {
                MouseEvent me = (MouseEvent) e;
                if (!(me.getSource() instanceof JTextComponent)) return;
                JTextComponent c = (JTextComponent) me.getSource();
                int id = me.getID();
                if (id == MouseEvent.MOUSE_ENTERED || id == MouseEvent.MOUSE_PRESSED) decorate(c);
                if ((id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_RELEASED) && (SwingUtilities.isRightMouseButton(me) || me.isPopupTrigger())) {
                    int s = c.getSelectionStart(), en = c.getSelectionEnd();
                    if (en > s) c.putClientProperty(SEL, new int[]{s, en});
                    else if (id == MouseEvent.MOUSE_PRESSED) c.putClientProperty(SEL, null);
                }
            } else if (e instanceof KeyEvent) {
                handleKey((KeyEvent) e);
            }
        } catch (RuntimeException ex) {
            // never break JMeter's UI because of a plugin problem
        }
    }

    // ------------------------------------------------------------------ keys
    private void handleKey(final KeyEvent e) {
        if (!(e.getSource() instanceof JTextComponent)) return;
        final JTextComponent c = (JTextComponent) e.getSource();
        if (AutoComplete.handleKey(e)) return;
        if (!c.isEditable() || !c.isShowing() || c instanceof JPasswordField) return;
        if (e.getID() == KeyEvent.KEY_TYPED && (e.getKeyChar() == '$' || e.getKeyChar() == '{')) {
            SwingUtilities.invokeLater(new Runnable() { @Override public void run() { AutoComplete.showIfAfterDollar(c); } });
        } else if (e.getID() == KeyEvent.KEY_PRESSED) {
            boolean ctrl = e.isControlDown() || e.isMetaDown();
            if (e.getKeyCode() == KeyEvent.VK_SPACE && e.isControlDown()) {
                e.consume();
                SwingUtilities.invokeLater(new Runnable() { @Override public void run() { AutoComplete.showAtCaret(c); } });
            } else if (ctrl && e.getKeyCode() == KeyEvent.VK_Z && !e.isShiftDown() && !stack(c, UNDO).isEmpty()) {
                e.consume(); undoRedo(c, true);
            } else if (ctrl && ((e.getKeyCode() == KeyEvent.VK_Y) || (e.getKeyCode() == KeyEvent.VK_Z && e.isShiftDown())) && !stack(c, REDO).isEmpty()) {
                e.consume(); undoRedo(c, false);
            }
        }
    }

    // -------------------------------------------------------------- decorate
    private static void decorate(final JTextComponent c) {
        if (c.getClientProperty(KEY) != null) return;
        c.putClientProperty(KEY, Boolean.TRUE);
        JPopupMenu pm = c.getComponentPopupMenu();
        if (pm == null) {
            pm = new JPopupMenu();
            editItem(pm, c, DefaultEditorKit.cutAction, "Cut");
            editItem(pm, c, DefaultEditorKit.copyAction, "Copy");
            editItem(pm, c, DefaultEditorKit.pasteAction, "Paste");
            editItem(pm, c, DefaultEditorKit.selectAllAction, "Select All");
            c.setComponentPopupMenu(pm);
        }
        final JMenu studio = new JMenu("Studio");
        pm.addSeparator();
        pm.add(studio);
        pm.addPopupMenuListener(new PopupMenuListener() {
            @Override public void popupMenuWillBecomeVisible(PopupMenuEvent e) { fill(studio, c); }
            @Override public void popupMenuWillBecomeInvisible(PopupMenuEvent e) { }
            @Override public void popupMenuCanceled(PopupMenuEvent e) { }
        });
        // any edit that is not ours (typing, JMeter loading another element) invalidates the Studio undo stack
        DocumentListener dl = new DocumentListener() {
            private void any() {
                if (!Boolean.TRUE.equals(c.getClientProperty(APPLYING))) { stack(c, UNDO).clear(); stack(c, REDO).clear(); }
            }
            public void insertUpdate(DocumentEvent e) { any(); }
            public void removeUpdate(DocumentEvent e) { any(); }
            public void changedUpdate(DocumentEvent e) { }
        };
        c.getDocument().addDocumentListener(dl);
    }

    private static void editItem(JPopupMenu pm, JTextComponent c, String actionName, String label) {
        Action a = c.getActionMap().get(actionName);
        if (a != null) { JMenuItem mi = new JMenuItem(a); mi.setText(label); pm.add(mi); }
    }

    private static JMenuItem item(JMenu parent, String text, boolean enabled, final Runnable r) {
        JMenuItem mi = new JMenuItem(text);
        mi.setEnabled(enabled);
        mi.addActionListener(new ActionListener() { @Override public void actionPerformed(ActionEvent e) { r.run(); } });
        parent.add(mi);
        return mi;
    }

    // ------------------------------------------------------------------ menu
    private static void fill(JMenu m, final JTextComponent c) {
        m.removeAll();
        // restore the selection the user had when pressing the right mouse button
        int[] saved = (int[]) c.getClientProperty(SEL);
        if (saved != null && c.getSelectionEnd() == c.getSelectionStart() && saved[1] <= c.getDocument().getLength()) c.select(saved[0], saved[1]);
        c.putClientProperty(SEL, null);

        final boolean editable = c.isEditable() && c.isEnabled();
        final int s = c.getSelectionStart(), e = c.getSelectionEnd(), caret = c.getCaretPosition();
        final boolean sel = e > s;
        final String selText = sel ? c.getSelectedText() : "";
        final String scope = sel ? "selection" : "all";
        final Language forced = (Language) c.getClientProperty(LANG);
        final Language detected = Beautifier.detect(sel ? selText : c.getText());
        final Language active = forced != null ? forced : detected;

        // ---- Beautifier
        JMenu b = new JMenu("Beautifier");
        m.add(b);
        if (editable) {
            item(b, "Beautify " + scope + "   [" + active.label + "]", true, new Runnable() { public void run() { transform(c, Mode.BEAUTIFY, s, e, sel); } });
            JMenuItem compact = item(b, "Remove Extra Spaces (compact) " + scope, true, new Runnable() { public void run() { transform(c, Mode.COMPACT, s, e, sel); } });
            compact.setToolTipText("Removes indentation, line breaks and unnecessary spaces. The content itself is not changed.");
            item(b, "Validate & Fix...", true, new Runnable() { public void run() { validate(c, s, e, sel); } });
        }
        item(b, "Copy Formatted", true, new Runnable() { public void run() { transform(c, Mode.COPY, s, e, sel); } });
        b.addSeparator();
        if (editable) {
            JMenu lang = new JMenu("Language   [" + (forced == null ? "auto: " + detected.label : forced.label) + "]");
            ButtonGroup g = new ButtonGroup();
            JRadioButtonMenuItem auto = new JRadioButtonMenuItem("Auto Detect", forced == null);
            auto.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { c.putClientProperty(LANG, null); } });
            g.add(auto);
            lang.add(auto);
            lang.addSeparator();
            for (final Language l : Language.values()) {
                JRadioButtonMenuItem r = new JRadioButtonMenuItem(l.label, l == forced);
                r.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent ev) { c.putClientProperty(LANG, l); setSyntax(c, l); } });
                g.add(r);
                lang.add(r);
            }
            b.add(lang);
            item(b, "Syntax Highlight (" + active.label + ")", c instanceof RSyntaxTextArea, new Runnable() { public void run() { setSyntax(c, active); } });
        }
        JCheckBoxMenuItem wrap = new JCheckBoxMenuItem("Word Wrap", c instanceof JTextArea && ((JTextArea) c).getLineWrap());
        wrap.setEnabled(c instanceof JTextArea);
        wrap.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent ev) { JTextArea ta = (JTextArea) c; ta.setLineWrap(!ta.getLineWrap()); ta.setWrapStyleWord(true); }
        });
        b.add(wrap);
        item(b, "Find & Replace...", true, new Runnable() { public void run() { FindReplaceDialog.open(c); } });
        if (editable) {
            b.addSeparator();
            item(b, "Undo   Ctrl+Z", !stack(c, UNDO).isEmpty(), new Runnable() { public void run() { undoRedo(c, true); } });
            item(b, "Redo   Ctrl+Y", !stack(c, REDO).isEmpty(), new Runnable() { public void run() { undoRedo(c, false); } });
            item(b, "Payload History...", true, new Runnable() { public void run() { HistoryDialog.open(c); } });
        }

        // ---- Variables (only where the user can type: never in read-only response viewers)
        if (editable) {
            JMenu v = new JMenu("Variables");
            m.add(v);
            VariableIndex ix = VariableIndex.scan();
            Map<VariableIndex.Source, TreeSet<String>> grouped = new LinkedHashMap<VariableIndex.Source, TreeSet<String>>();
            TreeSet<String> suggested = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
            for (VariableIndex.Def d : ix.defs) {
                if (d.source == VariableIndex.Source.PROPERTY) continue;
                TreeSet<String> set = grouped.get(d.source);
                if (set == null) grouped.put(d.source, set = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER));
                set.add(d.name);
                if (sel && d.value != null && d.value.equals(selText.trim())) suggested.add(d.name);
            }
            JMenu ins = new JMenu(sel ? "Replace selection with variable" : "Insert variable at cursor");
            if (grouped.isEmpty()) { ins.setEnabled(false); }
            for (final String name : suggested) {
                item(ins, "${" + name + "}   (value matches your selection)", true, new Runnable() { public void run() { insertVariable(c, s, e, selText, caret, name); } });
            }
            if (!suggested.isEmpty()) ins.addSeparator();
            for (Map.Entry<VariableIndex.Source, TreeSet<String>> en : grouped.entrySet()) {
                JMenu sm = new JMenu(en.getKey().label + " (" + en.getValue().size() + ")");
                for (final String name : en.getValue()) {
                    item(sm, "${" + name + "}", true, new Runnable() { public void run() { insertVariable(c, s, e, selText, caret, name); } });
                }
                ins.add(sm);
            }
            v.add(ins);
            item(v, "Parameterize selection...", sel, new Runnable() { public void run() { ParameterizeDialog.openFor(c, s, e, selText); } });
            item(v, "Create variable...", true, new Runnable() { public void run() { ParameterizeDialog.openFor(c, caret, caret, ""); } });
        } else {
            // ---- Correlation (response viewers)
            String all = c.getText(), tr = all.trim();
            JMenu cm = new JMenu("Correlation");
            m.add(cm);
            final boolean json = isJson(all), xml = tr.startsWith("<");
            item(cm, sel ? "Create Extractor from selection...  (JSON / Regex / XPath / Boundary)" : "Create Extractor...  (select a value first)", sel,
                    new Runnable() { public void run() { ExtractorDialog.open(c, s, e); } });
            if (json) {
                try {
                    final String path = Json.locate(Json.parse(all), s, e).path;
                    item(cm, "Copy JSONPath   " + path, true, new Runnable() { public void run() { Gui.copy(path); Toast.show(c, "Copied " + path); } });
                } catch (FormatException ignore) { }
            }
            if (xml && sel) {
                final String[] xp = com.studio.jmeter.beautify.XPathBuilder.build(all, s);
                if (xp != null) item(cm, "Copy XPath   " + xp[0], true, new Runnable() { public void run() { Gui.copy(xp[0]); Toast.show(c, "Copied " + xp[0]); } });
            }
        }

        m.addSeparator();
        item(m, "Variable Inspector...", true, new Runnable() { public void run() { VariableInspectorDialog.open(); } });
        item(m, "Visual Mapper...", true, new Runnable() { public void run() { com.studio.jmeter.mapper.VisualMapperFrame.open(); } });
    }

    private static boolean isJson(String t) {
        String tr = t.trim();
        if (!(tr.startsWith("{") || tr.startsWith("["))) return false;
        try { Json.parse(t); return true; } catch (FormatException ex) { return false; }
    }

    // ------------------------------------------------------------- operations
    private static void setSyntax(JTextComponent c, Language l) {
        if (c instanceof RSyntaxTextArea) ((RSyntaxTextArea) c).setSyntaxEditingStyle(l.syntax);
    }

    /** Replaces exactly the captured selection (or inserts at the captured caret) with ${name}. */
    private static void insertVariable(JTextComponent c, int s, int e, String selText, int caret, String name) {
        int from, to;
        try {
            if (e > s && e <= c.getDocument().getLength() && c.getText(s, e - s).equals(selText)) { from = s; to = e; }
            else if (c.getSelectionEnd() > c.getSelectionStart()) { from = c.getSelectionStart(); to = c.getSelectionEnd(); }
            else { from = to = Math.min(caret, c.getDocument().getLength()); }
        } catch (BadLocationException ex) { return; }
        replace(c, from, to, "${" + name + "}", "Insert variable");
        c.setCaretPosition(from + name.length() + 3);
    }

    @SuppressWarnings("unchecked")
    private static Deque<String> stack(JTextComponent c, String key) {
        Deque<String> d = (Deque<String>) c.getClientProperty(key);
        if (d == null) { d = new ArrayDeque<String>(); c.putClientProperty(key, d); }
        return d;
    }

    static void replace(JTextComponent c, int from, int to, String text) { replace(c, from, to, text, null); }

    /** Replaces [from,to), records a Studio undo snapshot and (when label != null) a payload-history version. */
    static void replace(JTextComponent c, int from, int to, String text, String historyLabel) {
        String before = c.getText();
        if (historyLabel != null) History.save(c, historyLabel, before);
        Deque<String> u = stack(c, UNDO);
        u.push(before);
        while (u.size() > 50) u.removeLast();
        stack(c, REDO).clear();
        apply(c, from, to, text);
    }

    private static void apply(JTextComponent c, int from, int to, String text) {
        c.putClientProperty(APPLYING, Boolean.TRUE);
        try {
            Document d = c.getDocument();
            if (d instanceof AbstractDocument) ((AbstractDocument) d).replace(from, to - from, text, null);
            else { d.remove(from, to - from); d.insertString(from, text, null); }
        } catch (BadLocationException ex) {
            throw new IllegalStateException(ex);
        } finally {
            c.putClientProperty(APPLYING, null);
        }
    }

    private static void undoRedo(JTextComponent c, boolean undo) {
        Deque<String> from = stack(c, undo ? UNDO : REDO), to = stack(c, undo ? REDO : UNDO);
        if (from.isEmpty()) return;
        to.push(c.getText());
        String snap = from.pop();
        apply(c, 0, c.getDocument().getLength(), snap);
        Toast.show(c, undo ? "Undone" : "Redone");
    }

    private static Language languageFor(JTextComponent c, String text) {
        Language forced = (Language) c.getClientProperty(LANG);
        return forced != null ? forced : Beautifier.detect(text);
    }

    private static void validate(JTextComponent c, int s, int e, boolean sel) {
        String all = c.getText();
        int from = sel ? s : 0, to = sel ? e : all.length();
        String text = all.substring(from, to);
        if (text.trim().isEmpty()) { Toast.show(c, "Nothing to validate"); return; }
        Language lang = languageFor(c, text);
        if (Linter.lint(text, lang).isEmpty()) { Toast.show(c, "Valid " + lang.label + " - no problems found"); return; }
        ValidateDialog.open(c, lang, from, to, !sel);
    }

    private static void transform(JTextComponent c, Mode mode, int s, int e, boolean sel) {
        String all = c.getText();
        int from = sel ? s : 0, to = sel ? e : all.length();
        String text = all.substring(from, to);
        if (text.trim().isEmpty()) { Toast.show(c, "Nothing to format"); return; }
        Language lang = languageFor(c, text);
        String core = text.trim();
        int leadLen = text.indexOf(core.charAt(0));
        String lead = text.substring(0, leadLen), trail = text.substring(leadLen + core.length());
        try {
            if (mode == Mode.COPY) { Gui.copy(Beautifier.beautify(core, lang)); Toast.show(c, "Formatted " + lang.label + " copied"); return; }
            String out = mode == Mode.BEAUTIFY ? Beautifier.beautify(core, lang) : Beautifier.minify(core, lang);
            String result = lead + out + trail;
            if (result.equals(text)) { Toast.show(c, mode == Mode.BEAUTIFY ? "Already formatted" : "Nothing to remove"); return; }
            replace(c, from, to, result, mode == Mode.BEAUTIFY ? "Before beautify" : "Before compact");
            if (sel) c.select(from, from + result.length());
            Toast.show(c, (mode == Mode.BEAUTIFY ? "Beautified as " : "Extra spaces removed (") + lang.label + (mode == Mode.BEAUTIFY ? "" : ")"));
        } catch (FormatException ex) {
            int r = JOptionPane.showConfirmDialog(c, "This " + lang.label + " has a syntax problem, so it cannot be formatted:\n\n" + ex.getMessage()
                    + "\n\nOpen 'Validate & Fix' to see and correct the problems?", "Studio Beautifier", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r == JOptionPane.YES_OPTION) validate(c, s, e, sel);
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(c, "Could not format as " + lang.label + ": " + ex, "Studio Beautifier", JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Used by the top-level Studio menu: acts on whichever text component has the keyboard focus. */
    public static void beautifyFocused() {
        java.awt.Component fo = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getPermanentFocusOwner();
        if (fo instanceof JTextComponent && ((JTextComponent) fo).isEditable()) {
            JTextComponent c = (JTextComponent) fo;
            transform(c, Mode.BEAUTIFY, c.getSelectionStart(), c.getSelectionEnd(), c.getSelectionEnd() > c.getSelectionStart());
        } else Gui.info(Gui.frame(), "Click into an editable text field or body editor first, then choose Beautify.");
    }
}
