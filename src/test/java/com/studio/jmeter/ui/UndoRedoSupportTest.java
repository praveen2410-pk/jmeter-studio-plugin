package com.studio.jmeter.ui;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.prefs.Preferences;
import javax.swing.JPasswordField;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.apache.jmeter.control.GenericController;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.UndoHistory;
import org.apache.jmeter.gui.tree.JMeterTreeListener;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.util.JMeterUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class UndoRedoSupportTest {

    @Test
    void bootstrapEnablesFiveStepsOnceAndRespectsManualUserConfig(@TempDir File binDir) throws Exception {
        File userProps = new File(binDir, "user.properties");
        Files.write(userProps.toPath(), "# existing comment\nmy.prop=abc\n".getBytes(StandardCharsets.UTF_8));

        Preferences prefs = Preferences.userRoot().node("com/studio/jmeter/ui/undo-test/" + System.nanoTime());
        final Map<String, String> applied = new HashMap<String, String>();
        StudioUndoBootstrapCommand.PropertyApplier applier = new StudioUndoBootstrapCommand.PropertyApplier() {
            @Override public void apply(String key, String value) {
                applied.put(key, value);
            }
        };

        try {
            // 1. First launch with unset/0 -> sets 5 in memory and writes to user.properties
            int size = StudioUndoBootstrapCommand.bootstrap("0", userProps, prefs, applier);
            assertEquals(5, size);
            assertEquals("5", applied.get(StudioUndoBootstrapCommand.PROP_UNDO_SIZE));
            String content = new String(Files.readAllBytes(userProps.toPath()), StandardCharsets.UTF_8);
            assertTrue(content.contains("my.prop=abc"));
            assertTrue(content.contains("undo.history.size=5"));

            // 2. Subsequent launch where user configured 20 -> preserved untouched
            applied.clear();
            assertEquals(20, StudioUndoBootstrapCommand.bootstrap("20", userProps, prefs, applier));
            assertTrue(applied.isEmpty());

            // 3. Subsequent launch where user manually set 0 in user.properties -> respected
            Files.write(userProps.toPath(), "undo.history.size=0\n".getBytes(StandardCharsets.UTF_8));
            assertEquals(0, StudioUndoBootstrapCommand.bootstrap("0", userProps, prefs, applier));
            assertTrue(applied.isEmpty());
            assertTrue(new String(Files.readAllBytes(userProps.toPath()), StandardCharsets.UTF_8)
                    .contains("undo.history.size=0"));

            // 4. Subsequent launch in same bin dir where user deleted line -> respected
            Files.write(userProps.toPath(), "# removed\n".getBytes(StandardCharsets.UTF_8));
            assertEquals(0, StudioUndoBootstrapCommand.bootstrap(null, userProps, prefs, applier));
            assertTrue(applied.isEmpty());
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    void textUndoSupportsWordBurstTypingAndStudioReplaceAndNodeSwitchReset() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                try {
                    JTextArea area = new JTextArea();
                    TextUndoSupport.Session session = TextUndoSupport.attach(area);
                    assertNotNull(session);
                    assertFalse(session.canUndo());

                    // Simulate typing "hello" then " " then "world"
                    String word1 = "hello";
                    for (int i = 0; i < word1.length(); i++) {
                        area.getDocument().insertString(i, String.valueOf(word1.charAt(i)), null);
                    }
                    area.getDocument().insertString(5, " ", null);
                    String word2 = "world";
                    for (int i = 0; i < word2.length(); i++) {
                        area.getDocument().insertString(6 + i, String.valueOf(word2.charAt(i)), null);
                    }
                    assertEquals("hello world", area.getText());
                    assertTrue(session.canUndo());

                    // Undo "world" burst, then "hello " burst
                    assertTrue(session.undo());
                    assertEquals("hello ", area.getText());
                    assertTrue(session.undo());
                    assertEquals("", area.getText());
                    assertFalse(session.canUndo());

                    // Redo back to "hello world"
                    assertTrue(session.redo());
                    assertEquals("hello ", area.getText());
                    assertTrue(session.redo());
                    assertEquals("hello world", area.getText());

                    // Studio replace acts as a single atomic undo step
                    TextComponentDecorator.replace(area, 0, area.getDocument().getLength(), "HELLO WORLD");
                    assertEquals("HELLO WORLD", area.getText());
                    assertTrue(session.undo());
                    assertEquals("hello world", area.getText());
                    assertTrue(session.redo());
                    assertEquals("HELLO WORLD", area.getText());

                    // Node switch (epoch bump) clears per-field undo history so edits never leak across nodes
                    TextUndoSupport.bumpTreeEpoch();
                    assertFalse(session.canUndo());
                    assertFalse(session.canRedo());
                } catch (Exception ex) {
                    fail(ex);
                }
            }
        });
    }

    @Test
    void globalShortcutRoutesCtrlZAndCtrlYAndCtrlShiftZToTextTargetAndIgnoresPassword() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                try {
                    JTextField tf = new JTextField();
                    TextUndoSupport.attach(tf);
                    tf.getDocument().insertString(0, "/api/v1", null);
                    assertEquals("/api/v1", tf.getText());

                    assertTrue(TextUndoSupport.handleGlobalKeyEvent(key(tf, KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK)));
                    assertEquals("", tf.getText());

                    assertTrue(TextUndoSupport.handleGlobalKeyEvent(key(tf, KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK)));
                    assertEquals("/api/v1", tf.getText());

                    assertTrue(TextUndoSupport.handleGlobalKeyEvent(key(tf, KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK)));
                    assertEquals("", tf.getText());

                    assertTrue(TextUndoSupport.handleGlobalKeyEvent(
                            key(tf, KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK)));
                    assertEquals("/api/v1", tf.getText());

                    // Alt+Ctrl+Z must not be intercepted
                    assertFalse(TextUndoSupport.handleGlobalKeyEvent(
                            key(tf, KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK)));

                    // Password fields must never expose undo history
                    JPasswordField pf = new JPasswordField("secret");
                    TextUndoSupport.attach(pf);
                    assertFalse(TextUndoSupport.handleGlobalKeyEvent(key(pf, KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK)));
                } catch (Exception ex) {
                    fail(ex);
                }
            }
        });
    }

    private static KeyEvent key(java.awt.Component src, int keyCode, int mods) {
        return new KeyEvent(src, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), mods, keyCode, KeyEvent.CHAR_UNDEFINED);
    }

    @Test
    void jmeterUndoHistoryBehaviorOnAddAndRemove(@TempDir File dir) throws Exception {
        File props = new File(dir, "jmeter.properties");
        Files.write(props.toPath(), "undo.history.size=5\n".getBytes(StandardCharsets.UTF_8));
        JMeterUtils.loadJMeterProperties(props.getAbsolutePath());
        JMeterUtils.setJMeterHome(dir.getAbsolutePath());
        JMeterUtils.initLocale();

        assertTrue(UndoHistory.isEnabled(), "UndoHistory should be enabled");
        JMeterTreeModel model = new JMeterTreeModel();
        JMeterTreeListener listener = new JMeterTreeListener(model);
        GuiPackage.initInstance(listener, model);
        final GuiPackage gp = GuiPackage.getInstance();
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                org.apache.jmeter.gui.MainFrame mf = new org.apache.jmeter.gui.MainFrame(model, listener);
                mf.setVisible(false);
            }
        });

        org.apache.jmeter.gui.action.ActionRouter router = org.apache.jmeter.gui.action.ActionRouter.getInstance();
        router.populateCommandMap();
        listener.setActionHandler(router);
        TextUndoSupport.installJMeterLifecycleHooks();
        final JmxTreeUndoManager mgr = JmxTreeUndoManager.instance();
        mgr.resetForTest(5);
        JmxTreeUndoManager.install();

        final JMeterTreeNode testPlan = (JMeterTreeNode) ((JMeterTreeNode) model.getRoot()).getChildAt(0);
        org.apache.jmeter.testelement.TestElement tg = Gui.create(
                "org.apache.jmeter.threads.ThreadGroup",
                "org.apache.jmeter.threads.gui.ThreadGroupGui",
                "TG1");
        ((ThreadGroup) tg).setSamplerController(new LoopController());
        final JMeterTreeNode tgNode = model.addComponent(tg, testPlan);
        assertTrue(mgr.canUndo());
        assertEquals(1, testPlan.getChildCount());

        org.apache.jmeter.testelement.TestElement ctrl1 = Gui.create(
                "org.apache.jmeter.control.GenericController",
                "org.apache.jmeter.control.gui.LogicControllerGui",
                "Controller1");
        model.addComponent(ctrl1, tgNode);

        org.apache.jmeter.testelement.TestElement ctrl2 = Gui.create(
                "org.apache.jmeter.control.GenericController",
                "org.apache.jmeter.control.gui.LogicControllerGui",
                "Controller2");
        model.addComponent(ctrl2, tgNode);
        assertEquals(2, tgNode.getChildCount());

        // Trigger phantom updateCurrentNode() checksum change on ThreadGroup WITHOUT user interaction:
        // must NOT create a bogus undo entry that blocks removing Controller2!
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                gp.getMainFrame().getTree().setSelectionPath(new javax.swing.tree.TreePath(tgNode.getPath()));
                gp.updateCurrentGui();
                gp.updateCurrentNode();
            }
        });

        // 1st Ctrl+Z immediately removes Controller2 and enables Redo!
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                assertTrue(TextUndoSupport.handleGlobalKeyEvent(
                        key(gp.getMainFrame().getTree(), KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK)));
            }
        });
        JMeterTreeNode tp1 = (JMeterTreeNode) ((JMeterTreeNode) model.getRoot()).getChildAt(0);
        JMeterTreeNode tg1 = (JMeterTreeNode) tp1.getChildAt(0);
        assertEquals(1, tg1.getChildCount());
        assertTrue(mgr.canRedo());

        // 2nd Ctrl+Z removes Controller1
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                assertTrue(TextUndoSupport.handleGlobalKeyEvent(
                        key(gp.getMainFrame().getTree(), KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK)));
            }
        });
        JMeterTreeNode tp1b = (JMeterTreeNode) ((JMeterTreeNode) model.getRoot()).getChildAt(0);
        JMeterTreeNode tg1b = (JMeterTreeNode) tp1b.getChildAt(0);
        assertEquals(0, tg1b.getChildCount());

        // Ctrl+Y restores Controller1, then Controller2
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                assertTrue(TextUndoSupport.handleGlobalKeyEvent(
                        key(gp.getMainFrame().getTree(), KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK)));
                assertTrue(TextUndoSupport.handleGlobalKeyEvent(
                        key(gp.getMainFrame().getTree(), KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK)));
            }
        });
        JMeterTreeNode tp2 = (JMeterTreeNode) ((JMeterTreeNode) model.getRoot()).getChildAt(0);
        final JMeterTreeNode tg2 = (JMeterTreeNode) tp2.getChildAt(0);
        assertEquals(2, tg2.getChildCount());
        assertFalse(mgr.canRedo());

        // Real user edit on ThreadGroup name IS recorded when userTouchedEditor=true
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                mgr.markUserTouchedEditor();
                tg2.setName("TG_Renamed");
                model.nodeChanged(tg2);
                assertTrue(TextUndoSupport.handleGlobalKeyEvent(
                        key(gp.getMainFrame().getTree(), KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK)));
            }
        });
        JMeterTreeNode tp3 = (JMeterTreeNode) ((JMeterTreeNode) model.getRoot()).getChildAt(0);
        JMeterTreeNode tg3 = (JMeterTreeNode) tp3.getChildAt(0);
        assertEquals("TG1", tg3.getName());
        assertTrue(mgr.canRedo());

        // Add Controller3, type path in a JTextField inside MainFrame, click toolbar Undo:
        // 1st toolbar Undo removes ONLY the path text; Redo restores it; 2nd Undo removes path, 3rd removes Controller3.
        org.apache.jmeter.testelement.TestElement ctrl3 = Gui.create(
                "org.apache.jmeter.control.GenericController",
                "org.apache.jmeter.control.gui.LogicControllerGui",
                "Controller3");
        model.addComponent(ctrl3, tg3);
        assertEquals(3, tg3.getChildCount());

        final JTextField pathField = new JTextField();
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                try {
                    gp.getMainFrame().getContentPane().add(pathField);
                    TextUndoSupport.attach(pathField);
                    String p = "/api/login";
                    for (int i = 0; i < p.length(); i++) {
                        pathField.getDocument().insertString(i, String.valueOf(p.charAt(i)), null);
                    }
                    assertEquals("/api/login", pathField.getText());
                    assertTrue(mgr.performToolbarUndoRedo(true));
                    assertEquals("", pathField.getText());
                    assertEquals(3, tg3.getChildCount());

                    assertTrue(mgr.performToolbarUndoRedo(false));
                    assertEquals("/api/login", pathField.getText());

                    assertTrue(mgr.performToolbarUndoRedo(true));
                    assertEquals("", pathField.getText());
                    assertEquals(3, tg3.getChildCount());

                    assertTrue(mgr.performToolbarUndoRedo(true));
                } catch (Exception ex) {
                    fail(ex);
                }
            }
        });
        JMeterTreeNode tp4 = (JMeterTreeNode) ((JMeterTreeNode) model.getRoot()).getChildAt(0);
        JMeterTreeNode tg4 = (JMeterTreeNode) tp4.getChildAt(0);
        assertEquals(2, tg4.getChildCount());

        // Bulk rename without userTouchedEditor becomes undoable when recordNowIfChanged(true) is called
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                JMeterTreeNode c1 = (JMeterTreeNode) tg4.getChildAt(0);
                c1.setName("Aligned_Controller1");
                model.nodeChanged(c1);
                assertTrue(mgr.recordNowIfChanged(true));
                assertTrue(mgr.performToolbarUndoRedo(true));
            }
        });
        JMeterTreeNode tp5 = (JMeterTreeNode) ((JMeterTreeNode) model.getRoot()).getChildAt(0);
        JMeterTreeNode tg5 = (JMeterTreeNode) tp5.getChildAt(0);
        assertEquals("Controller1", ((JMeterTreeNode) tg5.getChildAt(0)).getName());

        // Undo back to clean initial baseline clears dirty flag, Redo restores dirty flag
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                while (mgr.canUndo()) {
                    mgr.performToolbarUndoRedo(true);
                }
            }
        });
        assertFalse(gp.isDirty(), "Undoing back to initial clean baseline must clear dirty flag");
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                assertTrue(mgr.performToolbarUndoRedo(false));
            }
        });
        assertTrue(gp.isDirty(), "Redoing past initial clean baseline must set dirty flag");
    }
}
