package com.studio.jmeter.ui;

import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JPasswordField;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.event.TreeSelectionListener;
import javax.swing.event.UndoableEditEvent;
import javax.swing.event.UndoableEditListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;
import javax.swing.undo.CompoundEdit;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.tree.JMeterTreeNode;

/**
 * Provides Notepad-style per-field Undo/Redo for JMeter text inputs (with burst coalescing and
 * safe reset across tree node switches) plus global Ctrl+Z / Ctrl+Y / Ctrl+Shift+Z routing into
 * JMeter's native {@link UndoHistory}.
 */
public final class TextUndoSupport {
    static final String SESSION_KEY = "studio.textUndoSession";
    static final String APPLYING_KEY = "studio.applying";
    static final String POPUP_TIME_KEY = "studio.popupAt";
    static final int DEFAULT_TEXT_UNDO_LIMIT = 100;
    static final long BURST_GAP_MS = 750L;
    private static final long POPUP_GRACE_MS = 5000L;

    private static final AtomicInteger TREE_EPOCH = new AtomicInteger(1);
    private static WeakReference<JMeterTreeNode> lastNodeRef = new WeakReference<JMeterTreeNode>(null);
    private static final Deque<WeakReference<JTextComponent>> MAIN_TEXT_UNDO_ORDER = new ArrayDeque<WeakReference<JTextComponent>>();
    private static final Deque<WeakReference<JTextComponent>> MAIN_TEXT_REDO_ORDER = new ArrayDeque<WeakReference<JTextComponent>>();
    private static volatile boolean lifecycleInstalled;

    private TextUndoSupport() { }

    public static int currentTreeEpoch() {
        return TREE_EPOCH.get();
    }

    public static int bumpTreeEpoch() {
        synchronized (MAIN_TEXT_UNDO_ORDER) {
            MAIN_TEXT_UNDO_ORDER.clear();
            MAIN_TEXT_REDO_ORDER.clear();
        }
        return TREE_EPOCH.incrementAndGet();
    }

    static synchronized void installJMeterLifecycleHooks() {
        if (lifecycleInstalled) return;
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null) return;
        lifecycleInstalled = true;
        lastNodeRef = new WeakReference<JMeterTreeNode>(gp.getCurrentNode());

        try {
            if (gp.getMainFrame() != null && gp.getMainFrame().getTree() != null) {
                JTree tree = gp.getMainFrame().getTree();
                tree.addTreeSelectionListener(new TreeSelectionListener() {
                    @Override public void valueChanged(TreeSelectionEvent e) {
                        syncEpochWithGuiPackage(true);
                    }
                });
            }
        } catch (Throwable ignore) { }

