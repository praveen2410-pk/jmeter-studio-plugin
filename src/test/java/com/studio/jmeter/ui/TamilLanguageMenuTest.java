package com.studio.jmeter.ui;

import org.apache.jmeter.gui.action.ActionNames;
import org.junit.jupiter.api.Test;

import javax.swing.ButtonGroup;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.LookAndFeel;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.metal.MetalLookAndFeel;
import java.awt.Font;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;

import static org.junit.jupiter.api.Assertions.*;

class TamilLanguageMenuTest {

    @Test
    void installsTamilMenuItemIdempotentlyIntoChooseLanguageMenu() {
        JMenuBar menuBar = new JMenuBar();
        JMenu optionsMenu = new JMenu("Options");
        optionsMenu.setName("options");

        JMenu chooseLanguage = new JMenu("Choose Language");
        chooseLanguage.setName("choose_language");
        ButtonGroup group = new ButtonGroup();
        JRadioButtonMenuItem english = new JRadioButtonMenuItem("English", true);
        JRadioButtonMenuItem french = new JRadioButtonMenuItem("French");
        group.add(english);
        group.add(french);
        chooseLanguage.add(english);
        chooseLanguage.add(french);

        optionsMenu.add(chooseLanguage);
        menuBar.add(optionsMenu);

        assertTrue(TamilLanguageMenu.installIntoMenuBar(menuBar));
        assertTrue(TamilLanguageMenu.installIntoMenuBar(menuBar));

        int tamilCount = 0;
        JMenuItem tamilItem = null;
        for (int i = 0; i < chooseLanguage.getItemCount(); i++) {
            JMenuItem item = chooseLanguage.getItem(i);
            if (item != null && "ta".equals(item.getName())) {
                tamilCount++;
                tamilItem = item;
            }
        }

        assertEquals(1, tamilCount);
        assertNotNull(tamilItem);
        assertTrue(tamilItem instanceof JRadioButtonMenuItem);
        assertEquals(ActionNames.CHANGE_LANGUAGE, tamilItem.getActionCommand());
        assertTrue(tamilItem.getText().contains("Tamil"));

        tamilItem.setSelected(true);
        assertTrue(tamilItem.isSelected());
        assertFalse(english.isSelected());

        String tamilFont = TamilLanguageMenu.resolveTamilFontFamily();
        if (tamilFont != null) {
            assertTrue(TamilLanguageMenu.canDisplayTamil(tamilItem.getFont()));
        }
    }

    @Test
    void findsLocalizedOptionsMenuByJMeterNameAndPreservesTamilMenuLabelOnLocaleChange() {
        JMenuBar menuBar = new JMenuBar();
        JMenu optionsMenu = new JMenu("\u0bb5\u0bbf\u0bb0\u0bc1\u0baa\u0bcd\u0baa\u0b99\u0bcd\u0b95\u0bb3\u0bcd");
        optionsMenu.setName("option");

        JMenu chooseLanguage = new JMenu("\u0bae\u0bca\u0bb4\u0bbf\u0baf\u0bc8\u0ba4\u0bcd \u0ba4\u0bc7\u0bb0\u0bcd\u0ba8\u0bcd\u0ba4\u0bc6\u0b9f\u0bc1\u0b95\u0bcd\u0b95\u0bb5\u0bc1\u0bae\u0bcd");
        chooseLanguage.setName("choose_language");
        optionsMenu.add(chooseLanguage);
        menuBar.add(optionsMenu);

        assertTrue(TamilLanguageMenu.installIntoMenuBar(menuBar));

        JMenuItem item = chooseLanguage.getItem(0);
        assertNotNull(item);
        item.setText("ta");
        assertTrue(TamilLanguageMenu.handleMenuElementLocaleChanged(item));
        assertEquals(TamilLanguageMenu.TAMIL_MENU_LABEL, item.getText());
    }

