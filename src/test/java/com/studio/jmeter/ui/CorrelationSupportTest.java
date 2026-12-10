package com.studio.jmeter.ui;

import com.studio.jmeter.compare.JmxScript;
import java.io.File;
import java.util.Arrays;
import java.util.List;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.engine.util.CompoundVariable;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.FunctionProperty;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.StringProperty;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CorrelationSupportTest {

    @Test
    void matchesRenamedSamplerInEnhancedScriptByEndpointAndPayload() throws Exception {
        JmxScript enhanced = JmxScript.fromFile(new File("sample/ecommerce-enhanced.jmx"));
        assertFalse(enhanced.samplers.isEmpty());

        SampleResult recorded = new SampleResult();
        // Deliberately give it the name of a DIFFERENT sampler to prove name does not override URL + body
        recorded.setSampleLabel(enhanced.samplers.get(enhanced.samplers.size() - 1).name);
        recorded.setSamplerData("POST https://api.shopdemo.local/api/v1/auth/login\n\nPOST data:\n{\"username\":\"alice\",\"password\":\"secret\"}\n\n[no cookies]");
        recorded.setRequestHeaders("Content-Type: application/json\nAccept: application/json");

        CorrelationSupport.SampleInfo info = CorrelationSupport.SampleInfo.from(recorded);
        JmxScript.SamplerDef match = CorrelationSupport.matchSamplerDef(info, enhanced.samplers);

        assertNotNull(match);
        assertEquals("POST Login", match.name);
    }

    @Test
    void picksFirstOccurrenceWhenSameApiAppearsTwice() throws Exception {
        JmxScript enhanced = JmxScript.fromFile(new File("sample/ecommerce-enhanced.jmx"));
        JmxScript.SamplerDef first = enhanced.samplers.get(0);
        // Simulate a duplicate of the first sampler with a different name later in the list
        List<JmxScript.SamplerDef> list = Arrays.asList(first, enhanced.samplers.get(1), first);

        SampleResult recorded = new SampleResult();
        recorded.setSampleLabel("DifferentRecordedName");
        recorded.setSamplerData("POST https://api.shopdemo.local/api/v1/auth/login\n\nPOST data:\n{\"username\":\"alice\",\"password\":\"secret\"}\n\n[no cookies]");

        CorrelationSupport.SampleInfo info = CorrelationSupport.SampleInfo.from(recorded);
        JmxScript.SamplerDef match = CorrelationSupport.matchSamplerDef(info, list);

        assertSame(first, match);
    }

    @Test
    void replaceOccurrenceUpdatesStringAndNestedArgumentProperties() throws Exception {
        TestElement el = new Arguments();
        JMeterProperty directProp = new StringProperty("REQUEST_DATA", "hello token123 world");
        el.setProperty(directProp);

        CorrelationSupport.Occurrence occ1 = new CorrelationSupport.Occurrence(null, "Dummy", "REQUEST_DATA", el, directProp);
        assertTrue(CorrelationSupport.replaceOccurrence(occ1, "token123", "${tok}"));
        assertEquals("hello ${tok} world", el.getPropertyAsString("REQUEST_DATA"));
        assertEquals("hello ${tok} world", occ1.currentValue());

        // Test nested Argument property
        Argument arg = new Argument("body", "{\"other\":\"${u}\",\"id\":\"abc999\"}");
        JMeterProperty argVal = arg.getProperty("Argument.value");
        CorrelationSupport.Occurrence occ2 = new CorrelationSupport.Occurrence(null, "HTTP", "Body", arg, argVal);
        assertTrue(CorrelationSupport.replaceOccurrence(occ2, "abc999", "${itemId}"));
        assertEquals("{\"other\":\"${u}\",\"id\":\"${itemId}\"}", arg.getValue());

        // Test FunctionProperty on TestElement (as created by JMeter when ${var} exists in a field)
        TestElement fnEl = new Arguments();
        CompoundVariable cv = new CompoundVariable();
        cv.setParameters("prefix ${existing} secret777");
        FunctionProperty fp = new FunctionProperty("REQUEST_DATA", cv);
        fnEl.setProperty(fp);
        CorrelationSupport.Occurrence occ3 = new CorrelationSupport.Occurrence(null, "Dummy", "REQUEST_DATA", fnEl, fp);
        assertTrue(CorrelationSupport.replaceOccurrence(occ3, "secret777", "${sec}"));
        assertEquals("prefix ${existing} ${sec}", fnEl.getPropertyAsString("REQUEST_DATA"));
        // Also verify calling currentValue() after replacing does not throw or return stale text
        assertEquals("prefix ${existing} ${sec}", occ3.currentValue());
    }
}
