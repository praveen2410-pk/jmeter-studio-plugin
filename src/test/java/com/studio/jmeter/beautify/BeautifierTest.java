package com.studio.jmeter.beautify;

import static org.junit.jupiter.api.Assertions.*;

import com.studio.jmeter.beautify.Beautifier.Language;
import org.junit.jupiter.api.Test;

class BeautifierTest {
    @Test void jsonRoundTripWithJMeterVariables() throws Exception {
        String src = "{\"id\":${userId},\"name\":\"${name}\",\"tags\":[1,2],\"o\":{}}";
        String pretty = Beautifier.beautify(src, Language.JSON);
        assertTrue(pretty.contains("\"id\": ${userId}"));
        assertEquals(src, Beautifier.minify(pretty, Language.JSON));
        assertEquals(Language.JSON, Beautifier.detect(src));
    }

    @Test void jsonPathLocator() throws Exception {
        String src = "{\"data\":{\"items\":[{\"id\":42},{\"id\":43}]}}";
        Json.Node root = Json.parse(src);
        int at = src.indexOf("43");
        assertEquals("$.data.items[1].id", Json.locate(root, at, at + 2).path);
    }

    @Test void invalidJsonReportsOffset() {
        FormatException e = assertThrows(FormatException.class, () -> Beautifier.validate("{\"a\":}", Language.JSON));
        assertTrue(e.offset >= 0);
    }

    @Test void sqlStructure() throws Exception {
        String out = Beautifier.beautify("select a,b from t where x=1 and y in (1,2) order by a", Language.SQL);
        assertTrue(out.contains("\nFROM"));
        assertTrue(out.contains("\n  AND y IN (1, 2)") || out.contains("\n  AND y IN (1,2)"));
    }

    @Test void xmlAndDetect() throws Exception {
        String src = "<a><b>1</b><c x=\"${v}\"/></a>";
        assertEquals(Language.XML, Beautifier.detect(src));
        assertTrue(Beautifier.beautify(src, Language.XML).contains("\n  <b>1</b>"));
    }

    @Test void graphql() throws Exception {
        String out = Beautifier.beautify("query Q($id: ID!) { user(id: $id) { id name friends { id } } }", Language.GRAPHQL);
        assertTrue(out.contains("\n  user(id: $id) {"));
        assertTrue(out.contains("\n    name"));
    }

    @Test void groovyBraces() throws Exception {
        String out = Beautifier.beautify("if(a){vars.put('x','1');}else{log.info('n')}", Language.GROOVY);
        assertTrue(out.contains("\n  vars.put('x', '1');"));
    }
}
