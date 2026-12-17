package com.studio.jmeter;

import com.studio.jmeter.align.TreeAlignContextMenu;
import com.studio.jmeter.compare.JmxCompareDialog;
import com.studio.jmeter.mapper.VisualMapperFrame;
import com.studio.jmeter.remote.RemoteManagerMenu;
import com.studio.jmeter.sla.SlaHighlighterInstaller;
import com.studio.jmeter.ui.Gui;
import com.studio.jmeter.ui.LiquidGlassInstaller;
import com.studio.jmeter.ui.SearchTreeEnhancer;
import com.studio.jmeter.ui.TextComponentDecorator;
import com.studio.jmeter.ui.VariableInspectorDialog;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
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

    @Override public boolean localeChanged(MenuElement m) { return false; }

    @Override public void localeChanged() { }

    private JMenu build() {
        javax.swing.SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                TextComponentDecorator.install();
                TreeAlignContextMenu.install();
                SearchTreeEnhancer.install();
                SlaHighlighterInstaller.install();
                RemoteManagerMenu.install();
                LiquidGlassInstaller.install();
            }
        });
        JMenu m = new JMenu("Studio");
        int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMask() | KeyEvent.ALT_DOWN_MASK;
        add(m, "Variable Inspector", KeyStroke.getKeyStroke(KeyEvent.VK_I, mask), new Runnable() { public void run() { VariableInspectorDialog.open(); } });
        add(m, "Visual Mapper", KeyStroke.getKeyStroke(KeyEvent.VK_M, mask), new Runnable() { public void run() { VisualMapperFrame.open(); } });
        add(m, "Compare JMX", KeyStroke.getKeyStroke(KeyEvent.VK_D, mask), new Runnable() { public void run() { JmxCompareDialog.open(); } });
        m.addSeparator();
        final JCheckBoxMenuItem darkGlassItem = new JCheckBoxMenuItem("Dark Liquid Glass",
                LiquidGlassInstaller.isDarkGlassEnabled());
        darkGlassItem.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                LiquidGlassInstaller.setDarkGlassEnabled(darkGlassItem.isSelected(), darkGlassItem);
            }
        });
        LiquidGlassInstaller.addStateChangeListener(new Runnable() {
            @Override public void run() { darkGlassItem.setSelected(LiquidGlassInstaller.isDarkGlassEnabled()); }
        });
        m.addMenuListener(new MenuListener() {
            @Override public void menuSelected(MenuEvent e) {
                darkGlassItem.setSelected(LiquidGlassInstaller.isDarkGlassEnabled());
            }
            @Override public void menuDeselected(MenuEvent e) { }
            @Override public void menuCanceled(MenuEvent e) { }
        });
        m.add(darkGlassItem);
        m.addSeparator();
        add(m, "About Studio plugin", null, new Runnable() {
            public void run() {
                Gui.info(Gui.frame(), "Studio JMeter Plugin 1.1.0\n\nRight-click any text field/body > Studio: Beautifier, Variables, JSON Path.\n"
                        + "Type ${ for variable auto-complete (Ctrl+Space also works).\n"
                        + "Studio > Compare JMX for smart correlation-aware JMX comparison & CSV export.\n"
                        + "Add > Listener > Studio Execution Mapper for the live execution map.");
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
