package com.studio.jmeter;

import com.studio.jmeter.align.TransactionSamplerPrefixer;
import com.studio.jmeter.align.TreeAlignContextMenu;
import com.studio.jmeter.compare.JmxCompareDialog;
import com.studio.jmeter.git.GitBackupDialog;
import com.studio.jmeter.git.JmxAutoBackupHook;
import com.studio.jmeter.mapper.VisualMapperFrame;
import com.studio.jmeter.remote.RemoteManagerMenu;
import com.studio.jmeter.sla.SlaHighlighterInstaller;
import com.studio.jmeter.ui.Gui;
import com.studio.jmeter.ui.JmxTreeUndoManager;
import com.studio.jmeter.ui.LiquidGlassInstaller;
import com.studio.jmeter.ui.SearchTreeEnhancer;
import com.studio.jmeter.ui.TamilLanguageMenu;
import com.studio.jmeter.ui.TextComponentDecorator;
import com.studio.jmeter.ui.VariableInspectorDialog;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import org.apache.jmeter.gui.plugin.MenuCreator;

/**
 * Entry point. JMeter discovers every MenuCreator in lib/ext at GUI start-up; creating this one adds the top-level
 * "Studio" menu and installs the right-click / keyboard hooks for all text editors.
 */
public class StudioMenu implements MenuCreator {
    private JMenu menu;

    @Override public JMenuItem[] getMenuItemsAtLocation(MENU_LOCATION location) { return new JMenuItem[0]; }

    @Override public JMenu[] getTopLevelMenus() {
        if (menu == null) menu = build();
        return new JMenu[]{menu};
    }

    @Override public boolean localeChanged(MenuElement m) {
        return TamilLanguageMenu.handleMenuElementLocaleChanged(m);
    }

    @Override public void localeChanged() {
        TamilLanguageMenu.onLocaleChanged();
    }

    private JMenu build() {
        javax.swing.SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                TextComponentDecorator.install();
                TreeAlignContextMenu.install();
                TransactionSamplerPrefixer.install();
                SearchTreeEnhancer.install();
                SlaHighlighterInstaller.install();
                RemoteManagerMenu.install();
                TamilLanguageMenu.install();
                LiquidGlassInstaller.install();
                JmxAutoBackupHook.install();
                JmxTreeUndoManager.install();
            }
        });
        JMenu m = new JMenu("Studio");
        int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMask() | KeyEvent.ALT_DOWN_MASK;
        add(m, "Variable Inspector", KeyStroke.getKeyStroke(KeyEvent.VK_I, mask), new Runnable() { public void run() { VariableInspectorDialog.open(); } });
        add(m, "Visual Mapper", KeyStroke.getKeyStroke(KeyEvent.VK_M, mask), new Runnable() { public void run() { VisualMapperFrame.open(); } });
        add(m, "Compare JMX", KeyStroke.getKeyStroke(KeyEvent.VK_D, mask), new Runnable() { public void run() { JmxCompareDialog.open(); } });
        add(m, "Git & JMX Backup", KeyStroke.getKeyStroke(KeyEvent.VK_G, mask), new Runnable() { public void run() { GitBackupDialog.open(); } });
        m.addSeparator();
        add(m, "About Studio plugin", null, new Runnable() {
            public void run() {
                Gui.info(Gui.frame(), "Studio JMeter Plugin 1.0.0\n\n"
                        + "Top Menu (Studio):\n"
                        + "  - Variable Inspector (Ctrl+Alt+I) | Visual Mapper (Ctrl+Alt+M) | Compare JMX (Ctrl+Alt+D) | Git & JMX Backup (Ctrl+Alt+G)\n\n"
                        + "Right-Click & Editor Tools:\n"
                        + "  - Studio: Beautifier & Linter, Variables (${ / Ctrl+Space auto-complete), Correlation, Ctrl+Z / Ctrl+Y Undo & Redo\n"
                        + "  - Tree: Name Alignment, Transaction Child Prefixing, Dynamic Pacing Setup\n"
                        + "  - Search & Listeners: Enhanced Ctrl+F Search, SLA Highlighter, Table Copy/Edit\n\n"
                        + "Options & Tools:\n"
                        + "  - Remote System Manager | Dark Liquid Glass (Look & Feel) | Tamil Language");
            }
        });
        return m;
    }

    private static void add(JMenu m, String text, KeyStroke ks, final Runnable r) {
        JMenuItem mi = new JMenuItem(text);
        if (ks != null) mi.setAccelerator(ks);
        mi.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { r.run(); } });
        m.add(mi);
    }
}
