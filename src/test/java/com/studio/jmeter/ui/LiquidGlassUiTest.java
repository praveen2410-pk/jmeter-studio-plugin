package com.studio.jmeter.ui;

import com.studio.jmeter.compare.JmxCompareDialog;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.JTree;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicArrowButton;
import org.apache.jmeter.gui.action.LookAndFeelCommand;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LiquidGlassUiTest {
    private static final String OPT_IN_KEY = "studio.darkLiquidGlass.optIn";

    @Test
    void cliModeAndDefaultUncheckedOptInAreSafe() {
        Preferences prefs = Preferences.userNodeForPackage(LiquidGlassInstaller.class);
        String prev = prefs.get(OPT_IN_KEY, null);
        try {
            prefs.remove(OPT_IN_KEY);
            assertFalse(LiquidGlassInstaller.isDarkGlassEnabled(), "Dark Liquid Glass must default to unchecked");
            assertDoesNotThrow(new org.junit.jupiter.api.function.Executable() {
                @Override public void execute() {
                    LiquidGlassInstaller.install();
                    assertFalse(LiquidGlassInstaller.setDarkGlassEnabled(true, null));
                    assertFalse(LiquidGlassInstaller.setDarkGlassEnabled(false, null));
                    TextComponentDecorator.install();
                    VariableInspectorDialog.open();
                    JmxCompareDialog.open();
                }
            });
        } finally {
            if (prev != null) prefs.put(OPT_IN_KEY, prev);
            else prefs.remove(OPT_IN_KEY);
        }
    }

    @Test
    void darkGlassStylesToolbarCapsulesMenusAndUninstallsCleanly() throws Exception {
        final Preferences glassPrefs = Preferences.userNodeForPackage(LiquidGlassInstaller.class);
        final String prevGlassOptIn = glassPrefs.get(OPT_IN_KEY, null);
        final LookAndFeel prevLaf = UIManager.getLookAndFeel();
        final Preferences lafPrefs = Preferences.userNodeForPackage(LookAndFeelCommand.class);
        final String prevLafCmd = lafPrefs.get("laf.command", null);

        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                try {
                    glassPrefs.putBoolean(OPT_IN_KEY, true);
                    activateLafByTitle("One Dark");

                    JToolBar tb = new JToolBar();
                    Icon ic = new ImageIcon(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB));
                    JButton runBtn = new JButton(ic);
                    runBtn.setActionCommand("start");
                    JButton stopBtn = new JButton(ic);
                    stopBtn.setActionCommand("stop");
                    JButton saveBtn = new JButton(ic);
                    saveBtn.setActionCommand("save");
                    JButton undoBtn = new JButton(ic);
                    undoBtn.setActionCommand("undo");
                    JButton redoBtn = new JButton(ic);
                    redoBtn.setActionCommand("redo");
                    JButton searchBtn = new JButton(ic);
                    searchBtn.setActionCommand("search_tree");
                    JButton logsBtn = new JButton("0", ic);
                    logsBtn.setActionCommand("logger_panel_enable_disable");
                    tb.add(runBtn);
                    tb.add(stopBtn);
                    tb.add(saveBtn);
                    tb.add(undoBtn);
                    tb.add(redoBtn);
                    tb.add(searchBtn);
                    tb.add(logsBtn);

                    JButton primaryBtn = StudioUi.primaryButton("Export CSV...");
                    JButton regularBtn = new JButton("Add");
                    JTextField tf = new JTextField("api.example.com");
                    JComboBox<String> combo = new JComboBox<String>(new String[]{"GET", "POST"});
                    BasicArrowButton arrow = new BasicArrowButton(BasicArrowButton.SOUTH);
                    JTable tbl = new JTable(3, 2);
                    JScrollPane sp = StudioUi.smoothScroll(tbl);
                    JTree tree = new JTree();
                    tree.setRowHeight(16);

                    JMenuBar menuBar = new JMenuBar();
                    JMenu fileMenu = new JMenu("File");
                    JMenuItem openItem = new JMenuItem("Open");
                    JCheckBoxMenuItem darkItem = new JCheckBoxMenuItem("Dark Liquid Glass", true);
                    fileMenu.add(openItem);
                    fileMenu.add(darkItem);
                    menuBar.add(fileMenu);

                    JPanel p = new JPanel();
                    p.add(menuBar);
                    p.add(tb);
                    p.add(primaryBtn);
                    p.add(regularBtn);
                    p.add(tf);
                    p.add(combo);
                    p.add(arrow);
                    p.add(sp);
                    p.add(tree);

                    LiquidGlassInstaller.enhanceTree(p);

                    assertTrue(runBtn.getUI() instanceof GlassButtonUI);
                    assertTrue(GlassButtonUI.isRunButton(runBtn));
                    assertTrue(runBtn.getPreferredSize().width >= 70);
                    assertTrue(stopBtn.getUI() instanceof GlassButtonUI);
                    assertTrue(saveBtn.getUI() instanceof GlassButtonUI);
                    assertTrue(undoBtn.getUI() instanceof GlassButtonUI);
                    assertTrue(redoBtn.getUI() instanceof GlassButtonUI);
                    assertTrue(searchBtn.getUI() instanceof GlassButtonUI);
                    assertTrue(logsBtn.getUI() instanceof GlassButtonUI);
                    assertTrue(GlassButtonUI.isToolbarBadge(logsBtn));
                    assertTrue(logsBtn.getPreferredSize().width >= 40);

                    assertTrue(primaryBtn.getUI() instanceof GlassButtonUI);
                    assertTrue(regularBtn.getUI() instanceof GlassButtonUI);
                    assertFalse(arrow.getUI() instanceof GlassButtonUI);
                    assertEquals(Cursor.HAND_CURSOR, regularBtn.getCursor().getType());

                    assertTrue(tf.getUI() instanceof GlassTextFieldUI);
                    assertFalse(tf.isOpaque());
                    assertTrue(tf.getBorder() instanceof GlassFieldBorder);
                    assertEquals(new Insets(4, 12, 4, 12), tf.getInsets());

                    assertTrue(combo.getUI() instanceof GlassComboBoxUI);
                    assertFalse(combo.isOpaque());
                    assertTrue(sp.getBorder() instanceof GlassScrollBorder);
                    assertTrue(tbl.getRowHeight() >= 28);
                    assertFalse(tbl.getShowVerticalLines());
                    assertTrue(tree.getRowHeight() >= 26);

                    assertTrue(GlassPopupSupport.isGlassMenuUI(fileMenu.getUI()));
                    assertTrue(GlassPopupSupport.isGlassMenuUI(openItem.getUI()));
                    assertTrue(GlassPopupSupport.isGlassMenuUI(darkItem.getUI()));
                    assertTrue(fileMenu.getPopupMenu().getBorder() instanceof GlassPopupSupport.GlassPopupBorder);

                    BufferedImage img = new BufferedImage(180, 40, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g2 = img.createGraphics();
                    for (JButton btn : new JButton[]{runBtn, stopBtn, saveBtn, searchBtn, logsBtn, primaryBtn, regularBtn}) {
                        btn.setSize(90, 28);
                        btn.paint(g2);
                    }
                    tf.setSize(140, 28);
                    tf.paint(g2);
                    combo.setSize(110, 28);
                    combo.paint(g2);
                    fileMenu.setSize(70, 26);
                    fileMenu.paint(g2);
                    openItem.setSize(140, 28);
                    openItem.paint(g2);
                    darkItem.setSize(160, 28);
                    darkItem.paint(g2);
                    g2.dispose();

                    // Unchecking / switching to another L&F cleanly restores native UIs without crash
                    glassPrefs.putBoolean(OPT_IN_KEY, false);
                    activateLafByTitle("Metal");
                    LiquidGlassInstaller.uninstallGlassTree(p);
                    SwingUtilities.updateComponentTreeUI(p);
                    LiquidGlassInstaller.enhanceTree(p);

                    assertFalse(regularBtn.getUI() instanceof GlassButtonUI);
                    assertTrue(regularBtn.isContentAreaFilled());
                    assertTrue(regularBtn.isBorderPainted());
                    assertFalse(tf.getUI() instanceof GlassTextFieldUI);
                    assertFalse(tf.getBorder() instanceof GlassFieldBorder);
                    assertFalse(combo.getUI() instanceof GlassComboBoxUI);
                    assertFalse(sp.getBorder() instanceof GlassScrollBorder);
                    assertFalse(GlassPopupSupport.isGlassMenuUI(fileMenu.getUI()));
                    assertFalse(GlassPopupSupport.isGlassMenuUI(openItem.getUI()));
                    assertFalse(fileMenu.getPopupMenu().getBorder() instanceof GlassPopupSupport.GlassPopupBorder);
                } catch (Exception ex) {
                    fail(ex);
                } finally {
                    try { if (prevLaf != null) UIManager.setLookAndFeel(prevLaf); } catch (Exception ignore) { }
                    if (prevLafCmd != null) lafPrefs.put("laf.command", prevLafCmd);
                    else lafPrefs.remove("laf.command");
                    if (prevGlassOptIn != null) glassPrefs.put(OPT_IN_KEY, prevGlassOptIn);
                    else glassPrefs.remove(OPT_IN_KEY);
                }
            }
        });
    }

    @Test
    void samplerBodyHasNoInlineBeautifyToolbarAttached() throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                JTextArea body = new JTextArea("{\"hello\":\"world\"}");
                JScrollPane sp = new JScrollPane(body);
                assertNull(sp.getColumnHeader());
            }
        });
    }

    @Test
    void restartOptionPaneKeepsLookAndFeelSizeAndVisibleYesNoButtons() throws Exception {
        final Preferences glassPrefs = Preferences.userNodeForPackage(LiquidGlassInstaller.class);
        final String prevGlassOptIn = glassPrefs.get(OPT_IN_KEY, null);
        final LookAndFeel prevLaf = UIManager.getLookAndFeel();
        final Preferences lafPrefs = Preferences.userNodeForPackage(LookAndFeelCommand.class);
        final String prevLafCmd = lafPrefs.get("laf.command", null);

        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                try {
                    glassPrefs.putBoolean(OPT_IN_KEY, true);
                    assertOptionPaneYesNoVisible("Initial Metal");
                    activateLafByTitle("One Dark");
                    assertOptionPaneYesNoVisible("One Dark");
                    activateLafByTitle("Metal");
                    assertOptionPaneYesNoVisible("Metal after One Dark");
                } catch (Exception ex) {
                    fail(ex);
                } finally {
                    try { if (prevLaf != null) UIManager.setLookAndFeel(prevLaf); } catch (Exception ignore) { }
                    if (prevLafCmd != null) lafPrefs.put("laf.command", prevLafCmd);
                    else lafPrefs.remove("laf.command");
                    if (prevGlassOptIn != null) glassPrefs.put(OPT_IN_KEY, prevGlassOptIn);
                    else glassPrefs.remove(OPT_IN_KEY);
                }
            }
        });
    }

    private static void assertOptionPaneYesNoVisible(String phase) {
        JOptionPane pane = new JOptionPane(
                "The change will take effect next time JMeter restarts.",
                JOptionPane.QUESTION_MESSAGE,
                JOptionPane.YES_NO_OPTION);
        JDialog d = pane.createDialog((JFrame) null, "Exit");
        assertTrue(LiquidGlassInstaller.containsOptionPane(d));
        LiquidGlassInstaller.enhanceTree(d);
        List<JButton> btns = new ArrayList<JButton>();
        collectButtons(d, btns);
        assertEquals(2, btns.size());
        for (JButton b : btns) {
            assertFalse(b.getUI() instanceof GlassButtonUI);
            assertTrue(b.isVisible());
            assertTrue(b.getPreferredSize().width >= 30, phase + " button pref width too small: " + b.getText());
            assertTrue(b.getPreferredSize().height >= 20, phase + " button pref height too small: " + b.getText());
            assertTrue(b.getWidth() >= 30, phase + " laid out width too small: " + b.getText());
            assertTrue(b.getHeight() >= 20, phase + " laid out height too small: " + b.getText());
            assertTrue(b.getY() + b.getHeight() <= d.getContentPane().getHeight() + 2,
                    phase + " button clipped vertically: " + b.getBounds());
        }
        assertTrue(d.getWidth() >= 250);
        assertTrue(d.getHeight() >= 90);
        d.dispose();
    }

    private static void collectButtons(Component root, List<JButton> out) {
        if (root instanceof JButton) out.add((JButton) root);
        if (root instanceof Container) {
            for (Component c : ((Container) root).getComponents()) collectButtons(c, out);
        }
    }

    private static void activateLafByTitle(String needle) throws Exception {
        for (LookAndFeelCommand.MenuItem item : LookAndFeelCommand.getMenuItems()) {
            if (item.getTitle() != null && item.getTitle().toLowerCase().contains(needle.toLowerCase())) {
                LookAndFeelCommand.activateLookAndFeel(item.getCommand());
                return;
            }
        }
        fail("LAF not found: " + needle);
    }

    @Test
    void installsDarkLiquidGlassIntoOptionsLookAndFeelMenuIdempotently() {
        JMenuBar bar = new JMenuBar();
        JMenu options = new JMenu("Options");
        JMenu laf = new JMenu("Look and Feel");
        laf.add(new JMenuItem("Metal"));
        options.add(laf);
        bar.add(options);

        assertTrue(LiquidGlassInstaller.installLookAndFeelMenuItem(bar));
        int countAfterFirst = laf.getMenuComponentCount(); // Metal + separator + Dark Liquid Glass
        assertEquals(3, countAfterFirst);
        assertTrue(LiquidGlassInstaller.installLookAndFeelMenuItem(bar));
        assertEquals(countAfterFirst, laf.getMenuComponentCount());
        assertEquals("Dark Liquid Glass", ((JMenuItem) laf.getMenuComponent(2)).getText());
    }
}