        try {
            ActionRouter router = ActionRouter.getInstance();
            ActionListener bump = new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    bumpTreeEpoch();
                    GuiPackage g = GuiPackage.getInstance();
                    lastNodeRef = new WeakReference<JMeterTreeNode>(g != null ? g.getCurrentNode() : null);
                }
            };
            router.addPostActionListener(org.apache.jmeter.gui.action.UndoCommand.class, bump);
            router.addPostActionListener(org.apache.jmeter.gui.action.EditCommand.class, bump);
            router.addPostActionListener(org.apache.jmeter.gui.action.Load.class, bump);
            router.addPostActionListener(org.apache.jmeter.gui.action.Close.class, bump);
        } catch (Throwable ignore) { }
    }

    static void syncEpochWithGuiPackage(boolean forceBumpIfSame) {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null) return;
        JMeterTreeNode cur = gp.getCurrentNode();
        JMeterTreeNode prev = lastNodeRef.get();
        if (cur != prev || forceBumpIfSame) {
            lastNodeRef = new WeakReference<JMeterTreeNode>(cur);
            bumpTreeEpoch();
        }
    }

    public static Session attach(JTextComponent c) {
        if (c == null) return null;
        if (isRSyntaxTextArea(c)) {
            attachRSyntaxTracker(c);
            return null;
        }
        Object existing = c.getClientProperty(SESSION_KEY);
        if (existing instanceof Session) return (Session) existing;
        uninstallJorphanUndo(c);
        Session session = new Session(c);
        c.putClientProperty(SESSION_KEY, session);
        return session;
    }

    private static void attachRSyntaxTracker(final JTextComponent c) {
        final String key = "studio.rtaUndoTracked";
        if (Boolean.TRUE.equals(c.getClientProperty(key))) return;
        c.putClientProperty(key, Boolean.TRUE);
        UndoableEditListener l = new UndoableEditListener() {
            @Override public void undoableEditHappened(UndoableEditEvent e) {
                if (c.isShowing() && c.isFocusOwner() && !Boolean.TRUE.equals(c.getClientProperty(APPLYING_KEY))) {
                    recordMainTextStep(c);
                }
            }
        };
        if (c.getDocument() != null) c.getDocument().addUndoableEditListener(l);
        c.addPropertyChangeListener("document", new PropertyChangeListener() {
            @Override public void propertyChange(PropertyChangeEvent evt) {
                if (evt.getOldValue() instanceof Document) {
                    ((Document) evt.getOldValue()).removeUndoableEditListener(l);
                }
                if (evt.getNewValue() instanceof Document) {
                    ((Document) evt.getNewValue()).addUndoableEditListener(l);
                }
            }
        });
    }

    public static Session sessionOf(JTextComponent c) {
        if (c == null || isRSyntaxTextArea(c)) return null;
        Object existing = c.getClientProperty(SESSION_KEY);
        return existing instanceof Session ? (Session) existing : attach(c);
    }

    static void markPopupOpened(JTextComponent c) {
        if (c != null) c.putClientProperty(POPUP_TIME_KEY, Long.valueOf(System.currentTimeMillis()));
    }

    /** Handles global Ctrl+Z / Ctrl+Y / Ctrl+Shift+Z key events. Returns true if consumed. */
    public static boolean handleGlobalKeyEvent(KeyEvent e) {
        if (e == null || e.getID() != KeyEvent.KEY_PRESSED) return false;
        if (AutoComplete.isActive()) return false;

        boolean primaryMod = (e.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK)) != 0;
        boolean alt = (e.getModifiersEx() & (InputEvent.ALT_DOWN_MASK | InputEvent.ALT_GRAPH_DOWN_MASK)) != 0;
        if (!primaryMod || alt) return false;

        boolean isUndo = e.getKeyCode() == KeyEvent.VK_Z && !e.isShiftDown();
        boolean isRedo = (e.getKeyCode() == KeyEvent.VK_Y && !e.isShiftDown())
                || (e.getKeyCode() == KeyEvent.VK_Z && e.isShiftDown());
        if (!isUndo && !isRedo) return false;

        Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (focus == null && e.getSource() instanceof Component) {
            focus = (Component) e.getSource();
        }
        return dispatchUndoRedoForTarget(focus, isUndo);
    }

    static void recordMainTextStep(JTextComponent c) {
        if (c == null || !isInsideMainFrame(c)) return;
        synchronized (MAIN_TEXT_UNDO_ORDER) {
            MAIN_TEXT_UNDO_ORDER.addLast(new WeakReference<JTextComponent>(c));
            MAIN_TEXT_REDO_ORDER.clear();
        }
        JmxTreeUndoManager.instance().markTextEdited();
        JmxTreeUndoManager.instance().refreshToolbarButtons();
    }

    static boolean canUndoMainText() {
        synchronized (MAIN_TEXT_UNDO_ORDER) {
            for (WeakReference<JTextComponent> ref : MAIN_TEXT_UNDO_ORDER) {
                JTextComponent c = ref.get();
                if (c != null && c.isEditable() && isInsideMainFrame(c) && canComponentUndo(c)) return true;
            }
        }
        return false;
    }

    static boolean canRedoMainText() {
        synchronized (MAIN_TEXT_UNDO_ORDER) {
            for (WeakReference<JTextComponent> ref : MAIN_TEXT_REDO_ORDER) {
                JTextComponent c = ref.get();
                if (c != null && c.isEditable() && isInsideMainFrame(c) && canComponentRedo(c)) return true;
            }
        }
        return false;
    }

    static boolean undoOrRedoMainText(boolean isUndo) {
        synchronized (MAIN_TEXT_UNDO_ORDER) {
            Deque<WeakReference<JTextComponent>> from = isUndo ? MAIN_TEXT_UNDO_ORDER : MAIN_TEXT_REDO_ORDER;
            Deque<WeakReference<JTextComponent>> to = isUndo ? MAIN_TEXT_REDO_ORDER : MAIN_TEXT_UNDO_ORDER;
            while (!from.isEmpty()) {
                JTextComponent c = from.removeLast().get();
                if (c == null || !c.isEditable() || !isInsideMainFrame(c)) continue;
                if (performComponentUndoRedo(c, isUndo)) {
                    to.addLast(new WeakReference<JTextComponent>(c));
                    if (!c.isFocusOwner()) {
                        c.requestFocusInWindow();
                    }
                    if (isUndo) {
                        JmxTreeUndoManager.instance().clearTextEditedIfClean();
                    } else {
                        JmxTreeUndoManager.instance().markTextEdited();
                    }
                    JmxTreeUndoManager.instance().refreshToolbarButtons();
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean canComponentUndo(JTextComponent c) {
        if (isRSyntaxTextArea(c)) return canRSyntaxUndo(c);
        Session s = sessionOf(c);
        return s != null && s.canUndo();
    }

    private static boolean canComponentRedo(JTextComponent c) {
        if (isRSyntaxTextArea(c)) return canRSyntaxRedo(c);
        Session s = sessionOf(c);
        return s != null && s.canRedo();
    }

    private static boolean performComponentUndoRedo(JTextComponent c, boolean isUndo) {
        if (isRSyntaxTextArea(c)) {
            if (isUndo ? !canRSyntaxUndo(c) : !canRSyntaxRedo(c)) return false;
            invokeVoid(c, isUndo ? "undoLastAction" : "redoLastAction");
            return true;
        }
        Session s = attach(c);
        if (s != null && (isUndo ? s.undo() : s.redo())) {
            return true;
        }
        return false;
    }

    static boolean dispatchUndoRedoForTarget(Component focus, boolean isUndo) {
        if (focus instanceof JTextComponent) {
            JTextComponent c = (JTextComponent) focus;
            if (c.isEditable() && !(c instanceof JPasswordField)) {
                if (isRSyntaxTextArea(c)) {
                    boolean canRta = isUndo ? canRSyntaxUndo(c) : canRSyntaxRedo(c);
                    if (canRta) {
                        if (isInsideMainFrame(c)) {
                            synchronized (MAIN_TEXT_UNDO_ORDER) {
                                Deque<WeakReference<JTextComponent>> from = isUndo ? MAIN_TEXT_UNDO_ORDER : MAIN_TEXT_REDO_ORDER;
                                Deque<WeakReference<JTextComponent>> to = isUndo ? MAIN_TEXT_REDO_ORDER : MAIN_TEXT_UNDO_ORDER;
                                removeLastRef(from, c);
                                to.addLast(new WeakReference<JTextComponent>(c));
                            }
                            SwingUtilities.invokeLater(new Runnable() {
                                @Override public void run() {
                                    if (isUndo) {
                                        JmxTreeUndoManager.instance().clearTextEditedIfClean();
                                    } else {
                                        JmxTreeUndoManager.instance().markTextEdited();
                                    }
                                    JmxTreeUndoManager.instance().refreshToolbarButtons();
                                }
                            });
                        }
                        return false; // Let RSyntaxTextArea perform its native undo/redo once
                    }
                } else {
                    Session s = attach(c);
                    if (s != null && (isUndo ? s.undo() : s.redo())) {
                        if (isInsideMainFrame(c)) {
                            synchronized (MAIN_TEXT_UNDO_ORDER) {
                                Deque<WeakReference<JTextComponent>> from = isUndo ? MAIN_TEXT_UNDO_ORDER : MAIN_TEXT_REDO_ORDER;
                                Deque<WeakReference<JTextComponent>> to = isUndo ? MAIN_TEXT_REDO_ORDER : MAIN_TEXT_UNDO_ORDER;
                                removeLastRef(from, c);
                                to.addLast(new WeakReference<JTextComponent>(c));
                            }
                            if (isUndo) {
                                JmxTreeUndoManager.instance().clearTextEditedIfClean();
                            } else {
                                JmxTreeUndoManager.instance().markTextEdited();
                            }
                            JmxTreeUndoManager.instance().refreshToolbarButtons();
                        }
                        return true;
                    }
                }
            }
        }

        if (focus instanceof JTable && ((JTable) focus).isEditing()) {
            return false;
        }

        if (isInsideMainFrame(focus)) {
            if (undoOrRedoMainText(isUndo)) {
                return true;
            }
            return performTreeUndoRedo(isUndo);
        }
        return false;
    }

    private static void removeLastRef(Deque<WeakReference<JTextComponent>> deque, JTextComponent target) {
        java.util.Iterator<WeakReference<JTextComponent>> it = deque.descendingIterator();
        while (it.hasNext()) {
            JTextComponent c = it.next().get();
            if (c == null || c == target) {
                it.remove();
                if (c == target) break;
            }
        }
    }

    static boolean performTreeUndoRedo(boolean isUndo) {
        JmxTreeUndoManager mgr = JmxTreeUndoManager.instance();
        if (!mgr.isEnabled()) return false;
        boolean ok = isUndo ? mgr.undo() : mgr.redo();
        if (ok) {
            bumpTreeEpoch();
            GuiPackage gp = GuiPackage.getInstance();
            lastNodeRef = new WeakReference<JMeterTreeNode>(gp != null ? gp.getCurrentNode() : null);
        }
        return ok;
    }

    private static boolean isInsideMainFrame(Component c) {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getMainFrame() == null) return false;
        if (c == null) return gp.getMainFrame().isActive();
        Window w = c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
        return w == gp.getMainFrame();
    }

    // ------------------------------------------------------------------ RTextArea reflection

    static boolean isRSyntaxTextArea(Component c) {
        for (Class<?> cls = c != null ? c.getClass() : null; cls != null; cls = cls.getSuperclass()) {
            String name = cls.getName();
            if ("org.fife.ui.rtextarea.RTextArea".equals(name)
                    || "org.fife.ui.rsyntaxtextarea.RSyntaxTextArea".equals(name)) {
                return true;
            }
        }
        return false;
    }

    static void beginAtomicEdit(JTextComponent c) {
        if (c == null) return;
        if (isRSyntaxTextArea(c)) {
            invokeVoid(c, "beginAtomicEdit");
            return;
        }
        Session s = sessionOf(c);
        if (s != null) s.beginAtomic();
    }

    static void endAtomicEdit(JTextComponent c) {
        if (c == null) return;
        if (isRSyntaxTextArea(c)) {
            invokeVoid(c, "endAtomicEdit");
            if (canRSyntaxUndo(c)) {
                recordMainTextStep(c);
            }
            return;
        }
        Session s = sessionOf(c);
        if (s != null) s.endAtomic();
    }

    static boolean canRSyntaxUndo(JTextComponent c) {
        return invokeBoolean(c, "canUndo");
    }

    static boolean canRSyntaxRedo(JTextComponent c) {
        return invokeBoolean(c, "canRedo");
    }

    private static void invokeVoid(Object target, String method) {
        if (target == null) return;
        try {
            Method m = target.getClass().getMethod(method);
            m.invoke(target);
        } catch (Exception ignore) { }
    }

    private static boolean invokeBoolean(Object target, String method) {
        if (target == null) return false;
        try {
            Method m = target.getClass().getMethod(method);
            Object r = m.invoke(target);
            return Boolean.TRUE.equals(r);
        } catch (Exception ex) {
            return false;
        }
    }

    private static void uninstallJorphanUndo(JTextComponent c) {
        try {
            Class<?> ui = Class.forName("org.apache.jorphan.gui.ui.TextComponentUI");
            Method m = ui.getMethod("uninstallUndo", JTextComponent.class);
            m.invoke(null, c);
        } catch (Throwable ignore) { }
    }

    // ------------------------------------------------------------------ per-field session

    public static final class Session {
        private final WeakReference<JTextComponent> compRef;
        private final UndoManager manager = new UndoManager();
        private Document boundDoc;
        private int epoch;
        private CompoundEdit activeBurst;
        private CompoundEdit atomicEdit;
        private boolean atomicEditAdded;
        private int atomicDepth;
        private long lastEditMs;
        private boolean lastInsert;
        private int lastOffset;
        private boolean lastEndedWord;
        private boolean applyingSelf;

        private final UndoableEditListener editListener = new UndoableEditListener() {
            @Override public void undoableEditHappened(UndoableEditEvent e) {
                onUndoableEdit(e);
            }
        };

        private final PropertyChangeListener docPropListener = new PropertyChangeListener() {
            @Override public void propertyChange(PropertyChangeEvent evt) {
                if ("document".equals(evt.getPropertyName())) {
                    JTextComponent c = compRef.get();
                    if (c != null) {
                        rebindDocument(c.getDocument());
                        reset();
                    }
                }
            }
        };

        Session(JTextComponent c) {
            this.compRef = new WeakReference<JTextComponent>(c);
            this.epoch = TREE_EPOCH.get();
            this.manager.setLimit(DEFAULT_TEXT_UNDO_LIMIT);
            rebindDocument(c.getDocument());
            c.addPropertyChangeListener("document", docPropListener);
        }

        private void rebindDocument(Document doc) {
            if (boundDoc != null) {
                boundDoc.removeUndoableEditListener(editListener);
            }
            boundDoc = doc;
            if (boundDoc != null) {
                boundDoc.addUndoableEditListener(editListener);
            }
        }

        public synchronized void reset() {
            activeBurst = null;
            atomicEdit = null;
            atomicEditAdded = false;
            atomicDepth = 0;
            manager.discardAllEdits();
            lastEditMs = 0L;
            lastEndedWord = false;
            epoch = TREE_EPOCH.get();
        }

        public synchronized void beginAtomic() {
            if (atomicDepth++ == 0) {
                endBurst();
                atomicEdit = new CompoundEdit();
                atomicEditAdded = false;
            }
        }

        public synchronized void endAtomic() {
            if (atomicDepth > 0 && --atomicDepth == 0 && atomicEdit != null) {
                atomicEdit.end();
                atomicEdit = null;
                atomicEditAdded = false;
            }
        }

        public synchronized void endBurst() {
            if (activeBurst != null) {
                activeBurst.end();
                activeBurst = null;
            }
        }

        public synchronized boolean canUndo() {
            JTextComponent c = compRef.get();
            if (c == null) return false;
            syncEpoch(c);
            endBurst();
            return manager.canUndo();
        }

        public synchronized boolean canRedo() {
            JTextComponent c = compRef.get();
            if (c == null) return false;
            syncEpoch(c);
            endBurst();
            return manager.canRedo();
        }

        public synchronized boolean undo() {
            JTextComponent c = compRef.get();
            if (c == null) return false;
            syncEpoch(c);
            endBurst();
            if (!manager.canUndo()) return false;
            applyingSelf = true;
            try {
                manager.undo();
                return true;
            } catch (CannotUndoException ex) {
                return false;
            } finally {
                applyingSelf = false;
            }
        }

        public synchronized boolean redo() {
            JTextComponent c = compRef.get();
            if (c == null) return false;
            syncEpoch(c);
            endBurst();
            if (!manager.canRedo()) return false;
            applyingSelf = true;
            try {
                manager.redo();
                return true;
            } catch (CannotRedoException ex) {
                return false;
            } finally {
                applyingSelf = false;
            }
        }

        private void syncEpoch(JTextComponent c) {
            syncEpochWithGuiPackage(false);
            int cur = TREE_EPOCH.get();
            if (epoch != cur) {
                reset();
            }
        }

        private synchronized void onUndoableEdit(UndoableEditEvent e) {
            if (applyingSelf || e == null || e.getEdit() == null) return;
            JTextComponent c = compRef.get();
            if (c == null) return;

            syncEpochWithGuiPackage(false);
            int cur = TREE_EPOCH.get();
            boolean applying = Boolean.TRUE.equals(c.getClientProperty(APPLYING_KEY));
            boolean userDriven = !c.isShowing() || c.isFocusOwner() || applying || isRecentPopup(c);

            if (epoch != cur) {
                reset();
                if (!userDriven) return;
            } else if (!userDriven) {
                // Programmatic panel update while unfocused (e.g., Clear or JMeter internal sync)
                reset();
                return;
            }

            recordEdit(c, e.getEdit(), applying);
        }

        private void recordEdit(JTextComponent c, UndoableEdit edit, boolean atomic) {
            if (atomicEdit != null && atomicEdit.isInProgress()) {
                atomicEdit.addEdit(edit);
                if (!atomicEditAdded) {
                    manager.addEdit(atomicEdit);
                    atomicEditAdded = true;
                    recordMainTextStep(c);
                }
                lastEditMs = 0L;
                lastEndedWord = false;
                return;
            }
            if (!atomic && edit instanceof DocumentEvent) {
                DocumentEvent de = (DocumentEvent) edit;
                DocumentEvent.EventType type = de.getType();
                int len = de.getLength();
                int off = de.getOffset();
                if (len == 1 && (type == DocumentEvent.EventType.INSERT || type == DocumentEvent.EventType.REMOVE)) {
                    boolean isInsert = type == DocumentEvent.EventType.INSERT;
                    long now = System.currentTimeMillis();
                    char ch = 0;
                    if (isInsert) {
                        try {
                            String s = c.getDocument().getText(off, 1);
                            if (!s.isEmpty()) ch = s.charAt(0);
                        } catch (BadLocationException ignore) { }
                    }
                    boolean cont = activeBurst != null
                            && activeBurst.isInProgress()
                            && isInsert == lastInsert
                            && (now - lastEditMs) <= BURST_GAP_MS
                            && (isInsert ? off == lastOffset + 1 : (off == lastOffset || off == lastOffset - 1))
                            && !(isInsert && lastEndedWord);
                    if (!cont) {
                        endBurst();
                        activeBurst = new CompoundEdit();
                        activeBurst.addEdit(edit);
                        manager.addEdit(activeBurst);
                        recordMainTextStep(c);
                    } else {
                        activeBurst.addEdit(edit);
                    }
                    lastEditMs = now;
                    lastInsert = isInsert;
                    lastOffset = off;
                    lastEndedWord = isInsert && Character.isWhitespace(ch);
                    return;
                }
            }

            endBurst();
            manager.addEdit(edit);
            if (atomicEdit == null) {
                recordMainTextStep(c);
            }
            lastEditMs = 0L;
            lastEndedWord = false;
        }

        private static boolean isRecentPopup(JTextComponent c) {
            Object ts = c.getClientProperty(POPUP_TIME_KEY);
            return (ts instanceof Long) && (System.currentTimeMillis() - ((Long) ts).longValue()) <= POPUP_GRACE_MS;
        }
    }
}
