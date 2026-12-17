package com.studio.jmeter.ui;

import java.awt.Component;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jmeter.util.LocaleChangeEvent;
import org.apache.jmeter.util.LocaleChangeListener;

/**
 * Adds "தமிழ் (Tamil)" ("ta" locale) into JMeter's Options > Choose Language menu
 * backed by {@code org/apache/jmeter/resources/messages_ta.properties}.
 */
public final class TamilLanguageMenu {
    private static final String INJECTED_KEY = "studio.lang.ta.injected";
    private static boolean listenerRegistered;

    private TamilLanguageMenu() { }

    public static synchronized void install() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getMainFrame() == null) return;
        installIntoMenuBar(gp.getMainFrame().getJMenuBar());
        if (!listenerRegistered) {
            listenerRegistered = true;
            JMeterUtils.addLocaleChangeListener(new LocaleChangeListener() {
                @Override public void localeChanged(LocaleChangeEvent event) {
                    SwingUtilities.invokeLater(new Runnable() {
                        @Override public void run() {
                            GuiPackage g = GuiPackage.getInstance();
                            if (g != null && g.getMainFrame() != null) {
                                installIntoMenuBar(g.getMainFrame().getJMenuBar());
                            }
                        }
                    });
                }
            });
        }
    }

    static boolean installIntoMenuBar(JMenuBar menuBar) {
        if (menuBar == null) return false;
        JMenu langMenu = findChooseLanguageMenu(menuBar);
        if (langMenu == null) return false;
        if (Boolean.TRUE.equals(langMenu.getClientProperty(INJECTED_KEY))) return true;
        langMenu.putClientProperty(INJECTED_KEY, Boolean.TRUE);

        JMenuItem tamil = new JMenuItem("\u0BA4\u0BAE\u0BBF\u0BB4\u0BCD (Tamil)");
        tamil.setName("ta");
        tamil.setActionCommand(ActionNames.CHANGE_LANGUAGE);
        tamil.addActionListener(ActionRouter.getInstance());
        langMenu.add(tamil);
        return true;
    }

    private static JMenu findChooseLanguageMenu(JMenuBar menuBar) {
        String localizedOptions = safeRes("options", "Options").toLowerCase();
        String localizedLang = safeRes("choose_language", "Choose Language").toLowerCase();
        for (int i = 0; i < menuBar.getMenuCount(); i++) {
            JMenu m = menuBar.getMenu(i);
            if (m == null || m.getText() == null) continue;
            String t = m.getText().trim().toLowerCase();
            if (t.equals("options") || t.contains("option") || t.equals(localizedOptions)) {
                for (Component c : m.getMenuComponents()) {
                    if (c instanceof JMenu && ((JMenu) c).getText() != null) {
                        String sub = ((JMenu) c).getText().trim().toLowerCase();
                        if ((sub.contains("choose") && sub.contains("language"))
                                || sub.equals(localizedLang)
                                || sub.contains("\u0BAE\u0BCA\u0BB4\u0BBF")) {
                            return (JMenu) c;
                        }
                    }
                }
            }
        }
        return null;
    }

    private static String safeRes(String key, String fallback) {
        try {
            String v = JMeterUtils.getResString(key);
            return (v == null || v.startsWith("[res_key=")) ? fallback : v;
        } catch (Exception ignore) {
            return fallback;
        }
    }
}
