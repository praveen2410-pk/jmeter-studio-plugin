package com.studio.jmeter.beautify;

import static org.junit.jupiter.api.Assertions.*;

import com.studio.jmeter.beautify.Beautifier.Language;
import java.util.List;
import org.junit.jupiter.api.Test;

class LinterTest {
    @Test void groovyMissingSemicolonsAreFlaggedAndFixed() {
        String src = "def id=vars.get(\"userId\");\nif(id==null) {\n  log.error(\"Failed: \"+id)\n  SampleResult.setSuccessful(false)\n} else {\n  vars.put(\"s\", \"OK\");\n  log.info(\"Success\")\n}\n";
        List<Issue> is = Linter.lint(src, Language.GROOVY);
        assertEquals(3, is.size());
        assertTrue(is.get(0).warning && is.get(0).fixable());
        String fixed = Linter.fixAll(src, Language.GROOVY, true);
        assertTrue(fixed.contains("log.error(\"Failed: \"+id);"));
        assertTrue(Linter.lint(fixed, Language.GROOVY).isEmpty());
    }

    @Test void jsonRepairs() {
        String fixed = Linter.fixAll("{\"a\":1 \"b\":[1,2,],'c':'x', d:True, \"e\":{\"f\":${x}}", Language.JSON, false);
        assertTrue(Linter.lint(fixed, Language.JSON).isEmpty());
        assertEquals("{\"a\":1, \"b\":[1,2],\"c\":\"x\", \"d\":true, \"e\":{\"f\":${x}}}", fixed);
    }

    @Test void xmlAndSqlRepairs() {
        assertEquals("<a><b>1</b><d>x &amp; y</d></a>", Linter.fixAll("<a><b>1</c><d>x & y</d>", Language.XML, false));
        assertEquals("select (a from t where 'x')", Linter.fixAll("select (a from t where 'x", Language.SQL, false));
    }

    @Test void validDocumentsHaveNoIssues() {
        assertTrue(Linter.lint("{\"id\":${userId},\"ok\":true}", Language.JSON).isEmpty());
        assertTrue(Linter.lint("<a x=\"1\"><b/></a>", Language.XML).isEmpty());
    }
}
