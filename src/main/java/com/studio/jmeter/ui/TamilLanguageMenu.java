package com.studio.jmeter.ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.WeakHashMap;
import javax.swing.ButtonGroup;
import javax.swing.DefaultButtonModel;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.MenuElement;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.TitledBorder;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.UIResource;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.action.ActionNames;
import org.apache.jmeter.gui.action.ActionRouter;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.util.JMeterUtils;
import org.apache.jmeter.util.LocaleChangeEvent;
import org.apache.jmeter.util.LocaleChangeListener;

/**
 * Adds "தமிழ் (Tamil)" ("ta" locale) into JMeter's Options > Choose Language menu
 * backed by {@code org/apache/jmeter/resources/messages_ta.properties}, ensures
 * Swing uses a Tamil-capable font (e.g. Nirmala UI on Windows), and cleanly
 * updates unmodified default element names when switching between languages.
 */
public final class TamilLanguageMenu {
    static final String TAMIL_LOCALE_CODE = "ta";
    static final String TAMIL_MENU_LABEL = "\u0BA4\u0BAE\u0BBF\u0BB4\u0BCD (Tamil)";
    static final String TAMIL_SAMPLE = "\u0BA4\u0BAE\u0BBF\u0BB4\u0BCD";

    private static final String MESSAGES_BUNDLE = "org.apache.jmeter.resources.messages";
    private static final String[] PREFERRED_TAMIL_FONTS = {
        "Nirmala UI",
        "Nirmala Text",
        "Latha",
        "Vijaya",
        "Tamil Sangam MN",
        "Noto Sans Tamil",
        "Lohit Tamil"
    };
    private static final String ASCII_SAMPLE = "ABC abc 123";
    private static final String INJECTED_KEY = "studio.lang.ta.injected";

    private static final Map<Object, Object> SAVED_LAF_DEFAULTS = new LinkedHashMap<Object, Object>();
    private static final Map<Object, Object> SAVED_UI_DEFAULTS = new LinkedHashMap<Object, Object>();
    private static final Map<Component, Font> SAVED_COMPONENT_FONTS = new WeakHashMap<Component, Font>();
    private static final Map<TitledBorder, Font> SAVED_BORDER_FONTS = new WeakHashMap<TitledBorder, Font>();

    private static boolean listenersRegistered;
    private static boolean fontsOverriddenForTamil;
    private static Locale lastSyncedTreeLocale;
    private static volatile String cachedTamilFontFamily;
    private static volatile boolean tamilFontSearched;

    private TamilLanguageMenu() { }

    public static synchronized void install() {
        Locale current = safeCurrentLocale();
        lastSyncedTreeLocale = current;
        syncFontsForLocale(current, true);
        GuiPackage gp = GuiPackage.getInstance();
        if (gp != null && gp.getMainFrame() != null) {
            installIntoMenuBar(gp.getMainFrame().getJMenuBar());
        }
        if (!listenersRegistered) {
            listenersRegistered = true;
            JMeterUtils.addLocaleChangeListener(new LocaleChangeListener() {
                @Override public void localeChanged(LocaleChangeEvent event) {
                    handleLocaleChanged(event != null ? event.getLocale() : null);
                }
            });
            UIManager.addPropertyChangeListener(new PropertyChangeListener() {
                @Override public void propertyChange(PropertyChangeEvent evt) {
                    if ("lookAndFeel".equals(evt.getPropertyName())) {
                        onLookAndFeelChanged();
                    }
                }
            });
        }
    }

    /**
     * Handles JMeter's {@link org.apache.jmeter.gui.plugin.MenuCreator#localeChanged(MenuElement)} hook
     * so JMeterMenuBar preserves the native Tamil label on our Choose Language item.
     */
    public static boolean handleMenuElementLocaleChanged(MenuElement menuElement) {
        if (menuElement == null) return false;
        Component comp = menuElement.getComponent();
        if (!(comp instanceof JMenuItem)) return false;
        JMenuItem item = (JMenuItem) comp;
        if (TAMIL_LOCALE_CODE.equals(item.getName())
                && ActionNames.CHANGE_LANGUAGE.equals(item.getActionCommand())) {
            configureTamilMenuItem(item);
            return true;
        }
        return false;
    }

    /**
     * Handles {@link org.apache.jmeter.gui.plugin.MenuCreator#localeChanged()}.
     */
    public static void onLocaleChanged() {
        handleLocaleChanged(safeCurrentLocale());
    }

