package com.studio.jmeter.ui;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.Deque;
import javax.swing.JButton;
import javax.swing.JToolBar;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.TreeModelEvent;
import javax.swing.event.TreeModelListener;
import org.apache.jmeter.engine.TreeCloner;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.TreeState;
import org.apache.jmeter.gui.UndoHistory;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.action.UndoCommand;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.gui.util.JMeterToolBar;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.TestElementProperty;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jorphan.collections.HashTree;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Clean action-by-action Undo/Redo manager for JMeter's Test Plan tree.
 * Replaces JMeter's {@link UndoHistory} listener so phantom {@code updateCurrentNode()} checksum
 * diffs never block undoing newly added elements or wipe the Redo stack, while driving both
 * JMeter's native toolbar Undo/Redo buttons and global Ctrl+Z / Ctrl+Y shortcuts.
 */
public final class JmxTreeUndoManager {
    private static final Logger log = LoggerFactory.getLogger(JmxTreeUndoManager.class);
    private static final JmxTreeUndoManager INSTANCE = new JmxTreeUndoManager();

    private static final class Snapshot {
        final HashTree tree;
        final TreeState treeState;
        final boolean dirty;
        final String fingerprint;

        Snapshot(HashTree tree, TreeState treeState, boolean dirty, String fingerprint) {
            this.tree = tree;
            this.treeState = treeState;
            this.dirty = dirty;
            this.fingerprint = fingerprint;
        }
    }

    private final Deque<Snapshot> undoStack = new ArrayDeque<Snapshot>();
    private final Deque<Snapshot> redoStack = new ArrayDeque<Snapshot>();
    private Snapshot current;
    private String cleanFingerprint;

    private volatile boolean installed;
    private boolean suppressing;
    private boolean recordScheduled;
    private boolean pendingStructuralChange;
    private boolean userTouchedNonText;
    private boolean userTouchedText;
    private int maxHistory = StudioUndoBootstrapCommand.DEFAULT_UNDO_SIZE;

    private JButton undoBtn;
    private JButton redoBtn;

    private JmxTreeUndoManager() { }

    public static JmxTreeUndoManager instance() {
        return INSTANCE;
    }

    public static void install() {
        INSTANCE.installInternal();
    }

    private synchronized void installInternal() {
        if (installed) return;
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) return;
        installed = true;

        maxHistory = JMeterUtils.getPropDefault(
                StudioUndoBootstrapCommand.PROP_UNDO_SIZE,
                StudioUndoBootstrapCommand.DEFAULT_UNDO_SIZE);
        if (maxHistory <= 0) {
            return;
        }

