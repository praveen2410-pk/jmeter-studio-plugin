package com.studio.jmeter.ui;

import com.studio.jmeter.vars.VariableIndex;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.JWindow;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;

/** Variable auto-complete popup shown after typing "${" (or Ctrl+Space). Typing filters, Up/Down/Enter/Tab/Esc navigate. */
final class AutoComplete {
    private static final class Item {
        final String name, source;
        Item(String n, String s) { name = n; source = s; }
        @Override public String toString() { return name + "   -   " + source; }
    }

    private static JWindow popup;
    private static JList<Item> list;
    private static DefaultListModel<Item> model;
    private static JTextComponent target;
    private static int start;
    private static List<Item> all = new ArrayList<Item>();
    private static boolean swallowTyped;
    private static final FocusAdapter FOCUS = new FocusAdapter() { @Override public void focusLost(FocusEvent e) { close(); } };

    private AutoComplete() { }

    static boolean isActive() { return popup != null && popup.isVisible(); }

    /** Called after "$" or "{" was typed: opens when the text before the caret is "$" or "${". */
    static void showIfAfterDollar(JTextComponent c) {
        try {
            int p = c.getCaretPosition();
            if (isActive() && target == c) return;
            if (p >= 2 && c.getText(p - 2, 2).equals("${")) show(c, p - 2);
            else if (p >= 1 && c.getText(p - 1, 1).equals("$")) show(c, p - 1);
        } catch (BadLocationException ignore) { }
    }

    /** Ctrl+Space: continue an open "${", otherwise insert "${" first. */
    static void showAtCaret(JTextComponent c) {
        try {
            int p = c.getCaretPosition();
            if (p >= 2 && c.getText(p - 2, 2).equals("${")) { show(c, p - 2); return; }
            if (p >= 1 && c.getText(p - 1, 1).equals("$")) { show(c, p - 1); return; }
            TextComponentDecorator.replace(c, c.getSelectionStart(), c.getSelectionEnd(), "${");
            show(c, c.getCaretPosition() - 2);
        } catch (BadLocationException ignore) { }
    }