    private static void handleLocaleChanged(final Locale targetLocale) {
        if (SwingUtilities.isEventDispatchThread()) {
            syncFontsForLocale(targetLocale != null ? targetLocale : safeCurrentLocale(), false);
        }
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() {
                runPostLocaleChangeRefresh(safeCurrentLocale());
            }
        });
    }

    private static synchronized void runPostLocaleChangeRefresh(Locale currentLocale) {
        Locale prevLocale = lastSyncedTreeLocale;
        boolean transitioned = prevLocale == null || !sameLocale(prevLocale, currentLocale);
        if (transitioned) {
            lastSyncedTreeLocale = currentLocale;
            updateUnmodifiedTreeElementNames(prevLocale, currentLocale);
        }

        syncFontsForLocale(currentLocale, true);
        GuiPackage gp = GuiPackage.getInstance();
        if (gp != null && gp.getMainFrame() != null) {
            JMenuBar mb = gp.getMainFrame().getJMenuBar();
            installIntoMenuBar(mb);
            if (mb != null) {
                mb.revalidate();
                mb.repaint();
            }
        }
    }

    private static void updateUnmodifiedTreeElementNames(Locale prevLocale, Locale newLocale) {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) return;
        JMeterTreeModel treeModel = gp.getTreeModel();
        Object rootObj = treeModel.getRoot();
        if (!(rootObj instanceof JMeterTreeNode)) return;

        boolean wasDirty = gp.isDirty();
        boolean anyRenamed = renameNodeRecursive(
                gp,
                treeModel,
                (JMeterTreeNode) rootObj,
                prevLocale,
                newLocale
        );
        if (anyRenamed) {
            try {
                gp.refreshCurrentGui();
            } catch (Throwable ignore) {
            }
            gp.setDirty(wasDirty);
            if (gp.getMainFrame() != null && gp.getMainFrame().getTree() != null) {
                gp.getMainFrame().getTree().revalidate();
                gp.getMainFrame().getTree().repaint();
            }
        }
    }

    private static boolean renameNodeRecursive(
            GuiPackage gp,
            JMeterTreeModel treeModel,
            JMeterTreeNode node,
            Locale prevLocale,
            Locale newLocale) {
        boolean anyRenamed = false;
        TestElement te = node.getTestElement();
        if (te != null) {
            try {
                JMeterGUIComponent gui = gp.getGui(te);
                if (gui != null) {
                    String updated = resolveUpdatedDefaultName(
                            te.getName(),
                            gui.getLabelResource(),
                            gui.getStaticLabel(),
                            prevLocale,
                            newLocale
                    );
                    if (updated != null && !updated.equals(te.getName())) {
                        te.setName(updated);
                        treeModel.nodeChanged(node);
                        anyRenamed = true;
                    }
                }
            } catch (Throwable ignore) {
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            Object child = node.getChildAt(i);
            if (child instanceof JMeterTreeNode) {
                if (renameNodeRecursive(gp, treeModel, (JMeterTreeNode) child, prevLocale, newLocale)) {
                    anyRenamed = true;
                }
            }
        }
        return anyRenamed;
    }

    /**
     * Returns {@code newStaticLabel} only when {@code currentName} matches an unmodified default
     * label for {@code labelResource} in one of the previous/English/Tamil resource bundles,
     * leaving user-customized element names untouched.
     */
    static String resolveUpdatedDefaultName(
            String currentName,
            String labelResource,
            String newStaticLabel,
            Locale prevLocale,
            Locale newLocale) {
        if (currentName == null || labelResource == null || newStaticLabel == null) return null;
        if (currentName.equals(newStaticLabel)) return null;

        Set<Locale> candidates = new LinkedHashSet<Locale>();
        if (prevLocale != null) candidates.add(prevLocale);
        candidates.add(Locale.ROOT);
        candidates.add(Locale.ENGLISH);
        candidates.add(new Locale(TAMIL_LOCALE_CODE));
        if (newLocale != null) candidates.add(newLocale);

        for (Locale candidate : candidates) {
            String candidateLabel = getBundleLabel(candidate, labelResource);
            if (candidateLabel != null && currentName.equals(candidateLabel)) {
                return newStaticLabel;
            }
        }
        return null;
    }

    private static String getBundleLabel(Locale locale, String key) {
        try {
            ResourceBundle bundle = ResourceBundle.getBundle(MESSAGES_BUNDLE, locale);
            if (bundle.containsKey(key)) {
                return bundle.getString(key);
            }
        } catch (MissingResourceException ignore) {
        }
        return null;
    }

    private static boolean sameLocale(Locale a, Locale b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.getLanguage().equalsIgnoreCase(b.getLanguage())
                && a.getCountry().equalsIgnoreCase(b.getCountry());
    }

    private static synchronized void onLookAndFeelChanged() {
        SAVED_LAF_DEFAULTS.clear();
        SAVED_UI_DEFAULTS.clear();
        SAVED_COMPONENT_FONTS.clear();
        SAVED_BORDER_FONTS.clear();
        fontsOverriddenForTamil = false;
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() {
                syncLocaleFonts(true);
                GuiPackage gp = GuiPackage.getInstance();
                if (gp != null && gp.getMainFrame() != null) {
                    installIntoMenuBar(gp.getMainFrame().getJMenuBar());
                }
            }
        });
    }

    static boolean installIntoMenuBar(JMenuBar menuBar) {
        if (menuBar == null) return false;
        JMenu langMenu = findChooseLanguageMenu(menuBar);
        if (langMenu == null) return false;

        JMenuItem existing = findTamilItem(langMenu);
        if (existing != null) {
            attachToLanguageButtonGroup(langMenu, existing);
            configureTamilMenuItem(existing);
            langMenu.putClientProperty(INJECTED_KEY, Boolean.TRUE);
            return true;
        }

        JRadioButtonMenuItem tamil = new JRadioButtonMenuItem(TAMIL_MENU_LABEL);
        tamil.setName(TAMIL_LOCALE_CODE);
        tamil.setActionCommand(ActionNames.CHANGE_LANGUAGE);
        tamil.addActionListener(ActionRouter.getInstance());
        attachToLanguageButtonGroup(langMenu, tamil);
        configureTamilMenuItem(tamil);
        langMenu.add(tamil);
        langMenu.putClientProperty(INJECTED_KEY, Boolean.TRUE);
        return true;
    }

    private static void attachToLanguageButtonGroup(JMenu langMenu, JMenuItem tamilItem) {
        if (langMenu == null || tamilItem == null) return;
        for (int i = 0; i < langMenu.getItemCount(); i++) {
            JMenuItem sibling = langMenu.getItem(i);
            if (sibling != null && sibling != tamilItem
                    && sibling.getModel() instanceof DefaultButtonModel) {
                ButtonGroup group = ((DefaultButtonModel) sibling.getModel()).getGroup();
                if (group != null) {
                    group.add(tamilItem);
                    return;
                }
            }
        }
    }

    private static void configureTamilMenuItem(JMenuItem item) {
        item.setText(TAMIL_MENU_LABEL);
        item.setSelected(isTamilLocale(safeCurrentLocale()));
        ensureComponentCanDisplayTamil(item);
    }

    private static JMenuItem findTamilItem(JMenu langMenu) {
        for (int i = 0; i < langMenu.getItemCount(); i++) {
            JMenuItem item = langMenu.getItem(i);
            if (item != null && TAMIL_LOCALE_CODE.equals(item.getName())) {
                return item;
            }
        }
        return null;
    }

    static void syncLocaleFonts(boolean refreshWindows) {
        syncFontsForLocale(safeCurrentLocale(), refreshWindows);
    }

    static synchronized void syncFontsForLocale(Locale locale, boolean refreshWindows) {
        boolean tamilActive = isTamilLocale(locale);
        if (tamilActive) {
            String tamilFont = resolveTamilFontFamily();
            if (tamilFont == null) return;
            patchDefaultsTable(UIManager.getLookAndFeelDefaults(), SAVED_LAF_DEFAULTS, tamilFont);
            patchDefaultsTable(UIManager.getDefaults(), SAVED_UI_DEFAULTS, tamilFont);
            fontsOverriddenForTamil = true;
            if (refreshWindows) {
                refreshOpenWindows(tamilFont);
            }
        } else if (fontsOverriddenForTamil) {
            restoreDefaultsTable(UIManager.getLookAndFeelDefaults(), SAVED_LAF_DEFAULTS);
            restoreDefaultsTable(UIManager.getDefaults(), SAVED_UI_DEFAULTS);
            restoreExplicitFonts();
            fontsOverriddenForTamil = false;
            if (refreshWindows) {
                refreshOpenWindows(null);
            }
        }
    }

    static boolean patchDefaultsTable(UIDefaults table, Map<Object, Object> snapshot, String tamilFamily) {
        if (table == null || tamilFamily == null) return false;
        boolean changed = false;
        List<Map.Entry<Object, Object>> entries = new ArrayList<Map.Entry<Object, Object>>(table.entrySet());
        for (Map.Entry<Object, Object> entry : entries) {
            Object key = entry.getKey();
            if (!isPatchableFontKey(key)) continue;
            Font current = table.getFont(key);
            if (current == null || canDisplayTamil(current)) continue;
            if (!snapshot.containsKey(key)) {
                snapshot.put(key, entry.getValue());
            }
            table.put(key, withFontFamily(current, tamilFamily, current instanceof UIResource));
            changed = true;
        }
        return changed;
    }

    static void restoreDefaultsTable(UIDefaults table, Map<Object, Object> snapshot) {
        if (table == null || snapshot.isEmpty()) return;
        for (Map.Entry<Object, Object> entry : snapshot.entrySet()) {
            table.put(entry.getKey(), entry.getValue());
        }
        snapshot.clear();
    }

    private static boolean isPatchableFontKey(Object key) {
        if (key == null) return false;
        String name = key.toString();
        if (name.startsWith("[jmeter]")) {
            return false;
        }
        return name.toLowerCase(Locale.ROOT).contains("font");
    }

    private static void refreshOpenWindows(final String tamilFamily) {
        Runnable task = new Runnable() {
            @Override public void run() {
                for (Window window : Window.getWindows()) {
                    if (window == null) continue;
                    SwingUtilities.updateComponentTreeUI(window);
                    refreshJFactoryIfPresent(window);
                    if (tamilFamily != null) {
                        applyTamilFontFallbackTree(window, tamilFamily);
                    } else if (window instanceof RootPaneContainer) {
                        JMenuBar mb = ((RootPaneContainer) window).getRootPane() != null
                                ? ((RootPaneContainer) window).getRootPane().getJMenuBar()
                                : null;
                        if (mb != null) installIntoMenuBar(mb);
                    }
                    window.revalidate();
                    window.repaint();
                }
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
    }

    private static void refreshJFactoryIfPresent(Window window) {
        if (!(window instanceof RootPaneContainer)) return;
        JComponent rootPane = ((RootPaneContainer) window).getRootPane();
        if (rootPane == null) return;
        try {
            Class<?> jFactoryClass = Class.forName("org.apache.jorphan.gui.JFactory");
            Method updateUi = jFactoryClass.getMethod("updateUi", JComponent.class);
            updateUi.invoke(null, rootPane);
        } catch (Throwable ignore) {
            // Optional when running outside full JMeter runtime.
        }
    }

    private static void applyTamilFontFallbackTree(Component component, String tamilFamily) {
        if (component == null) return;
        patchSingleComponentFont(component, tamilFamily);
        if (component instanceof JComponent) {
            applyTamilFontFallbackBorder(((JComponent) component).getBorder(), tamilFamily);
        }
        if (component instanceof JTree) {
            Object renderer = ((JTree) component).getCellRenderer();
            if (renderer instanceof Component) {
                patchSingleComponentFont((Component) renderer, tamilFamily);
            }
        }
        if (component instanceof JTable) {
            JTable table = (JTable) component;
            if (table.getTableHeader() != null) {
                patchSingleComponentFont(table.getTableHeader(), tamilFamily);
            }
        }
        if (component instanceof JMenu) {
            JMenu menu = (JMenu) component;
            for (int i = 0; i < menu.getMenuComponentCount(); i++) {
                applyTamilFontFallbackTree(menu.getMenuComponent(i), tamilFamily);
            }
        }
        if (component instanceof JTabbedPane) {
            JTabbedPane tabs = (JTabbedPane) component;
            for (int i = 0; i < tabs.getTabCount(); i++) {
                applyTamilFontFallbackTree(tabs.getTabComponentAt(i), tamilFamily);
            }
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                applyTamilFontFallbackTree(child, tamilFamily);
            }
        }
    }

    private static void patchSingleComponentFont(Component component, String tamilFamily) {
        Font font = component.getFont();
        if (font != null && !canDisplayTamil(font)) {
            if (!SAVED_COMPONENT_FONTS.containsKey(component)) {
                SAVED_COMPONENT_FONTS.put(component, font);
            }
            component.setFont(withFontFamily(font, tamilFamily, font instanceof UIResource));
        }
    }

    private static void applyTamilFontFallbackBorder(Border border, String tamilFamily) {
        if (border instanceof TitledBorder) {
            TitledBorder titled = (TitledBorder) border;
            Font bf = titled.getTitleFont();
            if (bf != null && !canDisplayTamil(bf)) {
                if (!SAVED_BORDER_FONTS.containsKey(titled)) {
                    SAVED_BORDER_FONTS.put(titled, bf);
                }
                titled.setTitleFont(withFontFamily(bf, tamilFamily, bf instanceof UIResource));
            }
        } else if (border instanceof CompoundBorder) {
            CompoundBorder cb = (CompoundBorder) border;
            applyTamilFontFallbackBorder(cb.getOutsideBorder(), tamilFamily);
            applyTamilFontFallbackBorder(cb.getInsideBorder(), tamilFamily);
        }
    }

    private static synchronized void restoreExplicitFonts() {
        for (Map.Entry<Component, Font> entry : SAVED_COMPONENT_FONTS.entrySet()) {
            if (entry.getKey() != null) {
                entry.getKey().setFont(entry.getValue());
            }
        }
        SAVED_COMPONENT_FONTS.clear();
        for (Map.Entry<TitledBorder, Font> entry : SAVED_BORDER_FONTS.entrySet()) {
            if (entry.getKey() != null) {
                entry.getKey().setTitleFont(entry.getValue());
            }
        }
        SAVED_BORDER_FONTS.clear();
    }

    static void ensureComponentCanDisplayTamil(Component component) {
        if (component == null) return;
        Font current = component.getFont();
        if (current != null && canDisplayTamil(current)) return;
        String tamilFont = resolveTamilFontFamily();
        if (tamilFont == null) return;
        Font base = current != null ? current : new Font(Font.DIALOG, Font.PLAIN, 12);
        component.setFont(withFontFamily(base, tamilFont, false));
    }

    static Font withFontFamily(Font source, String family, boolean uiResource) {
        Font derived = new Font(family, source.getStyle(), source.getSize());
        if (source.getSize2D() != source.getSize()) {
            derived = derived.deriveFont(source.getSize2D());
        }
        return uiResource ? new FontUIResource(derived) : derived;
    }

    static boolean canDisplayTamil(Font font) {
        return font != null && font.canDisplayUpTo(TAMIL_SAMPLE) == -1;
    }

    static String resolveTamilFontFamily() {
        if (tamilFontSearched) {
            return cachedTamilFontFamily;
        }
        tamilFontSearched = true;
        try {
            String[] available = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
            for (String preferred : PREFERRED_TAMIL_FONTS) {
                for (String family : available) {
                    if (preferred.equalsIgnoreCase(family) && supportsTamilAndLatin(family)) {
                        cachedTamilFontFamily = family;
                        return cachedTamilFontFamily;
                    }
                }
            }
            for (String family : available) {
                if (supportsTamilAndLatin(family)) {
                    cachedTamilFontFamily = family;
                    return cachedTamilFontFamily;
                }
            }
        } catch (Throwable ignore) {
            // Headless / restricted font environment.
        }
        return null;
    }

    private static boolean supportsTamilAndLatin(String family) {
        Font plain = new Font(family, Font.PLAIN, 12);
        return canDisplayTamil(plain) && plain.canDisplayUpTo(ASCII_SAMPLE) == -1;
    }

    static boolean isTamilLocale(Locale locale) {
        return locale != null && TAMIL_LOCALE_CODE.equalsIgnoreCase(locale.getLanguage());
    }

    private static Locale safeCurrentLocale() {
        try {
            Locale loc = JMeterUtils.getLocale();
            if (loc != null) return loc;
        } catch (Throwable ignore) {
        }
        return Locale.getDefault();
    }

    private static JMenu findChooseLanguageMenu(JMenuBar menuBar) {
        String localizedOption = safeRes("option", "Options").toLowerCase(Locale.ROOT);
        String localizedLang = safeRes("choose_language", "Choose Language").toLowerCase(Locale.ROOT);
        for (int i = 0; i < menuBar.getMenuCount(); i++) {
            JMenu m = menuBar.getMenu(i);
            if (m == null) continue;
            if (isOptionsMenu(m, localizedOption)) {
                for (Component c : m.getMenuComponents()) {
                    if (c instanceof JMenu && isChooseLanguageMenu((JMenu) c, localizedLang)) {
                        return (JMenu) c;
                    }
                }
            }
        }
        return null;
    }

    private static boolean isOptionsMenu(JMenu menu, String localizedOption) {
        String name = menu.getName();
        if ("option".equalsIgnoreCase(name) || "options".equalsIgnoreCase(name)) {
            return true;
        }
        String text = menu.getText();
        if (text == null) return false;
        String lower = text.trim().toLowerCase(Locale.ROOT);
        return lower.equals("options") || lower.contains("option") || lower.equals(localizedOption);
    }

    private static boolean isChooseLanguageMenu(JMenu menu, String localizedLang) {
        if ("choose_language".equalsIgnoreCase(menu.getName())) {
            return true;
        }
        String text = menu.getText();
        if (text == null) return false;
        String lower = text.trim().toLowerCase(Locale.ROOT);
        return (lower.contains("choose") && lower.contains("language"))
                || lower.equals(localizedLang)
                || lower.contains("\u0BAE\u0BCA\u0BB4\u0BBF");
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