        JMeterTreeModel model = gp.getTreeModel();
        detachJMeterUndoHistory(model);
        attachTreeListener(model);
        attachActionRouterHooks();
        attachEditorTouchTracker();
        hijackToolbarButtons();
        resetBaseline();
    }

    public synchronized void resetForCurrentPlan() {
        if (!isEnabled()) return;
        resetBaseline();
    }

    public synchronized boolean isEnabled() {
        return maxHistory > 0;
    }

    public synchronized boolean canUndo() {
        flushPendingSync();
        return (isEnabled() && !undoStack.isEmpty()) || TextUndoSupport.canUndoMainText();
    }

    public synchronized boolean canRedo() {
        flushPendingSync();
        return (isEnabled() && !redoStack.isEmpty()) || TextUndoSupport.canRedoMainText();
    }

    public synchronized boolean undo() {
        flushPendingSync();
        if (!isEnabled() || undoStack.isEmpty()) return false;
        Snapshot target = undoStack.removeLast();
        if (current != null) {
            pushBounded(redoStack, current);
        }
        if (!restoreSnapshot(target)) {
            return false;
        }
        current = target;
        clearEditorTouched();
        refreshToolbarButtons();
        return true;
    }

    public synchronized boolean redo() {
        flushPendingSync();
        if (!isEnabled() || redoStack.isEmpty()) return false;
        Snapshot target = redoStack.removeLast();
        if (current != null) {
            pushBounded(undoStack, current);
        }
        if (!restoreSnapshot(target)) {
            return false;
        }
        current = target;
        clearEditorTouched();
        refreshToolbarButtons();
        return true;
    }

    synchronized void markUserTouchedEditor() {
        userTouchedNonText = true;
    }

    synchronized void markTextEdited() {
        userTouchedText = true;
    }

    synchronized void clearTextEditedIfClean() {
        if (!TextUndoSupport.canUndoMainText()) {
            userTouchedText = false;
        }
    }

    private boolean isEditorTouched() {
        return userTouchedNonText || userTouchedText;
    }

    private void clearEditorTouched() {
        userTouchedNonText = false;
        userTouchedText = false;
    }

    public synchronized boolean recordNowIfChanged(boolean structural) {
        if (!isEnabled() || suppressing) return false;
        if (structural) pendingStructuralChange = true;
        return commitPendingChange();
    }

    private void detachJMeterUndoHistory(JMeterTreeModel model) {
        for (TreeModelListener l : model.getTreeModelListeners()) {
            if (l instanceof UndoHistory) {
                model.removeTreeModelListener(l);
            }
        }
    }

    private void attachTreeListener(JMeterTreeModel model) {
        model.addTreeModelListener(new TreeModelListener() {
            @Override public void treeNodesInserted(TreeModelEvent e) {
                scheduleRecord(true);
            }

            @Override public void treeNodesRemoved(TreeModelEvent e) {
                scheduleRecord(true);
            }

            @Override public void treeStructureChanged(TreeModelEvent e) {
                scheduleRecord(true);
            }

            @Override public void treeNodesChanged(TreeModelEvent e) {
                if (suppressing) return;
                // Only record node property changes when user actually edited the panel or fingerprint changed
                scheduleRecord(false);
            }
        });
    }

    private static JMeterTreeNode currentTopPlanNode() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) return null;
        Object rootObj = gp.getTreeModel().getRoot();
        if (!(rootObj instanceof JMeterTreeNode)) return null;
        JMeterTreeNode root = (JMeterTreeNode) rootObj;
        if (root.getChildCount() < 1) return null;
        Object first = root.getChildAt(0);
        return first instanceof JMeterTreeNode ? (JMeterTreeNode) first : null;
    }

    private void registerPlanResetHooks(ActionRouter router, String className) {
        try {
            Class<?> cmdClass = Class.forName(className);
            final JMeterTreeNode[] prePlanNode = new JMeterTreeNode[1];
            router.addPreActionListener(cmdClass, new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    prePlanNode[0] = currentTopPlanNode();
                }
            });
            router.addPostActionListener(cmdClass, new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    final JMeterTreeNode before = prePlanNode[0];
                    prePlanNode[0] = null;
                    SwingUtilities.invokeLater(new Runnable() {
                        @Override public void run() {
                            JMeterTreeNode after = currentTopPlanNode();
                            if (after != before) {
                                resetBaseline();
                            }
                        }
                    });
                }
            });
        } catch (Throwable ignore) { }
    }

    private void attachActionRouterHooks() {
        try {
            ActionRouter router = ActionRouter.getInstance();
            registerPlanResetHooks(router, "org.apache.jmeter.gui.action.Load");
            registerPlanResetHooks(router, "org.apache.jmeter.gui.action.LoadRecentProject");
            registerPlanResetHooks(router, "org.apache.jmeter.gui.action.LoadDraggedFile");
            registerPlanResetHooks(router, "org.apache.jmeter.gui.action.Close");

            router.addPostActionListener(org.apache.jmeter.gui.action.EditCommand.class, new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    if (isEditorTouched()) {
                        recordNowIfChanged(false);
                    } else {
                        flushPendingSync();
                    }
                    clearEditorTouched();
                }
            });

            router.addPostActionListener(org.apache.jmeter.gui.action.EnableComponent.class, new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    scheduleRecord(true);
                }
            });

            router.addPreActionListener(org.apache.jmeter.gui.action.Save.class, new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    if (isEditorTouched() && recordNowIfChanged(false)) {
                        TextUndoSupport.bumpTreeEpoch();
                    }
                }
            });
            router.addPostActionListener(org.apache.jmeter.gui.action.Save.class, new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    clearEditorTouched();
                    GuiPackage gp = GuiPackage.getInstance();
                    if (gp != null && !gp.isDirty()) {
                        Snapshot saved = captureSnapshot();
                        if (saved != null) {
                            cleanFingerprint = saved.fingerprint;
                            if (current != null && !saved.fingerprint.equals(current.fingerprint)) {
                                pushBounded(undoStack, current);
                            }
                            current = saved;
                            refreshToolbarButtons();
                        }
                    }
                }
            });
        } catch (Throwable t) {
            log.debug("Could not install ActionRouter undo hooks: {}", t.getMessage());
        }
    }

    private void attachEditorTouchTracker() {
        Toolkit.getDefaultToolkit().addAWTEventListener(new AWTEventListener() {
            @Override public void eventDispatched(AWTEvent event) {
                if (suppressing) return;
                Object src = event.getSource();
                if (!(src instanceof Component)) return;
                Component comp = (Component) src;
                if (event instanceof KeyEvent) {
                    KeyEvent ke = (KeyEvent) event;
                    if (ke.getID() != KeyEvent.KEY_TYPED && ke.getID() != KeyEvent.KEY_PRESSED) return;
                    if (ke.isControlDown() || ke.isMetaDown() || ke.isAltDown()) return;
                    if (isInsideElementGui(comp) && isInteractiveNonTextControl(comp)) {
                        userTouchedNonText = true;
                    }
                } else if (event instanceof MouseEvent) {
                    MouseEvent me = (MouseEvent) event;
                    if (me.getID() == MouseEvent.MOUSE_RELEASED
                            && isInsideElementGui(comp)
                            && isInteractiveNonTextControl(comp)) {
                        userTouchedNonText = true;
                    }
                }
            }
        }, AWTEvent.KEY_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK);
    }

    private static boolean isInteractiveNonTextControl(Component c) {
        if (c == null) return false;
        if (SwingUtilities.getAncestorOfClass(javax.swing.JTable.class, c) != null) return true;
        if (c instanceof javax.swing.text.JTextComponent) return false;
        return c instanceof javax.swing.AbstractButton
                || c instanceof javax.swing.JComboBox
                || c instanceof javax.swing.JTable
                || c instanceof javax.swing.JList
                || c instanceof javax.swing.JSpinner
                || c instanceof javax.swing.JSlider
                || SwingUtilities.getAncestorOfClass(javax.swing.JComboBox.class, c) != null
                || SwingUtilities.getAncestorOfClass(javax.swing.JSpinner.class, c) != null;
    }

    private static boolean isInsideElementGui(Component c) {
        if (c == null || c instanceof JTree) return false;
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getMainFrame() == null) return false;
        if (SwingUtilities.getWindowAncestor(c) != gp.getMainFrame()) return false;
        return SwingUtilities.getAncestorOfClass(JMeterGUIComponent.class, c) != null;
    }

    private void hijackToolbarButtons() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getMainFrame() == null) return;
        JToolBar tb = findToolBar(gp.getMainFrame());
        if (tb == null) return;

        undoBtn = findButtonByCommand(tb, "undo");
        redoBtn = findButtonByCommand(tb, "redo");

        if (undoBtn != null) {
            for (ActionListener l : undoBtn.getActionListeners()) {
                undoBtn.removeActionListener(l);
            }
            undoBtn.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    performToolbarUndoRedo(true);
                }
            });
        }
        if (redoBtn != null) {
            for (ActionListener l : redoBtn.getActionListeners()) {
                redoBtn.removeActionListener(l);
            }
            redoBtn.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    performToolbarUndoRedo(false);
                }
            });
        }
        refreshToolbarButtons();
    }

    /** Executes toolbar Undo/Redo: undoes/redoes active field text edits first, then tree edits. */
    public boolean performToolbarUndoRedo(boolean isUndo) {
        if (TextUndoSupport.undoOrRedoMainText(isUndo)) {
            return true;
        }
        return isUndo ? undo() : redo();
    }

    private synchronized void scheduleRecord(boolean structural) {
        if (!isEnabled() || suppressing) return;
        if (structural) pendingStructuralChange = true;
        if (recordScheduled) return;
        recordScheduled = true;
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() {
                commitPendingChange();
            }
        });
    }

    private synchronized void flushPendingSync() {
        if (recordScheduled || pendingStructuralChange) {
            commitPendingChange();
        }
    }

    private synchronized boolean commitPendingChange() {
        recordScheduled = false;
        boolean structural = pendingStructuralChange;
        pendingStructuralChange = false;
        if (!isEnabled() || suppressing) return false;
        if (!structural && !isEditorTouched()) {
            // Ignore phantom treeNodesChanged fired by JMeter's updateCurrentNode() on node switch
            return false;
        }
        Snapshot next = captureSnapshot();
        if (next == null) return false;
        if (current != null && next.fingerprint.equals(current.fingerprint)) {
            return false;
        }
        if (current != null) {
            pushBounded(undoStack, current);
        }
        redoStack.clear();
        current = next;
        clearEditorTouched();
        refreshToolbarButtons();
        return true;
    }

    private synchronized void resetBaseline() {
        undoStack.clear();
        redoStack.clear();
        pendingStructuralChange = false;
        recordScheduled = false;
        clearEditorTouched();
        current = captureSnapshot();
        GuiPackage gp = GuiPackage.getInstance();
        cleanFingerprint = (current != null && (gp == null || !gp.isDirty())) ? current.fingerprint : null;
        refreshToolbarButtons();
    }

    private Snapshot captureSnapshot() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) return null;
        JMeterTreeModel model = gp.getTreeModel();
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        if (root == null || root.getChildCount() < 1) return null;
        try {
            HashTree full = model.getCurrentSubTree(root);
            Object[] topKeys = full.getArray();
            if (topKeys == null || topKeys.length == 0) return null;
            HashTree planTree = (HashTree) full.getTree(topKeys[0]).clone();
            HashTree cloned = UndoCommand.convertAndCloneSubTree(planTree);
            TreeState ts = gp.getMainFrame() != null ? TreeState.from(gp) : null;
            String fp = fingerprint(cloned);
            return new Snapshot(cloned, ts, gp.isDirty(), fp);
        } catch (Exception ex) {
            log.debug("Could not capture tree undo snapshot: {}", ex.getMessage());
            return null;
        }
    }

    private boolean restoreSnapshot(Snapshot s) {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null || s == null || s.tree == null) return false;
        suppressing = true;
        try {
            String planFile = gp.getTestPlanFile();
            HashTree copy = cloneTree(s.tree);
            JMeterTreeModel model = gp.getTreeModel();
            model.clearTestPlan();
            model.addSubTree(copy, (JMeterTreeNode) model.getRoot());
            if (planFile != null) {
                gp.setTestPlanFile(planFile);
            }
            if (s.treeState != null && gp.getMainFrame() != null) {
                s.treeState.restore(gp);
            }
            boolean dirty = cleanFingerprint != null ? !cleanFingerprint.equals(s.fingerprint) : s.dirty;
            gp.setDirty(dirty);
            gp.updateCurrentGui();
            if (gp.getMainFrame() != null) {
                gp.getMainFrame().repaint();
            }
            TextUndoSupport.bumpTreeEpoch();
            if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == null
                    && gp.getMainFrame() != null && gp.getMainFrame().getTree() != null) {
                gp.getMainFrame().getTree().requestFocusInWindow();
            }
            return true;
        } catch (Exception ex) {
            log.warn("Could not restore JMX undo snapshot: {}", ex.getMessage());
            return false;
        } finally {
            suppressing = false;
        }
    }

    void refreshToolbarButtons() {
        final boolean u = (isEnabled() && !undoStack.isEmpty()) || TextUndoSupport.canUndoMainText();
        final boolean r = (isEnabled() && !redoStack.isEmpty()) || TextUndoSupport.canRedoMainText();
        Runnable task = new Runnable() {
            @Override public void run() {
                if (undoBtn != null) undoBtn.setEnabled(u);
                if (redoBtn != null) redoBtn.setEnabled(r);
                GuiPackage gp = GuiPackage.getInstance();
                if (gp != null && gp.getMainFrame() != null) {
                    JToolBar tb = findToolBar(gp.getMainFrame());
                    if (tb instanceof JMeterToolBar) {
                        ((JMeterToolBar) tb).updateUndoRedoIcons(u, r);
                    }
                }
            }
        };
        if (SwingUtilities.isEventDispatchThread()) task.run();
        else SwingUtilities.invokeLater(task);
    }

    private void pushBounded(Deque<Snapshot> stack, Snapshot item) {
        stack.addLast(item);
        while (stack.size() > maxHistory) {
            stack.removeFirst();
        }
    }

    private static HashTree cloneTree(HashTree tree) {
        TreeCloner cloner = new TreeCloner(false);
        tree.traverse(cloner);
        return cloner.getClonedTree();
    }

    private static String fingerprint(HashTree tree) {
        StringBuilder sb = new StringBuilder(512);
        appendTreeFingerprint(tree, sb);
        return sb.toString();
    }

    private static void appendTreeFingerprint(HashTree tree, StringBuilder sb) {
        if (tree == null) return;
        for (Object key : tree.list()) {
            sb.append('{');
            if (key instanceof TestElement) {
                appendElementFingerprint((TestElement) key, sb);
            } else if (key instanceof JMeterTreeNode) {
                JMeterTreeNode n = (JMeterTreeNode) key;
                sb.append(n.isEnabled()).append(':');
                appendElementFingerprint(n.getTestElement(), sb);
            } else if (key != null) {
                sb.append(key.toString());
            }
            HashTree sub = tree.getTree(key);
            if (sub != null && !sub.isEmpty()) {
                sb.append('[');
                appendTreeFingerprint(sub, sb);
                sb.append(']');
            }
            sb.append('}');
        }
    }

    private static void appendElementFingerprint(TestElement el, StringBuilder sb) {
        if (el == null) return;
        sb.append(el.getClass().getName()).append(':').append(el.isEnabled()).append(':').append(el.getName()).append(';');
        PropertyIterator it = el.propertyIterator();
        while (it.hasNext()) {
            JMeterProperty p = it.next();
            if (p == null || "TestElement.enabled".equals(p.getName())) continue;
            if (p instanceof TestElementProperty) {
                sb.append(p.getName()).append("=(");
                appendElementFingerprint(((TestElementProperty) p).getElement(), sb);
                sb.append(");");
            } else {
                sb.append(p.getName()).append('=').append(p.getStringValue()).append(';');
            }
        }
    }

    private static JToolBar findToolBar(Container root) {
        for (Component c : root.getComponents()) {
            if (c instanceof JToolBar) return (JToolBar) c;
            if (c instanceof Container) {
                JToolBar found = findToolBar((Container) c);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JButton findButtonByCommand(JToolBar tb, String cmd) {
        for (Component c : tb.getComponents()) {
            if (c instanceof JButton) {
                JButton b = (JButton) c;
                if (cmd.equalsIgnoreCase(b.getActionCommand())) return b;
            }
        }
        return null;
    }

    /** Test helper: resets singleton state for isolated unit tests. */
    synchronized void resetForTest(int historySize) {
        installed = false;
        maxHistory = historySize;
        undoBtn = null;
        redoBtn = null;
        undoStack.clear();
        redoStack.clear();
        current = null;
        cleanFingerprint = null;
        suppressing = false;
        recordScheduled = false;
        pendingStructuralChange = false;
        clearEditorTouched();
    }
}