    /** Lists the variables that are really defined in the plan (UDV, CSV, extractors, scripts, ...). */
    static void show(JTextComponent c, int anchorPos) {
        close();
        Map<String, String> vars = new LinkedHashMap<String, String>();
        VariableIndex ix = VariableIndex.scan();
        for (VariableIndex.Def d : ix.defs) if (d.source != VariableIndex.Source.PROPERTY && !vars.containsKey(d.name)) vars.put(d.name, d.describe());
        all = new ArrayList<Item>();
        for (Map.Entry<String, String> e : vars.entrySet()) all.add(new Item(e.getKey(), e.getValue()));
        if (all.isEmpty()) { Toast.show(c, "No variables defined yet - right-click > Studio > Variables > Parameterize selection"); return; }
        Collections.sort(all, new Comparator<Item>() { public int compare(Item a, Item b) { return a.name.compareToIgnoreCase(b.name); } });
        target = c;
        start = anchorPos;
        model = new DefaultListModel<Item>();
        list = new JList<Item>(model);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(8);
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0) { list.setSelectedIndex(i); accept(); }
            }
        });
        Window w = SwingUtilities.getWindowAncestor(c);
        popup = new JWindow(w);
        popup.setFocusableWindowState(false);
        popup.add(new JScrollPane(list));
        c.addFocusListener(FOCUS);
        refresh();
        if (!isActive() && model != null && !model.isEmpty()) {
            try {
                Rectangle r = c.modelToView(anchorPos);
                Point p = new Point(r.x, r.y + r.height);
                SwingUtilities.convertPointToScreen(p, c);
                popup.setLocation(p);
            } catch (Exception ex) {
                Point p = c.getLocationOnScreen();
                popup.setLocation(p.x, p.y + c.getHeight());
            }
            popup.setSize(420, 170);
            popup.setVisible(true);
        }
    }

    private static void filter(String prefix) {
        String p = prefix.toLowerCase();
        List<Item> hits = new ArrayList<Item>();
        for (Item i : all) if (i.name.toLowerCase().contains(p)) hits.add(i);
        final String pp = p;
        Collections.sort(hits, new Comparator<Item>() {
            public int compare(Item a, Item b) {
                boolean sa = a.name.toLowerCase().startsWith(pp), sb = b.name.toLowerCase().startsWith(pp);
                if (sa != sb) return sa ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        model.clear();
        for (Item i : hits) model.addElement(i);
        if (!model.isEmpty()) list.setSelectedIndex(0);
        else close();
    }

    private static void move(int delta) {
        int n = model.getSize();
        if (n == 0) return;
        int i = Math.max(0, Math.min(n - 1, list.getSelectedIndex() + delta));
        list.setSelectedIndex(i);
        list.ensureIndexIsVisible(i);
    }

    private static void accept() {
        Item it = list == null ? null : list.getSelectedValue();
        JTextComponent c = target;
        if (it == null || c == null) { close(); return; }
        int caret = c.getCaretPosition(), anchor = start;
        close();
        try {
            int end = caret;
            if (caret < c.getDocument().getLength() && c.getText(caret, 1).equals("}")) end = caret + 1;
            String expr = "${" + it.name + "}";
            TextComponentDecorator.replace(c, anchor, end, expr);
            c.setCaretPosition(anchor + expr.length());
        } catch (BadLocationException ignore) { }
    }

    static void close() {
        if (target != null) target.removeFocusListener(FOCUS);
        if (popup != null) { popup.setVisible(false); popup.dispose(); }
        popup = null; list = null; model = null; target = null;
    }

    private static void refresh() {
        if (popup == null || target == null) return;
        try {
            int caret = target.getCaretPosition();
            if (caret <= start) { close(); return; }
            String typed = target.getText(start, caret - start);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\$(?:\\{([A-Za-z0-9_.\\-]*))?$").matcher(typed);
            if (!m.matches()) { close(); return; }
            filter(m.group(1) == null ? "" : m.group(1));
            if (model != null && !model.isEmpty() && !popup.isVisible()) {
                try {
                    Rectangle r = target.modelToView(start);
                    Point p = new Point(r.x, r.y + r.height);
                    SwingUtilities.convertPointToScreen(p, target);
                    popup.setLocation(p);
                } catch (Exception ex) { Point p = target.getLocationOnScreen(); popup.setLocation(p.x, p.y + target.getHeight()); }
                popup.setSize(420, 170);
                popup.setVisible(true);
            }
        } catch (BadLocationException ex) { close(); }
    }

    /** @return true if the event was consumed by the popup */
    static boolean handleKey(KeyEvent e) {
        if (swallowTyped && e.getID() == KeyEvent.KEY_TYPED && (e.getKeyChar() == '\n' || e.getKeyChar() == '\t')) {
            swallowTyped = false; e.consume(); return true;
        }
        if (!isActive()) return false;
        if (e.getSource() != target) { close(); return false; }
        if (e.getID() == KeyEvent.KEY_PRESSED) {
            switch (e.getKeyCode()) {
                case KeyEvent.VK_DOWN: move(1); e.consume(); return true;
                case KeyEvent.VK_UP: move(-1); e.consume(); return true;
                case KeyEvent.VK_PAGE_DOWN: move(8); e.consume(); return true;
                case KeyEvent.VK_PAGE_UP: move(-8); e.consume(); return true;
                case KeyEvent.VK_ENTER: case KeyEvent.VK_TAB: swallowTyped = true; accept(); e.consume(); return true;
                case KeyEvent.VK_ESCAPE: close(); e.consume(); return true;
                default: break;
            }
        }
        SwingUtilities.invokeLater(new Runnable() { public void run() { refresh(); } });
        return false;
    }
}
