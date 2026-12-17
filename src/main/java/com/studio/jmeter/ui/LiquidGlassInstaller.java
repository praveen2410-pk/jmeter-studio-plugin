package com.studio.jmeter.ui;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.prefs.Preferences;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFormattedTextField;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.JTree;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.plaf.UIResource;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.action.LookAndFeelCommand;

/**
 * Non-destructive Dark Liquid Glass UI installer (GUI-mode only):
 * - Opt-in (UNCHECKED by default) so JMeter's default Options > Look and Feel is never disrupted.
 * - Switching any Look &amp; Feel under JMeter's Options menu cleanly turns off and uninstalls Glass overrides.
 * - When enabled, styles toolbar buttons as semantic frosted Glass pills (Run, Stop, Save, Open, Search, Reset, Logs),
 *   gives single-line input boxes and combo boxes smooth () capsule ends with zero sharp corners,
 *   and gives navigation dropdown popups and menu items rounded frosted glass styling.
 * - Never modifies JOptionPane dialogs so Restart/Save/Alert popups keep native Look &amp; Feel size and Yes/No buttons.
 */
public final class LiquidGlassInstaller implements AWTEventListener {
    private static final String PREF_DARK_ENABLED = "studio.darkLiquidGlass.optIn";
    private static final Preferences PREFS = Preferences.userNodeForPackage(LiquidGlassInstaller.class);
    private static final WeakHashMap<Component, Boolean> ENHANCED = new WeakHashMap<Component, Boolean>();
    private static final List<Runnable> STATE_LISTENERS = new CopyOnWriteArrayList<Runnable>();
    private static boolean installed;
    private static volatile boolean switchingInternally;

    private LiquidGlassInstaller() { }

    /** Returns whether Studio Dark Liquid Glass opt-in is enabled (false by default). */
    public static boolean isDarkGlassEnabled() {
        return PREFS.getBoolean(PREF_DARK_ENABLED, false);
    }

    /** Returns true when Dark Liquid Glass styling should apply (opted in, non-Metal, and dark L&amp;F active). */
    public static boolean isDarkGlassActive() {
        return isDarkGlassEnabled() && !isLegacyMetalLaf() && GlassPalette.isDarkTheme();
    }

    public static void addStateChangeListener(Runnable listener) {
        if (listener != null && !STATE_LISTENERS.contains(listener)) STATE_LISTENERS.add(listener);
    }

    private static void notifyStateListeners() {
        for (Runnable r : STATE_LISTENERS) {
            try { r.run(); } catch (RuntimeException ignore) { }
        }
    }

