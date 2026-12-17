package com.studio.jmeter.remote;

import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.List;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;

/**
 * Installs "Remote Manager..." under JMeter's Run menu right below "Remote Exit All",
 * and keeps JMeter's Run > Remote Start/Stop/Shutdown/Exit submenus synchronized.
 */
public final class RemoteManagerMenu {
    private static final String INSTALLED_KEY = "studio.remote.manager.installed";
    private static boolean installed;

    private RemoteManagerMenu() { }

    public static synchronized void install() {
        if (installed) return;
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getMainFrame() == null) return;
        JMenuBar bar = gp.getMainFrame().getJMenuBar();
        if (bar == null) return;

        JMenu runMenu = findRunMenu(bar);
        if (runMenu == null) return;
        if (Boolean.TRUE.equals(runMenu.getClientProperty(INSTALLED_KEY))) {
            installed = true;
            return;
        }
        runMenu.putClientProperty(INSTALLED_KEY, Boolean.TRUE);
        installed = true;

        JMenuItem item = new JMenuItem("Remote Manager");
        item.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                RemoteSystemManagerDialog.open();
            }
        });

        int insertAt = -1;
        Component[] comps = runMenu.getMenuComponents();
        for (int i = 0; i < comps.length; i++) {
            if (comps[i] instanceof JMenuItem) {
                JMenuItem mi = (JMenuItem) comps[i];
                String cmd = mi.getActionCommand();
                String txt = mi.getText();
                if (ActionNames.REMOTE_EXIT_ALL.equals(cmd)
                        || (txt != null && txt.trim().equalsIgnoreCase("Remote Exit All"))) {
                    insertAt = i + 1;
                    break;
                }
            }
        }

        if (insertAt >= 0 && insertAt <= runMenu.getMenuComponentCount()) {
            runMenu.insert(item, insertAt);
        } else {
            runMenu.addSeparator();
            runMenu.add(item);
        }
    }

    /** Updates JMeter's Run > Remote Start/Stop/Shutdown/Exit submenus in place after hosts change. */
    static void syncRunRemoteSubmenus(List<String> hosts) {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getMainFrame() == null) return;
        JMenuBar bar = gp.getMainFrame().getJMenuBar();
        if (bar == null) return;
        JMenu runMenu = findRunMenu(bar);
        if (runMenu == null) return;

        for (Component c : runMenu.getMenuComponents()) {
            if (!(c instanceof JMenu)) continue;
            JMenu sub = (JMenu) c;
            String txt = sub.getText() == null ? "" : sub.getText().trim().toLowerCase();
            String actionCmd = null;
            if (txt.equals("remote start")) actionCmd = ActionNames.REMOTE_START;
            else if (txt.equals("remote stop")) actionCmd = ActionNames.REMOTE_STOP;
            else if (txt.equals("remote shutdown")) actionCmd = ActionNames.REMOTE_SHUT;
            else if (txt.equals("remote exit")) actionCmd = ActionNames.REMOTE_EXIT;
            if (actionCmd == null) continue;

            sub.removeAll();
            final String cmd = actionCmd;
            for (final String h : hosts) {
                JMenuItem mi = new JMenuItem(h);
                mi.setName(h);
                mi.setActionCommand(cmd);
                mi.addActionListener(ActionRouter.getInstance());
                sub.add(mi);
            }
            sub.setEnabled(!hosts.isEmpty());
        }
    }

    /** Triggers JMeter's built-in safe Restart (prompts to save unsaved changes first). */
    static void triggerSafeRestart(Component source) {
        final GuiPackage gp = GuiPackage.getInstance();
        if (gp == null) return;
        final Object src = source != null ? source : gp.getMainFrame();
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() {
                ActionRouter.getInstance().doActionNow(
                        new ActionEvent(src, ActionEvent.ACTION_PERFORMED, ActionNames.RESTART));
            }
        });
    }

    private static JMenu findRunMenu(JMenuBar bar) {
        for (int i = 0; i < bar.getMenuCount(); i++) {
            JMenu m = bar.getMenu(i);
            if (m != null && m.getText() != null && m.getText().trim().equalsIgnoreCase("Run")) {
                return m;
            }
        }
        return null;
    }
}
