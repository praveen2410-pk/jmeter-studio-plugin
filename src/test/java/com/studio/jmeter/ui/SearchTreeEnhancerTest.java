package com.studio.jmeter.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class SearchTreeEnhancerTest {

    @Test
    void literalReplaceRespectsCaseFlagAndDollarSigns() {
        Pattern ci = SearchTreeEnhancer.compileQuery("login", false, false);
        assertEquals("01_SignIn", SearchTreeEnhancer.replaceMatches("01_Login", ci, "SignIn", false));
        assertEquals("01_${auth}", SearchTreeEnhancer.replaceMatches("01_Login", ci, "${auth}", false));

        Pattern cs = SearchTreeEnhancer.compileQuery("login", true, false);
        assertEquals("01_Login", SearchTreeEnhancer.replaceMatches("01_Login", cs, "SignIn", false));
    }

    @Test
    void regexReplaceSupportsCaptureGroups() {
        Pattern p = SearchTreeEnhancer.compileQuery("^T(\\d+)_(.*)$", true, true);
        assertEquals("TC01 - Checkout", SearchTreeEnhancer.replaceMatches("T01_Checkout", p, "TC$1 - $2", true));
    }
}
