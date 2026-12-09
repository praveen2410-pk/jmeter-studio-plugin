package com.studio.jmeter.compare;

import com.studio.jmeter.compare.JmxCompare.ChangeKind;
import com.studio.jmeter.compare.JmxCompare.CompareResult;
import com.studio.jmeter.compare.JmxCompare.Options;
import com.studio.jmeter.compare.JmxCompare.SamplerDiff;
import com.studio.jmeter.compare.JmxCompare.Status;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JmxCompareTest {

    @Test
    void comparesSampleEnhancedVsRecordedAndSkipsCorrelations(@TempDir File tmp) throws Exception {
        File enhancedFile = writeFixtureEnhanced(tmp);
        File recordedFile = new File("sample/ecommerce-recorded-new.jmx");
        assertTrue(recordedFile.isFile(), "sample/ecommerce-recorded-new.jmx should exist");

        JmxScript enhanced = JmxScript.fromFile(enhancedFile);
        JmxScript recorded = JmxScript.fromFile(recordedFile);
        assertEquals(6, enhanced.samplers.size());
        assertEquals(8, recorded.samplers.size());

        CompareResult res = JmxCompare.compare(enhanced, recorded, new Options());
        assertEquals(3, res.addedApis);
        assertEquals(1, res.removedApis);
        assertEquals(1, res.modifiedApis);
        assertEquals(1, res.valueChangedApis);
        assertEquals(3, res.matchedApis);

        SamplerDiff login = findByRecordedName(res, "POST Login");
        assertNotNull(login);
        assertEquals(Status.MATCHED, login.status);
        assertTrue(login.additions.isEmpty());
        assertFalse(login.skippedCorrelations.isEmpty());

        SamplerDiff item = findByRecordedName(res, "GET Item Details");
        assertNotNull(item);
        assertEquals(Status.MATCHED, item.status);
        assertEquals("Path", item.skippedCorrelations.get(0).location);
        assertEquals("${itemId} <- 42", item.skippedCorrelations.get(0).enhancedValue + " <- " + item.skippedCorrelations.get(0).recordedValue);

        SamplerDiff userOrder = findByRecordedName(res, "GET User Order");
        assertNotNull(userOrder);
        assertEquals(Status.MATCHED, userOrder.status);

        SamplerDiff createOrder = findByRecordedName(res, "POST Create Order");
        assertNotNull(createOrder);
        assertEquals(Status.MODIFIED, createOrder.status);
        assertEquals(2, createOrder.additions.size());
        assertEquals(ChangeKind.ADDED_PATH_PARAM, createOrder.additions.get(0).kind);
        assertEquals("region", createOrder.additions.get(0).location);
        assertEquals("us-east", createOrder.additions.get(0).recordedValue);
        assertEquals(ChangeKind.ADDED_BODY_FIELD, createOrder.additions.get(1).kind);
        assertEquals("$.promoCode", createOrder.additions.get(1).location);
        assertEquals("SAVE10", createOrder.additions.get(1).recordedValue);
        assertTrue(createOrder.skippedCorrelations.size() >= 3);

        // Verify CSV export for new additions only
        File addCsv = new File(tmp, "additions.csv");
        res.exportCsv(addCsv, true);
        List<String> lines = Files.readAllLines(addCsv.toPath(), StandardCharsets.UTF_8);
        assertEquals(6, lines.size()); // header + 3 added APIs + region + $.promoCode
        String joined = String.join("\n", lines);
        assertTrue(joined.contains("/api/v2/recommendations/84920"));
        assertTrue(joined.contains("/api/v2/checkout/apply-coupon"));
        assertTrue(joined.contains("/api/v2/payments/methods"));
        assertTrue(joined.contains("$.promoCode"));
        assertFalse(joined.contains("REMOVED"));
        assertFalse(joined.contains("legacy-wishlist"));

        // Verify full diff CSV export includes removed API too
        File fullCsv = new File(tmp, "full.csv");
        res.exportCsv(fullCsv, false);
        String fullText = new String(Files.readAllBytes(fullCsv.toPath()), StandardCharsets.UTF_8);
        assertTrue(fullText.contains("REMOVED"));
        assertTrue(fullText.contains("legacy-wishlist"));
    }

    @Test
    void ignoresHardcodedValueDiffsWhenOptionDisabled(@TempDir File tmp) throws Exception {
        JmxScript enhanced = JmxScript.fromFile(writeFixtureEnhanced(tmp));
        JmxScript recorded = JmxScript.fromFile(new File("sample/ecommerce-recorded-new.jmx"));

        Options opts = new Options();
        opts.includeValueChanges = false;
        CompareResult res = JmxCompare.compare(enhanced, recorded, opts);

        assertEquals(0, res.valueChangedApis);
        assertEquals(4, res.matchedApis);
        SamplerDiff search = findByRecordedName(res, "GET Search Products");
        assertNotNull(search);
        assertEquals(Status.MATCHED, search.status);
    }

    @Test
    void autoCorrelatesNewApisAndInsertsJsonFieldsSafely(@TempDir File tmp) throws Exception {
        JmxScript enhanced = JmxScript.fromFile(writeFixtureEnhanced(tmp));
        JmxScript recorded = JmxScript.fromFile(new File("sample/ecommerce-recorded-new.jmx"));
        CompareResult res = JmxCompare.compare(enhanced, recorded, new Options());

        JmxMerger.CorrelationDictionary dict = JmxMerger.CorrelationDictionary.build(res, enhanced);
        List<String> log = new java.util.ArrayList<String>();

        assertEquals("${baseHost}", dict.apply("api.shopdemo.local", log));
        assertEquals("/api/v2/recommendations/${userId}", dict.apply("/api/v2/recommendations/84920", log));
        // Boundary check: 42 must NOT replace inside 84920
        assertEquals("/api/v2/items/8492042", dict.apply("/api/v2/items/8492042", null));

        String mergedBody = JmxMerger.insertJsonField(
                "{\"userId\":\"${userId}\",\"sessionId\":\"${sessionId}\",\"itemId\":\"${itemId}\"}",
                "$.promoCode",
                "SAVE10");
        assertEquals("{\"userId\":\"${userId}\",\"sessionId\":\"${sessionId}\",\"itemId\":\"${itemId}\",\"promoCode\":\"SAVE10\"}", mergedBody);

        assertEquals("/api/v1/orders?region=us-east", JmxMerger.appendQueryParam("/api/v1/orders", "region", "us-east"));
        assertEquals("/api/v1/orders?a=1&region=us-east", JmxMerger.appendQueryParam("/api/v1/orders?a=1", "region", "us-east"));
    }

    @Test
    void treatsFullUrlWithHostVariableAsIdenticalAndPairsByTransaction(@TempDir File tmp) throws Exception {
        String enhXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<jmeterTestPlan version=\"1.2\" properties=\"5.0\" jmeter=\"5.6.3\"><hashTree>\n"
                + "<TestPlan testname=\"Enh\" enabled=\"true\"/><hashTree>\n"
                + "<ThreadGroup testname=\"TG_UI\" enabled=\"true\"/><hashTree>\n"
                + "  <TransactionController testname=\"TX_01_Landing\" enabled=\"true\"/><hashTree>\n"
                + "    <HTTPSamplerProxy testname=\"Landing_Config_Renamed\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.path\">http://${host}/api/v1/test</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "  </hashTree>\n"
                + "  <TransactionController testname=\"TX_02_Checkout\" enabled=\"true\"/><hashTree>\n"
                + "    <HTTPSamplerProxy testname=\"Checkout_Config\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.protocol\">https</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.domain\">${host}</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/test</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "  </hashTree>\n"
                + "</hashTree></hashTree></hashTree></jmeterTestPlan>";

        String recXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<jmeterTestPlan version=\"1.2\" properties=\"5.0\" jmeter=\"5.6.3\"><hashTree>\n"
                + "<TestPlan testname=\"Rec\" enabled=\"true\"/><hashTree>\n"
                + "<ThreadGroup testname=\"TG_UI\" enabled=\"true\"/><hashTree>\n"
                + "  <TransactionController testname=\"TX_02_Checkout\" enabled=\"true\"/><hashTree>\n"
                + "    <HTTPSamplerProxy testname=\"/api/v1/test-2\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.path\">https://test.com.qa/api/v1/test</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "  </hashTree>\n"
                + "  <TransactionController testname=\"TX_01_Landing\" enabled=\"true\"/><hashTree>\n"
                + "    <HTTPSamplerProxy testname=\"/api/v1/test-1\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.path\">http://test.com.qa/api/v1/test</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "  </hashTree>\n"
                + "</hashTree></hashTree></hashTree></jmeterTestPlan>";

        File f1 = new File(tmp, "enh.jmx");
        File f2 = new File(tmp, "rec.jmx");
        Files.write(f1.toPath(), enhXml.getBytes(StandardCharsets.UTF_8));
        Files.write(f2.toPath(), recXml.getBytes(StandardCharsets.UTF_8));

        JmxScript enh = JmxScript.fromFile(f1);
        JmxScript rec = JmxScript.fromFile(f2);
        CompareResult res = JmxCompare.compare(enh, rec, new Options());

        assertEquals(0, res.addedApis);
        assertEquals(0, res.removedApis);
        assertEquals(0, res.modifiedApis);
        assertEquals(0, res.valueChangedApis);
        assertEquals(2, res.matchedApis);
        // Paired by TransactionController name even though order was reversed and sampler names differed!
        assertEquals("TX_02_Checkout", res.diffs.get(0).transaction());
        assertEquals("TX_01_Landing", res.diffs.get(1).transaction());
        assertEquals("TG_UI", res.diffs.get(0).threadGroup());
    }

    @Test
    void handlesLargeScriptsQuickly(@TempDir File tmp) throws Exception {
        StringBuilder e = new StringBuilder("<jmeterTestPlan version=\"1.2\"><hashTree><TestPlan testname=\"E\"/><hashTree><ThreadGroup testname=\"TG\"/><hashTree>");
        StringBuilder r = new StringBuilder("<jmeterTestPlan version=\"1.2\"><hashTree><TestPlan testname=\"R\"/><hashTree><ThreadGroup testname=\"TG\"/><hashTree>");
        for (int i = 0; i < 1200; i++) {
            String tx = "TX_" + (i / 10);
            if (i % 10 == 0) {
                if (i > 0) { e.append("</hashTree>"); r.append("</hashTree>"); }
                e.append("<TransactionController testname=\"").append(tx).append("\"/><hashTree>");
                r.append("<TransactionController testname=\"").append(tx).append("\"/><hashTree>");
            }
            e.append("<HTTPSamplerProxy testname=\"S").append(i).append("\"><stringProp name=\"HTTPSampler.domain\">${host}</stringProp><stringProp name=\"HTTPSampler.path\">/api/v1/res/").append(i).append("/${id}</stringProp><stringProp name=\"HTTPSampler.method\">GET</stringProp></HTTPSamplerProxy><hashTree/>");
            r.append("<HTTPSamplerProxy testname=\"R").append(i).append("\"><stringProp name=\"HTTPSampler.domain\">app.qa.local</stringProp><stringProp name=\"HTTPSampler.path\">/api/v1/res/").append(i).append("/9981</stringProp><stringProp name=\"HTTPSampler.method\">GET</stringProp></HTTPSamplerProxy><hashTree/>");
        }
        e.append("</hashTree></hashTree></hashTree></hashTree></jmeterTestPlan>");
        r.append("</hashTree></hashTree></hashTree></hashTree></jmeterTestPlan>");

        File f1 = new File(tmp, "big_enh.jmx");
        File f2 = new File(tmp, "big_rec.jmx");
        Files.write(f1.toPath(), e.toString().getBytes(StandardCharsets.UTF_8));
        Files.write(f2.toPath(), r.toString().getBytes(StandardCharsets.UTF_8));

        long t0 = System.currentTimeMillis();
        CompareResult res = JmxCompare.compare(JmxScript.fromFile(f1), JmxScript.fromFile(f2), new Options());
        long elapsed = System.currentTimeMillis() - t0;

        assertEquals(1200, res.matchedApis);
        assertEquals(0, res.addedApis);
        assertTrue(elapsed < 3000, "Large 1200-sampler comparison took " + elapsed + "ms");
    }

    @Test
    void detectsDuplicateCallsInsideSameTransactionVsNewApiInOtherTransaction(@TempDir File tmp) throws Exception {
        String enhXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<jmeterTestPlan version=\"1.2\" properties=\"5.0\" jmeter=\"5.6.3\"><hashTree>\n"
                + "<TestPlan testname=\"Enh\" enabled=\"true\"/><hashTree>\n"
                + "<ThreadGroup testname=\"TG_UI\" enabled=\"true\"/><hashTree>\n"
                + "  <TransactionController testname=\"TX_Cart\" enabled=\"true\"/><hashTree>\n"
                + "    <HTTPSamplerProxy testname=\"GET Cart\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.domain\">${host}</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/cart</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "  </hashTree>\n"
                + "</hashTree></hashTree></hashTree></jmeterTestPlan>";

        String recXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<jmeterTestPlan version=\"1.2\" properties=\"5.0\" jmeter=\"5.6.3\"><hashTree>\n"
                + "<TestPlan testname=\"Rec\" enabled=\"true\"/><hashTree>\n"
                + "<ThreadGroup testname=\"TG_UI\" enabled=\"true\"/><hashTree>\n"
                + "  <TransactionController testname=\"TX_Cart\" enabled=\"true\"/><hashTree>\n"
                + "    <HTTPSamplerProxy testname=\"GET Cart #1\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.domain\">shop.qa.local</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/cart</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "    <HTTPSamplerProxy testname=\"GET Cart #2\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.domain\">shop.qa.local</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/cart</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "  </hashTree>\n"
                + "  <TransactionController testname=\"TX_Payment\" enabled=\"true\"/><hashTree>\n"
                + "    <HTTPSamplerProxy testname=\"GET Cart In Pay\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.domain\">shop.qa.local</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/cart</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "  </hashTree>\n"
                + "</hashTree></hashTree></hashTree></jmeterTestPlan>";

        File f1 = new File(tmp, "dup_enh.jmx");
        File f2 = new File(tmp, "dup_rec.jmx");
        Files.write(f1.toPath(), enhXml.getBytes(StandardCharsets.UTF_8));
        Files.write(f2.toPath(), recXml.getBytes(StandardCharsets.UTF_8));

        CompareResult res = JmxCompare.compare(JmxScript.fromFile(f1), JmxScript.fromFile(f2), new Options());
        assertEquals(1, res.matchedApis);
        assertEquals(1, res.duplicateApis);
        assertEquals(1, res.addedApis);
        assertEquals(Status.MATCHED, res.diffs.get(0).status);
        assertEquals(Status.DUPLICATE, res.diffs.get(1).status);
        assertEquals(Status.ADDED, res.diffs.get(2).status);

        // Additions-only CSV should include TX_Payment's ADDED call, not TX_Cart's pure DUPLICATE call
        File csv = new File(tmp, "dup_add.csv");
        res.exportCsv(csv, true);
        List<String> lines = Files.readAllLines(csv.toPath(), StandardCharsets.UTF_8);
        assertEquals(2, lines.size());
        assertTrue(lines.get(1).contains("TX_Payment"));
    }

    private static File writeFixtureEnhanced(File tmp) throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<jmeterTestPlan version=\"1.2\" properties=\"5.0\" jmeter=\"5.6.3\"><hashTree>\n"
                + "<TestPlan guiclass=\"TestPlanGui\" testclass=\"TestPlan\" testname=\"E-Commerce Enhanced Plan\" enabled=\"true\">\n"
                + "  <elementProp name=\"TestPlan.user_defined_variables\" elementType=\"Arguments\">\n"
                + "    <collectionProp name=\"Arguments.arguments\">\n"
                + "      <elementProp name=\"baseHost\" elementType=\"Argument\"><stringProp name=\"Argument.name\">baseHost</stringProp><stringProp name=\"Argument.value\">api.shopdemo.local</stringProp></elementProp>\n"
                + "      <elementProp name=\"env\" elementType=\"Argument\"><stringProp name=\"Argument.name\">env</stringProp><stringProp name=\"Argument.value\">staging</stringProp></elementProp>\n"
                + "    </collectionProp>\n"
                + "  </elementProp>\n"
                + "</TestPlan><hashTree>\n"
                + "<ThreadGroup testname=\"TG_Checkout_Flow\" enabled=\"true\"/><hashTree>\n"
                + "  <TransactionController testname=\"01_Auth\" enabled=\"true\"/><hashTree>\n"
                + "    <HTTPSamplerProxy testname=\"POST Login\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.domain\">${baseHost}</stringProp><stringProp name=\"HTTPSampler.protocol\">https</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/auth/login</stringProp><stringProp name=\"HTTPSampler.method\">POST</stringProp>\n"
                + "      <boolProp name=\"HTTPSampler.postBodyRaw\">true</boolProp>\n"
                + "      <elementProp name=\"HTTPsampler.Arguments\" elementType=\"Arguments\"><collectionProp name=\"Arguments.arguments\">\n"
                + "        <elementProp name=\"\" elementType=\"HTTPArgument\"><stringProp name=\"Argument.value\">{\"username\":\"${username}\",\"password\":\"${password}\"}</stringProp></elementProp>\n"
                + "      </collectionProp></elementProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "  </hashTree>\n"
                + "  <TransactionController testname=\"02_Catalog_Search\" enabled=\"true\"/><hashTree>\n"
                + "    <HTTPSamplerProxy testname=\"GET Search Products\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.domain\">${baseHost}</stringProp><stringProp name=\"HTTPSampler.protocol\">https</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/products/search</stringProp><stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "      <boolProp name=\"HTTPSampler.postBodyRaw\">false</boolProp>\n"
                + "      <elementProp name=\"HTTPsampler.Arguments\" elementType=\"Arguments\"><collectionProp name=\"Arguments.arguments\">\n"
                + "        <elementProp name=\"q\" elementType=\"HTTPArgument\"><stringProp name=\"Argument.name\">q</stringProp><stringProp name=\"Argument.value\">${searchTerm}</stringProp></elementProp>\n"
                + "        <elementProp name=\"sort\" elementType=\"HTTPArgument\"><stringProp name=\"Argument.name\">sort</stringProp><stringProp name=\"Argument.value\">relevance</stringProp></elementProp>\n"
                + "      </collectionProp></elementProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "    <HTTPSamplerProxy testname=\"GET Item Details\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.domain\">${baseHost}</stringProp><stringProp name=\"HTTPSampler.protocol\">https</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/item-${itemId}.json</stringProp><stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "  </hashTree>\n"
                + "  <TransactionController testname=\"03_Order_Management\" enabled=\"true\"/><hashTree>\n"
                + "    <HTTPSamplerProxy testname=\"POST Create Order\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.domain\">${baseHost}</stringProp><stringProp name=\"HTTPSampler.protocol\">https</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/orders</stringProp><stringProp name=\"HTTPSampler.method\">POST</stringProp>\n"
                + "      <boolProp name=\"HTTPSampler.postBodyRaw\">true</boolProp>\n"
                + "      <elementProp name=\"HTTPsampler.Arguments\" elementType=\"Arguments\"><collectionProp name=\"Arguments.arguments\">\n"
                + "        <elementProp name=\"\" elementType=\"HTTPArgument\"><stringProp name=\"Argument.value\">{\"userId\":\"${userId}\",\"sessionId\":\"${sessionId}\",\"itemId\":\"${itemId}\"}</stringProp></elementProp>\n"
                + "      </collectionProp></elementProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "    <HTTPSamplerProxy testname=\"GET User Order\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.domain\">${baseHost}</stringProp><stringProp name=\"HTTPSampler.protocol\">https</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/users/${userId}/orders/${orderId}</stringProp><stringProp name=\"HTTPSampler.method\">GET</stringProp>\n"
                + "      <boolProp name=\"HTTPSampler.postBodyRaw\">false</boolProp>\n"
                + "      <elementProp name=\"HTTPsampler.Arguments\" elementType=\"Arguments\"><collectionProp name=\"Arguments.arguments\">\n"
                + "        <elementProp name=\"token\" elementType=\"HTTPArgument\"><stringProp name=\"Argument.name\">token</stringProp><stringProp name=\"Argument.value\">${authToken}</stringProp></elementProp>\n"
                + "        <elementProp name=\"env\" elementType=\"HTTPArgument\"><stringProp name=\"Argument.name\">env</stringProp><stringProp name=\"Argument.value\">${env}</stringProp></elementProp>\n"
                + "      </collectionProp></elementProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "    <HTTPSamplerProxy testname=\"DELETE Legacy Wishlist\" enabled=\"true\">\n"
                + "      <stringProp name=\"HTTPSampler.domain\">${baseHost}</stringProp><stringProp name=\"HTTPSampler.protocol\">https</stringProp>\n"
                + "      <stringProp name=\"HTTPSampler.path\">/api/v1/legacy-wishlist/${itemId}</stringProp><stringProp name=\"HTTPSampler.method\">DELETE</stringProp>\n"
                + "    </HTTPSamplerProxy><hashTree/>\n"
                + "  </hashTree>\n"
                + "</hashTree></hashTree></hashTree></jmeterTestPlan>";
        File f = new File(tmp, "fixture-enhanced.jmx");
        Files.write(f.toPath(), xml.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private static SamplerDiff findByRecordedName(CompareResult res, String name) {
        for (SamplerDiff sd : res.diffs) {
            if (sd.recorded != null && name.equals(sd.recorded.name)) return sd;
        }
        return null;
    }
}