    public static synchronized void install() {
        if (GuiPackage.getInstance() == null) return;
        if (!installed) {
            installed = true;
            Toolkit.getDefaultToolkit().addAWTEventListener(
                    new LiquidGlassInstaller(),
                    AWTEvent.WINDOW_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_WHEEL_EVENT_MASK);
            UIManager.addPropertyChangeListener(new PropertyChangeListener() {
                @Override public void propertyChange(PropertyChangeEvent evt) {
                    if ("lookAndFeel".equals(evt.getPropertyName())) {
                        SwingUtilities.invokeLater(new Runnable() {
                            @Override public void run() {
                                if (!switchingInternally) {
                                    // External L&F choice via JMeter Options -> disable Studio Glass cleanly
                                    PREFS.putBoolean(PREF_DARK_ENABLED, false);
                                    uninstallGlassFromVisibleWindows();
                                }
                                ENHANCED.clear();
                                refreshVisibleWindows();
                                notifyStateListeners();
                            }
                        });
                    }
                }
            });
        }

        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() {
                if (GuiPackage.getInstance() == null) return;
                if (GuiPackage.getInstance().getMainFrame() != null) {
                    installLookAndFeelMenuItem(GuiPackage.getInstance().getMainFrame().getJMenuBar());
                }
                if (isDarkGlassEnabled()) {
                    if (isLegacyMetalLaf() || !GlassPalette.isDarkTheme()) {
                        applyTheme(true, null, false);
                    } else {
                        refreshVisibleWindows();
                        notifyStateListeners();
                    }
                } else {
                    notifyStateListeners();
                }
            }
        });
    }

    static boolean installLookAndFeelMenuItem(JMenuBar menuBar) {
        if (menuBar == null) return false;
        JMenu lafMenu = findLookAndFeelMenu(menuBar);
        if (lafMenu == null) return false;
        if (Boolean.TRUE.equals(lafMenu.getClientProperty("studio.darkGlass.injected"))) return true;
        lafMenu.putClientProperty("studio.darkGlass.injected", Boolean.TRUE);

        final JCheckBoxMenuItem item = new JCheckBoxMenuItem("Dark Liquid Glass", isDarkGlassEnabled());
        item.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                setDarkGlassEnabled(item.isSelected(), item);
            }
        });
        addStateChangeListener(new Runnable() {
            @Override public void run() { item.setSelected(isDarkGlassEnabled()); }
        });
        lafMenu.addMenuListener(new javax.swing.event.MenuListener() {
            @Override public void menuSelected(javax.swing.event.MenuEvent e) { item.setSelected(isDarkGlassEnabled()); }
            @Override public void menuDeselected(javax.swing.event.MenuEvent e) { }
            @Override public void menuCanceled(javax.swing.event.MenuEvent e) { }
        });
        lafMenu.addSeparator();
        lafMenu.add(item);
        return true;
    }

    private static JMenu findLookAndFeelMenu(JMenuBar menuBar) {
        for (int i = 0; i < menuBar.getMenuCount(); i++) {
            JMenu m = menuBar.getMenu(i);
            if (m == null || m.getText() == null) continue;
            String t = m.getText().trim().toLowerCase();
            if (t.equals("options") || t.contains("option")) {
                for (Component c : m.getMenuComponents()) {
                    if (c instanceof JMenu && ((JMenu) c).getText() != null) {
                        String sub = ((JMenu) c).getText().trim().toLowerCase();
                        if (sub.contains("look") && sub.contains("feel")) return (JMenu) c;
                    }
                }
            }
        }
        return null;
    }

    private static boolean isLegacyMetalLaf() {
        LookAndFeel laf = UIManager.getLookAndFeel();
        if (laf == null) return true;
        return "Metal".equalsIgnoreCase(laf.getID()) || laf.getClass().getName().contains("MetalLookAndFeel");
    }

    /** Toggles between Dark Liquid Glass (true) and default JMeter Metal L&amp;F (false), with JMeter's restart prompt. */
    public static boolean setDarkGlassEnabled(boolean enabled, Component source) {
        return applyTheme(enabled, source, true);
    }

    private static boolean applyTheme(boolean enabled, Component source, boolean promptRestart) {
        if (GuiPackage.getInstance() == null) return false;
        PREFS.putBoolean(PREF_DARK_ENABLED, enabled);
        LookAndFeelCommand.MenuItem item = findTargetLafItem(enabled);
        if (item == null) {
            if (!enabled) uninstallGlassFromVisibleWindows();
            ENHANCED.clear();
            refreshVisibleWindows();
            notifyStateListeners();
            return false;
        }
        switchingInternally = true;
        try {
            if (!enabled) {
                uninstallGlassFromVisibleWindows();
            }
            if (promptRestart) {
                invokeLafCommand(item, source);
            } else {
                LookAndFeelCommand.activateLookAndFeel(item.getCommand());
            }
            ENHANCED.clear();
            refreshVisibleWindows();
            notifyStateListeners();
            return true;
        } catch (Throwable ignore) {
            return false;
        } finally {
            // Reset strictly after any EDT invokeLater queued by UIManager lookAndFeel change
            SwingUtilities.invokeLater(new Runnable() {
                @Override public void run() { switchingInternally = false; }
            });
        }
    }

    private static LookAndFeelCommand.MenuItem findTargetLafItem(boolean darkGlass) {
        String[] targets = darkGlass
                ? new String[]{"One Dark", "Darcula", "Darklaf"}
                : new String[]{"Metal", "CrossPlatform", "MetalLookAndFeel"};
        for (String target : targets) {
            for (LookAndFeelCommand.MenuItem item : LookAndFeelCommand.getMenuItems()) {
                String t = item.getTitle();
                String cmd = item.getCommand();
                if ((t != null && t.toLowerCase().contains(target.toLowerCase()))
                        || (cmd != null && cmd.toLowerCase().contains(target.toLowerCase()))) {
                    return item;
                }
            }
        }
        return null;
    }

    private static void invokeLafCommand(LookAndFeelCommand.MenuItem item, Component source) {
        Object eventSrc = source != null ? source : GuiPackage.getInstance().getMainFrame();
        ActionEvent ae = new ActionEvent(eventSrc, ActionEvent.ACTION_PERFORMED, item.getCommand());
        ActionRouter router = ActionRouter.getInstance();
        try {
            if (router != null) {
                router.doActionNow(ae);
                return;
            }
        } catch (RuntimeException ignore) { }
        new LookAndFeelCommand().doAction(ae);
    }

    static void uninstallGlassFromVisibleWindows() {
        for (Window w : Window.getWindows()) {
            if (!w.isDisplayable() || containsOptionPane(w)) continue;
            uninstallGlassTree(w);
        }
    }

    static void uninstallGlassTree(Component root) {
        if (root == null || root instanceof JOptionPane) return;
        if (root instanceof JButton) {
            JButton b = (JButton) root;
            if (b.getUI() instanceof GlassButtonUI) b.updateUI();
        } else if (root instanceof JTextField) {
            JTextField tf = (JTextField) root;
            if (tf.getUI() instanceof GlassTextFieldUI || tf.getBorder() instanceof GlassFieldBorder) {
                tf.updateUI();
            }
        } else if (root instanceof JComboBox<?>) {
            JComboBox<?> cb = (JComboBox<?>) root;
            if (cb.getUI() instanceof GlassComboBoxUI) cb.updateUI();
        } else if (root instanceof JMenuItem) {
            GlassPopupSupport.uninstallMenuUI((JMenuItem) root);
        } else if (root instanceof JPopupMenu) {
            JPopupMenu pm = (JPopupMenu) root;
            if (pm.getBorder() instanceof GlassPopupSupport.GlassPopupBorder) pm.updateUI();
        } else if (root instanceof JScrollPane) {
            JScrollPane sp = (JScrollPane) root;
            if (sp.getBorder() instanceof GlassScrollBorder) sp.updateUI();
        } else if (root instanceof JToolBar) {
            ((JToolBar) root).updateUI();
        } else if (root instanceof JTable) {
            JTable t = (JTable) root;
            t.setShowVerticalLines(true);
            t.setIntercellSpacing(new Dimension(1, 1));
            t.updateUI();
        }

        if (root instanceof JMenu) {
            uninstallGlassTree(((JMenu) root).getPopupMenu());
        }
        if (root instanceof Container) {
            for (Component ch : ((Container) root).getComponents()) {
                uninstallGlassTree(ch);
            }
        }
    }

    private static void refreshVisibleWindows() {
        for (Window w : Window.getWindows()) {
            if (!w.isDisplayable()) continue;
            if (containsOptionPane(w)) continue;
            if (w instanceof JFrame || w instanceof JDialog) {
                if (isDarkGlassActive()) enhanceTree(w);
                w.revalidate();
                w.repaint();
            }
        }
    }

    @Override public void eventDispatched(AWTEvent e) {
        if (GuiPackage.getInstance() == null || !isDarkGlassActive()) return;
        try {
            if (e instanceof WindowEvent && e.getID() == WindowEvent.WINDOW_OPENED) {
                Object src = e.getSource();
                if (src instanceof Window) {
                    Window w = (Window) src;
                    if (containsOptionPane(w)) return;
                    enhanceTree(w);
                    GlassPopupSupport.shapePopupWindowIfApplicable(w);
                }
            } else if (e instanceof MouseEvent) {
                int id = e.getID();
                if (id == MouseEvent.MOUSE_WHEEL || id == MouseEvent.MOUSE_ENTERED || id == MouseEvent.MOUSE_PRESSED) {
                    Object src = e.getSource();
                    if (src instanceof Component) enhanceNearest((Component) src);
                }
            }
        } catch (RuntimeException ignore) { }
    }

    static boolean containsOptionPane(Component c) {
        if (c == null) return false;
        if (c instanceof JOptionPane) return true;
        if (SwingUtilities.getAncestorOfClass(JOptionPane.class, c) != null) return true;
        if (c instanceof Container) {
            for (Component ch : ((Container) c).getComponents()) {
                if (containsOptionPane(ch)) return true;
            }
        }
        return false;
    }

    private static void enhanceNearest(Component c) {
        if (SwingUtilities.getAncestorOfClass(JOptionPane.class, c) != null) return;
        enhanceComponent(c);
        Container p = c.getParent();
        for (int depth = 0; p != null && depth < 6; depth++) {
            enhanceComponent(p);
            if (p instanceof JPopupMenu) {
                enhanceTree(p);
                Window pw = SwingUtilities.getWindowAncestor(p);
                if (pw != null) GlassPopupSupport.shapePopupWindowIfApplicable(pw);
                break;
            }
            p = p.getParent();
        }
    }

    public static void enhanceTree(Component root) {
        if (root == null || root instanceof JOptionPane) return;
        if (!isDarkGlassActive()) return;
        enhanceComponent(root);
        if (root instanceof JMenu) {
            enhanceTree(((JMenu) root).getPopupMenu());
        }
        if (root instanceof Container) {
            for (Component ch : ((Container) root).getComponents()) {
                enhanceTree(ch);
            }
        }
    }

    private static void enhanceComponent(Component c) {
        if (c == null || ENHANCED.containsKey(c)) return;
        if (!isDarkGlassActive()) return;
        if (SwingUtilities.getAncestorOfClass(JOptionPane.class, c) != null) return;
        ENHANCED.put(c, Boolean.TRUE);

        if (c instanceof JToolBar) {
            JToolBar tb = (JToolBar) c;
            tb.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, GlassPalette.hairlineColor()),
                    BorderFactory.createEmptyBorder(4, 8, 4, 8)));
        } else if (c instanceof JMenuBar) {
            JMenuBar mb = (JMenuBar) c;
            mb.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, GlassPalette.hairlineColor()),
                    BorderFactory.createEmptyBorder(2, 4, 2, 4)));
        } else if (c instanceof JPopupMenu) {
            GlassPopupSupport.enhancePopupMenu((JPopupMenu) c);
        } else if (c instanceof JMenuItem) {
            GlassPopupSupport.installMenuUI((JMenuItem) c);
        } else if (c instanceof JScrollPane) {
            JScrollPane sp = (JScrollPane) c;
            configureSmoothScroll(sp);
            if (!(sp.getParent() instanceof JComboBox) && isLafDefaultBorder(sp.getBorder())) {
                sp.setBorder(new GlassScrollBorder());
            }
        } else if (c instanceof JTable) {
            JTable t = (JTable) c;
            if (t.getRowHeight() < 28) t.setRowHeight(28);
            t.setShowVerticalLines(false);
            t.setShowHorizontalLines(true);
            t.setGridColor(GlassPalette.hairlineColor());
            t.setIntercellSpacing(new Dimension(0, 1));
            t.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        } else if (c instanceof JTree) {
            JTree tr = (JTree) c;
            if (tr.getRowHeight() > 0 && tr.getRowHeight() < 26) tr.setRowHeight(26);
        } else if (c instanceof JButton) {
            JButton b = (JButton) c;
            if (!GlassButtonUI.isInternalArrow(b) && !(b.getUI() instanceof GlassButtonUI)) {
                b.setUI(new GlassButtonUI());
            }
        } else if (c instanceof JComboBox<?>) {
            Container p = c.getParent();
            if (p instanceof JTable) return;
            JComboBox<?> cb = (JComboBox<?>) c;
            if (!(cb.getUI() instanceof GlassComboBoxUI)) {
                cb.setUI(new GlassComboBoxUI());
            }
        } else if (c instanceof JTextField || c instanceof JPasswordField || c instanceof JFormattedTextField) {
            Container p = c.getParent();
            if (p instanceof JTable || p instanceof JComboBox || p instanceof JSpinner) return;
            if (c instanceof JPasswordField) {
                final JComponent jc = (JComponent) c;
                if (isLafDefaultBorder(jc.getBorder())) {
                    jc.setBorder(new GlassFieldBorder(4, 12));
                    jc.addFocusListener(new FocusAdapter() {
                        @Override public void focusGained(FocusEvent e) { jc.repaint(); }
                        @Override public void focusLost(FocusEvent e) { jc.repaint(); }
                    });
                }
            } else {
                JTextField tf = (JTextField) c;
                if (!(tf.getUI() instanceof GlassTextFieldUI)) {
                    tf.setUI(new GlassTextFieldUI());
                }
            }
        } else if (c instanceof JTextArea) {
            JTextArea ta = (JTextArea) c;
            Insets m = ta.getMargin();
            if (m != null && m.left < 6) {
                ta.setMargin(new Insets(6, 8, 6, 8));
            }
        }
    }

    private static boolean isLafDefaultBorder(Border b) {
        return b == null || b instanceof UIResource || b.getClass().getName().startsWith("com.github.weisj.darklaf.");
    }

    public static void configureSmoothScroll(JScrollPane sp) {
        if (sp == null) return;
        JScrollBar vs = sp.getVerticalScrollBar();
        if (vs != null) {
            if (vs.getUnitIncrement() < 18) vs.setUnitIncrement(18);
            vs.putClientProperty("JScrollBar.fastWheelScrolling", Boolean.TRUE);
            vs.putClientProperty("JScrollBar.highlightOnScroll", Boolean.TRUE);
        }
        JScrollBar hs = sp.getHorizontalScrollBar();
        if (hs != null) {
            if (hs.getUnitIncrement() < 18) hs.setUnitIncrement(18);
            hs.putClientProperty("JScrollBar.fastWheelScrolling", Boolean.TRUE);
        }
    }
}
