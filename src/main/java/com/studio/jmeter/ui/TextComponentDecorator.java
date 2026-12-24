package com.studio.jmeter.ui;

import com.studio.jmeter.beautify.Beautifier;
import com.studio.jmeter.beautify.Beautifier.Language;
import com.studio.jmeter.beautify.FormatException;
import com.studio.jmeter.beautify.Json;
import com.studio.jmeter.beautify.Linter;
import com.studio.jmeter.vars.FunctionVariables;
import com.studio.jmeter.vars.VariableIndex;
import java.awt.AWTEvent;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.AWTEventListener;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;
import javax.swing.Action;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.text.AbstractDocument;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import org.apache.jmeter.gui.GuiPackage;

/**
 * Adds the "Studio" submenu to the right-click menu of every JMeter text editor and hooks keyboard shortcuts
 * (Ctrl+Z / Ctrl+Y / Ctrl+Shift+Z for Notepad-style text and JMX tree undo/redo, ${ auto-complete).
 *
 * The selection is captured when the mouse is pressed - before the editor can move the caret - so "insert variable"
 * and "parameterize" always act on exactly the text the user selected.
 */
public final class TextComponentDecorator implements AWTEventListener {
    private static final String KEY = "studio.decorated", LANG = "studio.lang",
            SEL = "studio.sel", APPLYING = TextUndoSupport.APPLYING_KEY;
    private static boolean installed;
    private static final KeyEventDispatcher UNDO_DISPATCHER = new KeyEventDispatcher() {
        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            return TextUndoSupport.handleGlobalKeyEvent(e);
        }
    };

    private enum Mode { BEAUTIFY, COMPACT, COPY }

    private TextComponentDecorator() { }

    public static synchronized void install() {
        if (installed || GuiPackage.getInstance() == null) return;
        installed = true;
        TextUndoSupport.installJMeterLifecycleHooks();
        Toolkit.getDefaultToolkit().addAWTEventListener(new TextComponentDecorator(),
                AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK | AWTEvent.FOCUS_EVENT_MASK);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(UNDO_DISPATCHER);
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
            } else if (e instanceof FocusEvent) {
                FocusEvent fe = (FocusEvent) e;
                if (fe.getID() == FocusEvent.FOCUS_GAINED && fe.getSource() instanceof JTextComponent) {
                    decorate((JTextComponent) fe.getSource());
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
        decorate(c);
        if (AutoComplete.handleKey(e)) return;
        if (!c.isEditable() || !c.isShowing() || c instanceof JPasswordField) return;
        if (e.getID() == KeyEvent.KEY_TYPED && (e.getKeyChar() == '$' || e.getKeyChar() == '{')) {
            SwingUtilities.invokeLater(new Runnable() { @Override public void run() { AutoComplete.showIfAfterDollar(c); } });
        } else if (e.getID() == KeyEvent.KEY_PRESSED) {
            if (e.getKeyCode() == KeyEvent.VK_SPACE && e.isControlDown()) {
                e.consume();
                SwingUtilities.invokeLater(new Runnable() { @Override public void run() { AutoComplete.showAtCaret(c); } });
            }
        }
    }

    // -------------------------------------------------------------- decorate
    private static void decorate(final JTextComponent c) {
        if (GuiPackage.getInstance() == null) return;
        if (c.isEditable() && !(c instanceof JPasswordField)) {
            TextUndoSupport.attach(c);
        }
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
            @Override public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                TextUndoSupport.markPopupOpened(c);
                fill(studio, c);
            }
            @Override public void popupMenuWillBecomeInvisible(PopupMenuEvent e) { }
            @Override public void popupMenuCanceled(PopupMenuEvent e) { }
        });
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
            item(b, "Validate & Fix", true, new Runnable() { public void run() { validate(c, s, e, sel); } });
        }
        JCheckBoxMenuItem wrap = new JCheckBoxMenuItem("Word Wrap", c instanceof JTextArea && ((JTextArea) c).getLineWrap());
        wrap.setEnabled(c instanceof JTextArea);
        wrap.addActionListener(new ActionListener() {
            public void actionPerformed(ActionEvent ev) { JTextArea ta = (JTextArea) c; ta.setLineWrap(!ta.getLineWrap()); ta.setWrapStyleWord(true); }
        });
        b.add(wrap);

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
            java.util.List<FunctionVariables.Entry> fnVars = FunctionVariables.discoverFromOpenPlan();
            JMenu ins = new JMenu(sel ? "Replace selection with variable" : "Insert variable at cursor");
            if (grouped.isEmpty() && fnVars.isEmpty()) { ins.setEnabled(false); }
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
            if (!fnVars.isEmpty()) {
                JMenu fm = new JMenu("Function Variables (" + fnVars.size() + ")");
                for (final FunctionVariables.Entry fe : fnVars) {
                    String previewExpr = fe.expression.length() > 48
                            ? fe.expression.substring(0, 45) + "..."
                            : fe.expression;
                    item(fm, fe.name + "   -   " + previewExpr, true, new Runnable() {
                        public void run() { insertText(c, s, e, selText, caret, fe.expression, "Insert function variable"); }
                    });
                }
                ins.add(fm);
            }
            v.add(ins);
            item(v, "Create variable", true, new Runnable() {
                public void run() {
                    if (sel) ParameterizeDialog.openFor(c, s, e, selText);
                    else ParameterizeDialog.openFor(c, caret, caret, "");
                }
            });

            // ---- Correlation (request body / editable fields)
            JMenu cm = new JMenu("Correlation");
            m.add(cm);
            item(cm, sel ? "Find & Create Correlation from selection" : "Find & Create Correlation  (select a value first)", sel,
                    new Runnable() { public void run() { CorrelationSupport.findAndCreateCorrelation(c, s, e, selText); } });
        } else {
            // ---- Correlation (response viewers)
            JMenu cm = new JMenu("Correlation");
            m.add(cm);
            item(cm, sel ? "Create Extractor from selection...  (JSON / Regex / XPath / Boundary)" : "Create Extractor...  (select a value first)", sel,
                    new Runnable() { public void run() { ExtractorDialog.open(c, s, e); } });
        }

        m.addSeparator();
        item(m, "Variable Inspector", true, new Runnable() { public void run() { VariableInspectorDialog.open(); } });
    }

    // ------------------------------------------------------------- operations

    /** Replaces exactly the captured selection (or inserts at the captured caret) with ${name}. */
    private static void insertVariable(JTextComponent c, int s, int e, String selText, int caret, String name) {
        insertText(c, s, e, selText, caret, "${" + name + "}", "Insert variable");
    }

    /** Replaces the captured selection (or inserts at caret) with an arbitrary variable/function expression. */
    private static void insertText(JTextComponent c, int s, int e, String selText, int caret, String text, String label) {
        int from, to;
        try {
            if (e > s && e <= c.getDocument().getLength() && c.getText(s, e - s).equals(selText)) { from = s; to = e; }
            else if (c.getSelectionEnd() > c.getSelectionStart()) { from = c.getSelectionStart(); to = c.getSelectionEnd(); }
            else { from = to = Math.min(caret, c.getDocument().getLength()); }
        } catch (BadLocationException ex) { return; }
        replace(c, from, to, text, label);
        c.setCaretPosition(from + text.length());
    }

    static void replace(JTextComponent c, int from, int to, String text) { replace(c, from, to, text, null); }

    /** Replaces [from,to), records an undoable edit and (when label != null) a payload-history version. */
    static void replace(JTextComponent c, int from, int to, String text, String historyLabel) {
        String before = c.getText();
        if (historyLabel != null) History.save(c, historyLabel, before);
        if (c.isEditable() && !(c instanceof JPasswordField)) {
            TextUndoSupport.attach(c);
            JmxTreeUndoManager.instance().markUserTouchedEditor();
        }
        TextUndoSupport.beginAtomicEdit(c);
        try {
            apply(c, from, to, text);
        } finally {
            TextUndoSupport.endAtomicEdit(c);
        }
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