    @Test
    void patchesAndRestoresMetalLookAndFeelDefaultsWhenTamilFontAvailable() throws Exception {
        String tamilFont = TamilLanguageMenu.resolveTamilFontFamily();
        if (tamilFont == null) {
            return;
        }

        LookAndFeel previous = UIManager.getLookAndFeel();
        try {
            UIManager.setLookAndFeel(new MetalLookAndFeel());
            UIDefaults lafDefaults = UIManager.getLookAndFeelDefaults();
            Font beforeLabelFont = lafDefaults.getFont("Label.font");
            Font jmeterCustom = new Font("Dialog", Font.BOLD, 14);
            lafDefaults.put("[jmeter]Label.bigFont", jmeterCustom);

            Map<Object, Object> snapshot = new LinkedHashMap<Object, Object>();
            boolean patched = TamilLanguageMenu.patchDefaultsTable(lafDefaults, snapshot, tamilFont);
            if (!TamilLanguageMenu.canDisplayTamil(beforeLabelFont)) {
                assertTrue(patched);
                Font afterLabelFont = lafDefaults.getFont("Label.font");
                assertTrue(TamilLanguageMenu.canDisplayTamil(afterLabelFont));
                assertEquals(beforeLabelFont.getSize(), afterLabelFont.getSize());
                assertEquals(beforeLabelFont.getStyle(), afterLabelFont.getStyle());
            }
            assertSame(jmeterCustom, lafDefaults.get("[jmeter]Label.bigFont"));

            TamilLanguageMenu.restoreDefaultsTable(lafDefaults, snapshot);
            assertEquals(beforeLabelFont.getFamily(), lafDefaults.getFont("Label.font").getFamily());
            assertTrue(snapshot.isEmpty());
        } finally {
            if (previous != null) {
                UIManager.setLookAndFeel(previous);
            }
        }
    }

    @Test
    void tamilResourceBundleLoadsCoreMenusAndElements() {
        ResourceBundle bundle = ResourceBundle.getBundle(
                "org.apache.jmeter.resources.messages",
                new Locale("ta")
        );

        String[] keys = {
                "file",
                "run",
                "option",
                "test_plan",
                "testplan_comments",
                "number_of_threads",
                "web_testing_title",
                "threadgroup",
                "aggregate_report",
                "average",
                "view_results_tree_title"
        };

        for (String key : keys) {
            assertTrue(bundle.containsKey(key), "Missing key: " + key);
            String value = bundle.getString(key);
            assertNotNull(value);
            assertFalse(value.trim().isEmpty(), "Empty translation for key: " + key);
            assertTrue(
                    value.chars().anyMatch(ch -> ch >= 0x0B80 && ch <= 0x0BFF),
                    "Expected Tamil script characters for key: " + key + " -> " + value
            );
        }
        assertFalse(bundle.getString("open").endsWith("..."));
    }

    @Test
    void switchesUnmodifiedDefaultElementNamesCleanlyBothWaysWhilePreservingCustomNames() {
        Locale ta = new Locale("ta");
        Locale en = Locale.ENGLISH;
        ResourceBundle taBundle = ResourceBundle.getBundle("org.apache.jmeter.resources.messages", ta);
        String tamilThreadGroup = taBundle.getString("threadgroup");

        // Tamil -> English reverts unmodified default name back to English
        assertEquals(
                "Thread Group",
                TamilLanguageMenu.resolveUpdatedDefaultName(
                        tamilThreadGroup,
                        "threadgroup",
                        "Thread Group",
                        ta,
                        en
                )
        );

        // English -> Tamil translates unmodified default name to Tamil
        assertEquals(
                tamilThreadGroup,
                TamilLanguageMenu.resolveUpdatedDefaultName(
                        "Thread Group",
                        "threadgroup",
                        tamilThreadGroup,
                        en,
                        ta
                )
        );

        // User-customized element names must never be overwritten
        assertNull(
                TamilLanguageMenu.resolveUpdatedDefaultName(
                        "Order_Flow_TG",
                        "threadgroup",
                        "Thread Group",
                        ta,
                        en
                )
        );
    }
}
