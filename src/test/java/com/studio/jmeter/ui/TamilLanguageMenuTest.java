package com.studio.jmeter.ui;

import org.apache.jmeter.gui.action.ActionNames;
import org.junit.jupiter.api.Test;

import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import java.util.Locale;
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
        chooseLanguage.add(new JMenuItem("English"));
        chooseLanguage.add(new JMenuItem("French"));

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
        assertEquals(ActionNames.CHANGE_LANGUAGE, tamilItem.getActionCommand());
        assertTrue(tamilItem.getText().contains("Tamil"));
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
                "threadgroup",
                "aggregate_report",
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
    }
}
