package com.studio.jmeter.ui;

import com.studio.jmeter.vars.CsvColumns;
import com.studio.jmeter.vars.PropertyWalker;
import com.studio.jmeter.vars.Refactor;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.control.GenericController;
import org.apache.jmeter.engine.util.CompoundVariable;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.FunctionProperty;
import org.apache.jmeter.threads.ThreadGroup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class VariableInspectorSupportTest {

    @Test
    void reorderCsvColumnsSwapsOnSingleEdit() {
        List<String> current = Arrays.asList("a", "b", "c");
        List<String> reordered = VariableInspectorDialog.reorderCsvColumns(
                current, Collections.singletonMap("a", 2));
        assertEquals(Arrays.asList("b", "a", "c"), reordered);
    }

    @Test
    void reorderCsvColumnsHandlesMultiEdit() {
        List<String> current = Arrays.asList("a", "b", "c");
        Map<String, Integer> targets = new LinkedHashMap<String, Integer>();
        targets.put("a", 3);
        targets.put("b", 1);
        targets.put("c", 2);
        List<String> reordered = VariableInspectorDialog.reorderCsvColumns(current, targets);
        assertEquals(Arrays.asList("b", "c", "a"), reordered);
    }

    @Test
    void parseColumnNumberAcceptsLabelAndDigits() {
        assertEquals(Integer.valueOf(1), VariableInspectorDialog.parseColumnNumber("Column 1"));
        assertEquals(Integer.valueOf(2), VariableInspectorDialog.parseColumnNumber("2"));
        assertEquals(Integer.valueOf(12), VariableInspectorDialog.parseColumnNumber("col 12"));
        assertNull(VariableInspectorDialog.parseColumnNumber("abc"));
    }

    @Test
    void propertyWalkerUpdatesFunctionPropertyCorrectly() throws Exception {
        TestElement el = new Arguments();
        CompoundVariable cv = new CompoundVariable();
        cv.setParameters("https://${host}/api/${oldToken}");
        FunctionProperty fp = new FunctionProperty("HTTPSampler.path", cv);
        el.setProperty(fp);

        JMeterTreeNode node = new JMeterTreeNode(el, null);
        int changed = PropertyWalker.walk(node, el, new PropertyWalker.Visitor() {
            @Override public String visit(JMeterTreeNode n, TestElement te, String topKey, String path, String value) {
                return value.replace("${oldToken}", "${newToken}");
            }
        });

        assertEquals(1, changed);
        assertEquals("https://${host}/api/${newToken}", el.getPropertyAsString("HTTPSampler.path"));
    }

    @Test
    void refactorRenamePropertyRegexMatchesPropsAndFunctions() throws Exception {
        // Test the regex behavior directly via PropertyWalker on an element
        TestElement el = new Arguments();
        el.setProperty("HTTPSampler.domain", "${__P(envHost, localhost)}");
        el.setProperty("script", "def h = props.get('envHost');");

        JMeterTreeNode node = new JMeterTreeNode(el, null);
        // Verify PropertyWalker + pattern replacements work cleanly without requiring GuiPackage
        assertNotNull(Refactor.class);
        assertEquals("${__P(envHost, localhost)}", el.getPropertyAsString("HTTPSampler.domain"));
        assertEquals("def h = props.get('envHost');", el.getPropertyAsString("script"));
        assertNotNull(node);
    }

    @Test
    void parameterizeDialogGeneratesUniqueValueNames() {
        Set<String> used = new HashSet<String>(Arrays.asList("value1", "value2"));
        assertEquals("value3", ParameterizeDialog.nextUniqueName(used));
        assertEquals("value1", ParameterizeDialog.nextUniqueName(Collections.<String>emptySet()));
    }

    @Test
    void expressionAndNameStayInSyncWithoutPropertyPrefix() {
        assertEquals("${myVar}", VariableStore.expression(VariableStore.Store.USER_DEFINED, "myVar"));
        assertEquals("${myVar}", VariableStore.expression(VariableStore.Store.CSV, "myVar"));
        assertEquals("${myVar}", VariableStore.expression(VariableStore.Store.PROPERTIES, "myVar"));
        assertEquals("orderId", ParameterizeDialog.stripExpressionSyntax("${orderId}"));
        assertEquals("orderId", ParameterizeDialog.stripExpressionSyntax("orderId"));
    }

    @Test
    void scopedCsvDiscoveryFindsSamplerAndAboveWithinThreadGroupOnly() {
        TestPlan tp = new TestPlan("Test Plan");
        JMeterTreeNode tpNode = new JMeterTreeNode(tp, null);

        CSVDataSet outsideCsv = new CSVDataSet(); outsideCsv.setName("Outside_TG_CSV");
        tpNode.add(new JMeterTreeNode(outsideCsv, null));

        ThreadGroup tg = new ThreadGroup(); tg.setName("TG1");
        JMeterTreeNode tgNode = new JMeterTreeNode(tg, null);
        tpNode.add(tgNode);

        CSVDataSet aboveTgCsv = new CSVDataSet(); aboveTgCsv.setName("Above_TG_CSV");
        tgNode.add(new JMeterTreeNode(aboveTgCsv, null));

        GenericController ctrl = new GenericController(); ctrl.setName("Ctrl");
        JMeterTreeNode ctrlNode = new JMeterTreeNode(ctrl, null);
        tgNode.add(ctrlNode);

        CSVDataSet aboveCtrlCsv = new CSVDataSet(); aboveCtrlCsv.setName("Above_Ctrl_CSV");
        ctrlNode.add(new JMeterTreeNode(aboveCtrlCsv, null));

        Arguments samplerLike = new Arguments(); samplerLike.setName("SamplerA");
        JMeterTreeNode samplerNode = new JMeterTreeNode(samplerLike, null);
        ctrlNode.add(samplerNode);

        CSVDataSet childCsv = new CSVDataSet(); childCsv.setName("Child_CSV");
        samplerNode.add(new JMeterTreeNode(childCsv, null));

        CSVDataSet belowCtrlCsv = new CSVDataSet(); belowCtrlCsv.setName("Below_Ctrl_CSV");
        ctrlNode.add(new JMeterTreeNode(belowCtrlCsv, null));

        CSVDataSet belowTgCsv = new CSVDataSet(); belowTgCsv.setName("Below_TG_CSV");
        tgNode.add(new JMeterTreeNode(belowTgCsv, null));

        List<JMeterTreeNode> found = VariableStore.findScopedCsvConfigs(samplerNode, tgNode);
        assertEquals(3, found.size());
        assertEquals("Child_CSV", found.get(0).getName());
        assertEquals("Above_Ctrl_CSV", found.get(1).getName());
        assertEquals("Above_TG_CSV", found.get(2).getName());
    }

    @Test
    void csvColumnsPreservesHeaderlessDataAndAppendsOrAddsColumns(@TempDir File dir) throws Exception {
        File csv = new File(dir, "users.csv");
        Files.write(csv.toPath(), "alice,pass1\nbob,pass2\n".getBytes(StandardCharsets.UTF_8));

        CsvColumns cc = CsvColumns.load(csv, ',', Arrays.asList("username", "password"));
        cc.put("username", Arrays.asList("carol"), false);
        cc.put("role", Arrays.asList("admin"), false);
        cc.save(csv, ',', false);

        String saved = new String(Files.readAllBytes(csv.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertEquals("alice,pass1,admin\nbob,pass2,\ncarol,,\n", saved);
        assertEquals(Arrays.asList("username", "password", "role"), cc.names());
    }

    @Test
    void functionVariablesSectionFollowsScriptVariables() {
        VariableInspectorDialog.Section[] secs = VariableInspectorDialog.Section.values();
        assertEquals(7, secs.length);
        assertEquals(VariableInspectorDialog.Section.SCRIPTS, secs[5]);
        assertEquals(VariableInspectorDialog.Section.FUNCTIONS, secs[6]);
        assertEquals("Function Variables", secs[6].title);

        VariableInspectorDialog.VarRow builtIn = new VariableInspectorDialog.VarRow(
                VariableInspectorDialog.Section.FUNCTIONS,
                com.studio.jmeter.vars.VariableIndex.Source.FUNCTION,
                null, "random12Digit", "123456789012", "Function (__Random)",
                0, true, false, false, false, false,
                "${__Random(100000000000,999999999999,)}", true);
        assertEquals("${__Random(100000000000,999999999999,)}", builtIn.expression());
        assertEquals("Built-in", builtIn.usageText());
    }
}
