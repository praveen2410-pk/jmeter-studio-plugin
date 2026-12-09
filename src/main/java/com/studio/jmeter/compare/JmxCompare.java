package com.studio.jmeter.compare;

import com.studio.jmeter.beautify.FormatException;
import com.studio.jmeter.beautify.Json;
import com.studio.jmeter.compare.JmxScript.Param;
import com.studio.jmeter.compare.JmxScript.SamplerDef;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Correlation-aware, transaction-first comparison engine between a baseline (enhanced) JMX
 * and a newly recorded JMX. Designed to stay fast on large (2-4 MB) UI-recorded scripts.
 */
public final class JmxCompare {
    private static final Pattern JMETER_EXPR = Pattern.compile("\\$\\{[^{}]*(?:\\{[^{}]*\\}[^{}]*)*\\}");
    private static final Set<String> VOLATILE_HEADERS = new HashSet<String>(Arrays.asList(
            "cookie", "content-length", "user-agent", "accept-encoding", "connection",
            "host", "date", "referer", "origin", "cache-control", "pragma",
            "sec-ch-ua", "sec-ch-ua-mobile", "sec-ch-ua-platform",
            "sec-fetch-dest", "sec-fetch-mode", "sec-fetch-site", "sec-fetch-user",
            "upgrade-insecure-requests", "accept-language"
    ));

    private JmxCompare() { }

    public enum Status {
        ADDED("ADDED (New API)"),
        DUPLICATE("DUPLICATE (Extra Call)"),
        REMOVED("REMOVED (Deleted)"),
        MODIFIED("MODIFIED"),
        VALUE_CHANGED("VALUE CHANGED"),
        MATCHED("MATCHED (Identical / Correlated)");

        public final String label;
        Status(String label) { this.label = label; }
    }

    public enum ChangeKind {
        ADDED_API("New API"),
        DUPLICATE_API("Duplicate Call in Same Tx"),
        REMOVED_API("Removed API"),
        ADDED_PATH_PARAM("Added Path Query"),
        ADDED_QUERY_PARAM("Added Query/Form Param"),
        REMOVED_PARAM("Removed Param"),
        ADDED_BODY_FIELD("Added Body Field"),
        REMOVED_BODY_FIELD("Removed Body Field"),
        ADDED_HEADER("Added Header"),
        REMOVED_HEADER("Removed Header"),
        MODIFIED_VALUE("Modified Hardcoded Value"),
        SKIPPED_CORRELATION("Skipped Correlation/Param");

        public final String label;
        ChangeKind(String label) { this.label = label; }

        public boolean isAddition() {
            return this == ADDED_API || this == ADDED_PATH_PARAM || this == ADDED_QUERY_PARAM
                    || this == ADDED_BODY_FIELD || this == ADDED_HEADER;
        }

        public boolean isRemoval() {
            return this == REMOVED_API || this == REMOVED_PARAM || this == REMOVED_BODY_FIELD || this == REMOVED_HEADER;
        }
    }

    public static final class Options {
        public boolean skipCorrelated = true;
        public boolean ignoreDisabled = false;
        public boolean ignoreVolatileHeaders = true;
        public boolean includeValueChanges = true;
    }

    public static final class ChangeDetail {
        public final ChangeKind kind;
        public final String location;
        public final String enhancedValue;
        public final String recordedValue;

        public ChangeDetail(ChangeKind kind, String location, String enhancedValue, String recordedValue) {
            this.kind = kind;
            this.location = location == null ? "" : location;
            this.enhancedValue = enhancedValue == null ? "" : enhancedValue;
            this.recordedValue = recordedValue == null ? "" : recordedValue;
        }

        public String describe() {
            switch (kind) {
                case ADDED_API:
                    return "+ New API: " + recordedValue + (enhancedValue.isEmpty() ? "" : " (" + enhancedValue + ")");
                case DUPLICATE_API:
                    return "x2 Duplicate: " + recordedValue + (enhancedValue.isEmpty() ? "" : " (" + enhancedValue + ")");
                case REMOVED_API:
                    return "- Removed API: " + enhancedValue + (recordedValue.isEmpty() ? "" : " (" + recordedValue + ")");
                case ADDED_PATH_PARAM:
                case ADDED_QUERY_PARAM:
                case ADDED_BODY_FIELD:
                case ADDED_HEADER:
                    return "+ " + kind.label + " [" + location + "]" + (recordedValue.isEmpty() ? "" : " = " + recordedValue);
                case REMOVED_PARAM:
                case REMOVED_BODY_FIELD:
                case REMOVED_HEADER:
                    return "- " + kind.label + " [" + location + "]" + (enhancedValue.isEmpty() ? "" : " = " + enhancedValue);
                case MODIFIED_VALUE:
                    return "~ " + location + ": " + enhancedValue + " -> " + recordedValue;
                case SKIPPED_CORRELATION:
                    return "= " + location + ": " + enhancedValue + " <-> " + recordedValue;
                default:
                    return location;
            }
        }
    }

    public static final class SamplerDiff {
        public final Status status;
        public final SamplerDef enhanced;
        public final SamplerDef recorded;
        public final List<ChangeDetail> additions;
        public final List<ChangeDetail> removals;
        public final List<ChangeDetail> valueChanges;
        public final List<ChangeDetail> skippedCorrelations;

        SamplerDiff(Status status, SamplerDef enhanced, SamplerDef recorded,
                List<ChangeDetail> additions, List<ChangeDetail> removals,
                List<ChangeDetail> valueChanges, List<ChangeDetail> skippedCorrelations) {
            this.status = status;
            this.enhanced = enhanced;
            this.recorded = recorded;
            this.additions = Collections.unmodifiableList(additions);
            this.removals = Collections.unmodifiableList(removals);
            this.valueChanges = Collections.unmodifiableList(valueChanges);
            this.skippedCorrelations = Collections.unmodifiableList(skippedCorrelations);
        }

        public String method() {
            return recorded != null ? recorded.method : (enhanced != null ? enhanced.method : "");
        }

        public String threadGroup() {
            if (enhanced != null && recorded != null) {
                return enhanced.threadGroup.equalsIgnoreCase(recorded.threadGroup)
                        ? enhanced.threadGroup
                        : enhanced.threadGroup + " -> " + recorded.threadGroup;
            }
            return enhanced != null ? enhanced.threadGroup : (recorded != null ? recorded.threadGroup : "");
        }

        public String transaction() {
            if (enhanced != null && recorded != null) {
                return enhanced.transaction.equalsIgnoreCase(recorded.transaction)
                        ? enhanced.transaction
                        : enhanced.transaction + " -> " + recorded.transaction;
            }
            return enhanced != null ? enhanced.transaction : (recorded != null ? recorded.transaction : "");
        }

        public String displayPath() {
            if (recorded != null && enhanced != null) {
                return enhanced.rawPath.equals(recorded.rawPath)
                        ? enhanced.rawPath
                        : enhanced.rawPath + "  =>  " + recorded.rawPath;
            }
            return recorded != null ? recorded.rawPath : (enhanced != null ? enhanced.rawPath : "");
        }

        public String displayName() {
            if (recorded != null && enhanced != null) {
                return enhanced.name.equals(recorded.name)
                        ? enhanced.name
                        : enhanced.name + " -> " + recorded.name;
            }
            return recorded != null ? recorded.name : (enhanced != null ? enhanced.name : "");
        }

        public String additionsSummary() {
            if (additions.isEmpty() && removals.isEmpty() && valueChanges.isEmpty()) return "-";
            List<String> parts = new ArrayList<String>();
            for (ChangeDetail d : additions) parts.add(d.describe());
            for (ChangeDetail d : removals) parts.add(d.describe());
            for (ChangeDetail d : valueChanges) parts.add(d.describe());
            return join(parts, "; ");
        }

        public String skippedSummary() {
            if (skippedCorrelations.isEmpty()) return "-";
            List<String> parts = new ArrayList<String>();
            for (ChangeDetail d : skippedCorrelations) {
                parts.add(d.enhancedValue + " <- " + d.recordedValue);
            }
            return join(parts, "; ");
        }

        public boolean matchesThreadGroup(String tg) {
            if (tg == null || tg.isEmpty()) return true;
            return (enhanced != null && tg.equalsIgnoreCase(enhanced.threadGroup))
                    || (recorded != null && tg.equalsIgnoreCase(recorded.threadGroup));
        }

        public boolean matchesTransaction(String tx) {
            if (tx == null || tx.isEmpty()) return true;
            return (enhanced != null && tx.equalsIgnoreCase(enhanced.transaction))
                    || (recorded != null && tx.equalsIgnoreCase(recorded.transaction));
        }

        public boolean hasPathOrQueryChanges() {
            for (ChangeDetail d : additions) {
                if (d.kind == ChangeKind.ADDED_PATH_PARAM || d.kind == ChangeKind.ADDED_QUERY_PARAM) return true;
            }
            for (ChangeDetail d : removals) {
                if (d.kind == ChangeKind.REMOVED_PARAM) return true;
            }
            for (ChangeDetail d : valueChanges) {
                if (d.location.startsWith("Param ") || "Domain".equals(d.location) || "Port".equals(d.location) || "Protocol".equals(d.location)) {
                    return true;
                }
            }
            return false;
        }

        public boolean hasPayloadChanges() {
            for (ChangeDetail d : additions) {
                if (d.kind == ChangeKind.ADDED_BODY_FIELD) return true;
            }
            for (ChangeDetail d : removals) {
                if (d.kind == ChangeKind.REMOVED_BODY_FIELD) return true;
            }
            for (ChangeDetail d : valueChanges) {
                if (d.location.startsWith("Body")) return true;
            }
            return false;
        }

        public boolean hasHeaderChanges() {
            for (ChangeDetail d : additions) {
                if (d.kind == ChangeKind.ADDED_HEADER) return true;
            }
            for (ChangeDetail d : removals) {
                if (d.kind == ChangeKind.REMOVED_HEADER) return true;
            }
            for (ChangeDetail d : valueChanges) {
                if (d.location.startsWith("Header ")) return true;
            }
            return false;
        }

        public boolean hasAnyAddition() { return status == Status.ADDED || !additions.isEmpty(); }
        public boolean hasAnyChange() { return status != Status.MATCHED; }
    }

    public static final class CompareResult {
        public final String enhancedLabel;
        public final String recordedLabel;
        public final List<SamplerDiff> diffs;
        public final int addedApis;
        public final int duplicateApis;
        public final int removedApis;
        public final int modifiedApis;
        public final int valueChangedApis;
        public final int matchedApis;
        public final int totalSkippedCorrelations;
        public final int totalNewAdditionsCount;

        CompareResult(String enhancedLabel, String recordedLabel, List<SamplerDiff> diffs) {
            this.enhancedLabel = enhancedLabel;
            this.recordedLabel = recordedLabel;
            this.diffs = Collections.unmodifiableList(diffs);
            int add = 0, dup = 0, rem = 0, mod = 0, val = 0, mat = 0, skip = 0, newItems = 0;
            for (SamplerDiff d : diffs) {
                switch (d.status) {
                    case ADDED: add++; break;
                    case DUPLICATE: dup++; break;
                    case REMOVED: rem++; break;
                    case MODIFIED: mod++; break;
                    case VALUE_CHANGED: val++; break;
                    case MATCHED: mat++; break;
                }
                skip += d.skippedCorrelations.size();
                newItems += d.additions.size();
            }
            this.addedApis = add;
            this.duplicateApis = dup;
            this.removedApis = rem;
            this.modifiedApis = mod;
            this.valueChangedApis = val;
            this.matchedApis = mat;
            this.totalSkippedCorrelations = skip;
            this.totalNewAdditionsCount = newItems;
        }

        /** Exports comparison results to CSV. If additionsOnly is true, writes only newly added APIs and newly added path/query/body/header items. */
        public void exportCsv(File file, boolean additionsOnly) throws IOException {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
                w.write("Status,Change_Category,Thread_Group,Transaction,Method,Enhanced_Path,Recorded_Path,Location,Enhanced_Value,Recorded_Value,Enhanced_Sampler,Recorded_Sampler,Skipped_Correlations\n");
                for (SamplerDiff sd : diffs) {
                    if (additionsOnly && !sd.hasAnyAddition()) continue;
                    String tg = sd.threadGroup();
                    String tx = sd.transaction();
                    String eName = sd.enhanced != null ? sd.enhanced.name : "";
                    String rName = sd.recorded != null ? sd.recorded.name : "";
                    String ePath = sd.enhanced != null ? sd.enhanced.rawPath : "";
                    String rPath = sd.recorded != null ? sd.recorded.rawPath : "";
                    String skipped = sd.skippedSummary();

                    if (sd.status == Status.ADDED || sd.status == Status.REMOVED || sd.status == Status.MATCHED) {
                        if (additionsOnly && sd.status != Status.ADDED) continue;
                        String cat = sd.status == Status.ADDED ? ChangeKind.ADDED_API.label
                                : (sd.status == Status.REMOVED ? ChangeKind.REMOVED_API.label : "Unchanged (Correlated)");
                        writeCsvRow(w, sd.status.name(), cat, tg, tx, sd.method(), ePath, rPath,
                                sd.status == Status.ADDED ? rPath : ePath, "", "", eName, rName, skipped);
                        continue;
                    }

                    List<ChangeDetail> details = new ArrayList<ChangeDetail>();
                    details.addAll(sd.additions);
                    if (!additionsOnly) {
                        details.addAll(sd.removals);
                        details.addAll(sd.valueChanges);
                    }
                    for (ChangeDetail cd : details) {
                        writeCsvRow(w, sd.status.name(), cd.kind.label, tg, tx, sd.method(),
                                ePath, rPath, cd.location, cd.enhancedValue, cd.recordedValue, eName, rName, skipped);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------- main entry (fast indexed matching)
    public static CompareResult compare(JmxScript enhanced, JmxScript recorded, Options opts) {
        Options o = opts == null ? new Options() : opts;
        List<SamplerDef> eList = filterSamplers(enhanced.samplers, o.ignoreDisabled);
        List<SamplerDef> rList = filterSamplers(recorded.samplers, o.ignoreDisabled);

        // Index recorded samplers by (method + exact basePath) and by method for O(1) lookup on large JMXs
        Map<String, List<Integer>> exactIndex = new HashMap<String, List<Integer>>();
        Map<String, List<Integer>> byMethod = new HashMap<String, List<Integer>>();
        List<Integer> exprRecordedIndices = new ArrayList<Integer>();
        String[] rNormPaths = new String[rList.size()];
        for (int j = 0; j < rList.size(); j++) {
            SamplerDef r = rList.get(j);
            String rp = normalizePath(r.basePath);
            rNormPaths[j] = rp;
            String exactKey = r.method + "|" + rp;
            addIndex(exactIndex, exactKey, j);
            addIndex(byMethod, r.method, j);
            if (containsExpr(rp)) exprRecordedIndices.add(j);
        }

        List<Candidate> candidates = new ArrayList<Candidate>();
        for (int i = 0; i < eList.size(); i++) {
            SamplerDef e = eList.get(i);
            String ep = normalizePath(e.basePath);
            boolean eHasExpr = containsExpr(ep);

            if (!eHasExpr && !(o.skipCorrelated && containsExpr(e.method))) {
                List<Integer> exactHits = exactIndex.get(e.method + "|" + ep);
                if (exactHits != null) {
                    for (int j : exactHits) {
                        candidates.add(new Candidate(i, j, scoreMatch(e, rList.get(j), i, j, 10000, o.skipCorrelated)));
                    }
                }
                // Also allow matching if recorded side had ${...} in basePath
                if (o.skipCorrelated) {
                    for (int j : exprRecordedIndices) {
                        SamplerDef r = rList.get(j);
                        if (!e.method.equalsIgnoreCase(r.method)) continue;
                        if (matchTemplate(rNormPaths[j], ep, true) != null) {
                            candidates.add(new Candidate(i, j, scoreMatch(e, r, i, j, 8000, true)));
                        }
                    }
                }
            } else {
                // Pre-compile template once for this enhanced sampler
                CompiledTemplate ct = (o.skipCorrelated && eHasExpr) ? compileTemplate(ep, true) : null;
                boolean pureExpr = isPureExpr(ep);
                List<Integer> pool = (o.skipCorrelated && containsExpr(e.method))
                        ? allIndices(rList.size())
                        : byMethod.get(e.method);
                if (pool == null) continue;
                for (int j : pool) {
                    SamplerDef r = rList.get(j);
                    String rp = rNormPaths[j];
                    int base = -1;
                    if (ep.equals(rp)) {
                        base = 10000;
                    } else if (ct != null && ct.match(rp) != null) {
                        if (pureExpr && !sameTransactionOrName(e, r)) continue;
                        base = 8000;
                    }
                    if (base > 0) {
                        candidates.add(new Candidate(i, j, scoreMatch(e, r, i, j, base, o.skipCorrelated)));
                    }
                }
            }
        }

        Collections.sort(candidates, new Comparator<Candidate>() {
            @Override public int compare(Candidate a, Candidate b) {
                if (b.score != a.score) return Integer.compare(b.score, a.score);
                if (a.ei != b.ei) return Integer.compare(a.ei, b.ei);
                return Integer.compare(a.ri, b.ri);
            }
        });

        int[] eToR = new int[eList.size()];
        int[] rToE = new int[rList.size()];
        int[] bestEForR = new int[rList.size()];
        int[] bestRForE = new int[eList.size()];
        Arrays.fill(eToR, -1);
        Arrays.fill(rToE, -1);
        Arrays.fill(bestEForR, -1);
        Arrays.fill(bestRForE, -1);
        for (Candidate c : candidates) {
            if (bestEForR[c.ri] == -1) bestEForR[c.ri] = c.ei;
            if (bestRForE[c.ei] == -1) bestRForE[c.ei] = c.ri;
            if (eToR[c.ei] == -1 && rToE[c.ri] == -1) {
                eToR[c.ei] = c.ri;
                rToE[c.ri] = c.ei;
            }
        }

        List<SamplerDiff> diffs = new ArrayList<SamplerDiff>();
        boolean[] eDone = new boolean[eList.size()];
        Map<Integer, Integer> dupCounts = new HashMap<Integer, Integer>();
        for (int rIdx = 0; rIdx < rList.size(); rIdx++) {
            int eIdx = rToE[rIdx];
            if (eIdx >= 0) {
                for (int k = 0; k < eIdx; k++) {
                    if (!eDone[k] && eToR[k] == -1) {
                        diffs.add(unmatchedEnhancedDiff(eList.get(k), bestRForE[k] >= 0 ? rList.get(bestRForE[k]) : null));
                        eDone[k] = true;
                    }
                }
                eDone[eIdx] = true;
                diffs.add(diffPair(eList.get(eIdx), rList.get(rIdx), o));
            } else {
                int dupE = bestEForR[rIdx];
                if (dupE >= 0) {
                    SamplerDef matchedEnh = eList.get(dupE);
                    SamplerDef rec = rList.get(rIdx);
                    if (sameTransactionScope(matchedEnh, rec)) {
                        int n = (dupCounts.containsKey(dupE) ? dupCounts.get(dupE) : 1) + 1;
                        dupCounts.put(dupE, n);
                        diffs.add(duplicateDiff(matchedEnh, rec, n, o));
                    } else {
                        diffs.add(addedDiff(rec, "Also in " + matchedEnh.transaction));
                    }
                } else {
                    diffs.add(addedDiff(rList.get(rIdx), ""));
                }
            }
        }
        for (int k = 0; k < eList.size(); k++) {
            if (!eDone[k] && eToR[k] == -1) {
                diffs.add(unmatchedEnhancedDiff(eList.get(k), bestRForE[k] >= 0 ? rList.get(bestRForE[k]) : null));
            }
        }

        return new CompareResult(enhanced.label, recorded.label, diffs);
    }

    private static boolean sameTransactionScope(SamplerDef e, SamplerDef r) {
        if (e.hasExplicitTransaction || r.hasExplicitTransaction) {
            return e.transaction.equalsIgnoreCase(r.transaction);
        }
        return e.threadGroup.equalsIgnoreCase(r.threadGroup);
    }

    private static void addIndex(Map<String, List<Integer>> map, String key, int idx) {
        List<Integer> list = map.get(key);
        if (list == null) map.put(key, list = new ArrayList<Integer>());
        list.add(idx);
    }

    private static List<Integer> allIndices(int n) {
        List<Integer> l = new ArrayList<Integer>(n);
        for (int i = 0; i < n; i++) l.add(i);
        return l;
    }

    private static List<SamplerDef> filterSamplers(List<SamplerDef> list, boolean ignoreDisabled) {
        if (!ignoreDisabled) return list;
        List<SamplerDef> out = new ArrayList<SamplerDef>();
        for (SamplerDef s : list) if (s.enabled) out.add(s);
        return out;
    }

    private static final class Candidate {
        final int ei, ri, score;
        Candidate(int ei, int ri, int score) { this.ei = ei; this.ri = ri; this.score = score; }
    }

    private static boolean sameTransactionOrName(SamplerDef e, SamplerDef r) {
        if (e.hasExplicitTransaction && r.hasExplicitTransaction && e.transaction.equalsIgnoreCase(r.transaction)) return true;
        return !e.name.isEmpty() && e.name.equalsIgnoreCase(r.name);
    }

    private static int scoreMatch(SamplerDef e, SamplerDef r, int ei, int ri, int base, boolean skipCorrelated) {
        int score = base;
        if (e.hasExplicitTransaction && r.hasExplicitTransaction && e.transaction.equalsIgnoreCase(r.transaction)) {
            score += 1200;
        } else if (!"(No Transaction)".equals(e.transaction) && e.transaction.equalsIgnoreCase(r.transaction)) {
            score += 600;
        }
        if (!"(Test Plan)".equals(e.threadGroup) && e.threadGroup.equalsIgnoreCase(r.threadGroup)) {
            score += 300;
        }
        if (!e.name.isEmpty() && e.name.equalsIgnoreCase(r.name)) {
            score += 200;
        }
        if (e.domain.equalsIgnoreCase(r.domain) || (skipCorrelated && matchTemplate(e.domain, r.domain, false) != null)) {
            score += 100;
        }
        score -= Math.abs(ei - ri);
        return score;
    }

    private static SamplerDiff addedDiff(SamplerDef r, String note) {
        List<ChangeDetail> adds = new ArrayList<ChangeDetail>();
        adds.add(new ChangeDetail(ChangeKind.ADDED_API, r.transaction, note, r.displayEndpoint()));
        return new SamplerDiff(Status.ADDED, null, r, adds,
                Collections.<ChangeDetail>emptyList(), Collections.<ChangeDetail>emptyList(), Collections.<ChangeDetail>emptyList());
    }

    private static SamplerDiff duplicateDiff(SamplerDef matchedEnh, SamplerDef r, int occurrence, Options o) {
        SamplerDiff inner = diffPair(matchedEnh, r, o);
        List<ChangeDetail> vals = new ArrayList<ChangeDetail>();
        vals.add(new ChangeDetail(ChangeKind.DUPLICATE_API, r.transaction,
                "1x in Enhanced (" + matchedEnh.displayBaseEndpoint() + ")",
                "Call #" + occurrence + " in Recorded (" + r.displayEndpoint() + ")"));
        vals.addAll(inner.valueChanges);
        return new SamplerDiff(Status.DUPLICATE, matchedEnh, r,
                inner.additions, inner.removals, vals, inner.skippedCorrelations);
    }

    private static SamplerDiff unmatchedEnhancedDiff(SamplerDef e, SamplerDef stillPresentIn) {
        List<ChangeDetail> rems = new ArrayList<ChangeDetail>();
        String note = "";
        if (stillPresentIn != null) {
            note = sameTransactionScope(e, stillPresentIn)
                    ? "Extra occurrence removed (1x still in Recorded)"
                    : "Still present in " + stillPresentIn.transaction;
        }
        rems.add(new ChangeDetail(ChangeKind.REMOVED_API, e.transaction, e.displayEndpoint(), note));
        return new SamplerDiff(Status.REMOVED, e, null, Collections.<ChangeDetail>emptyList(), rems,
                Collections.<ChangeDetail>emptyList(), Collections.<ChangeDetail>emptyList());
    }

    private static SamplerDiff diffPair(SamplerDef e, SamplerDef r, Options o) {
        List<ChangeDetail> adds = new ArrayList<ChangeDetail>();
        List<ChangeDetail> rems = new ArrayList<ChangeDetail>();
        List<ChangeDetail> vals = new ArrayList<ChangeDetail>();
        List<ChangeDetail> skips = new ArrayList<ChangeDetail>();

        // 1. Path variable correlations
        String ep = normalizePath(e.basePath);
        String rp = normalizePath(r.basePath);
        if (!ep.equals(rp)) {
            List<String[]> captures = matchTemplate(ep, rp, true);
            if (captures != null) {
                for (String[] pair : captures) {
                    skips.add(new ChangeDetail(ChangeKind.SKIPPED_CORRELATION, "Path", pair[0], pair[1]));
                }
            }
        }

        // 2. Protocol / Domain / Port (treat default HTTP 80 / HTTPS 443 and ${var} as identical)
        compareScalar("Protocol", e.protocol, r.protocol, o, vals, skips);
        compareScalar("Domain", e.domain, r.domain, o, vals, skips);
        if (!isDefaultPortEquiv(e.protocol, e.port, r.protocol, r.port)) {
            compareScalar("Port", e.port, r.port, o, vals, skips);
        }

        // 3. Query & Form Params (including inline ?k=v on path)
        diffParams(e.params, r.params, o, adds, rems, vals, skips);

        // 4. Body
        diffBody(e.bodyRaw, r.bodyRaw, o, adds, rems, vals, skips);

        // 5. Headers
        diffHeaders(e.headers, r.headers, o, adds, rems, vals, skips);

        Status status;
        if (!adds.isEmpty() || !rems.isEmpty()) {
            status = Status.MODIFIED;
        } else if (!vals.isEmpty()) {
            status = o.includeValueChanges ? Status.VALUE_CHANGED : Status.MATCHED;
        } else {
            status = Status.MATCHED;
        }
        return new SamplerDiff(status, e, r, adds, rems, vals, skips);
    }

    private static boolean isDefaultPortEquiv(String ep, String ePort, String rp, String rPort) {
        String a = ePort == null ? "" : ePort.trim();
        String b = rPort == null ? "" : rPort.trim();
        if (a.equals(b)) return true;
        String proto = !ep.isEmpty() ? ep.toLowerCase(Locale.ROOT) : rp.toLowerCase(Locale.ROOT);
        if ("http".equals(proto) && ((a.isEmpty() && "80".equals(b)) || ("80".equals(a) && b.isEmpty()))) return true;
        if ("https".equals(proto) && ((a.isEmpty() && "443".equals(b)) || ("443".equals(a) && b.isEmpty()))) return true;
        return false;
    }

    private static void compareScalar(String label, String ev, String rv, Options o,
            List<ChangeDetail> vals, List<ChangeDetail> skips) {
        String a = ev == null ? "" : ev.trim();
        String b = rv == null ? "" : rv.trim();
        if (a.equals(b)) return;
        if ("Protocol".equals(label) && a.equalsIgnoreCase(b)) return;
        if ("Domain".equals(label) && a.equalsIgnoreCase(b)) return;
        if (o.skipCorrelated && containsExpr(a)) {
            List<String[]> cap = matchTemplate(a, b, false);
            if (cap != null) {
                for (String[] pair : cap) skips.add(new ChangeDetail(ChangeKind.SKIPPED_CORRELATION, label, pair[0], pair[1]));
                return;
            }
        }
        if (o.includeValueChanges) vals.add(new ChangeDetail(ChangeKind.MODIFIED_VALUE, label, a, b));
    }

    private static void diffParams(List<Param> ep, List<Param> rp, Options o,
            List<ChangeDetail> adds, List<ChangeDetail> rems, List<ChangeDetail> vals, List<ChangeDetail> skips) {
        Map<String, List<Param>> em = groupParams(ep);
        Map<String, List<Param>> rm = groupParams(rp);

        for (Map.Entry<String, List<Param>> entry : rm.entrySet()) {
            String key = entry.getKey();
            List<Param> rList = entry.getValue();
            List<Param> eList = em.get(key);
            if (eList == null) {
                for (Param p : rList) {
                    adds.add(new ChangeDetail(p.fromPath ? ChangeKind.ADDED_PATH_PARAM : ChangeKind.ADDED_QUERY_PARAM,
                            key, "", p.value));
                }
            } else {
                int common = Math.min(eList.size(), rList.size());
                for (int i = 0; i < common; i++) {
                    compareScalar("Param '" + key + "'", eList.get(i).value, rList.get(i).value, o, vals, skips);
                }
                for (int i = common; i < rList.size(); i++) {
                    Param p = rList.get(i);
                    adds.add(new ChangeDetail(p.fromPath ? ChangeKind.ADDED_PATH_PARAM : ChangeKind.ADDED_QUERY_PARAM,
                            key, "", p.value));
                }
                for (int i = common; i < eList.size(); i++) {
                    rems.add(new ChangeDetail(ChangeKind.REMOVED_PARAM, key, eList.get(i).value, ""));
                }
            }
        }
        for (Map.Entry<String, List<Param>> entry : em.entrySet()) {
            if (!rm.containsKey(entry.getKey())) {
                for (Param p : entry.getValue()) {
                    rems.add(new ChangeDetail(ChangeKind.REMOVED_PARAM, entry.getKey(), p.value, ""));
                }
            }
        }
    }

    private static Map<String, List<Param>> groupParams(List<Param> params) {
        Map<String, List<Param>> m = new LinkedHashMap<String, List<Param>>();
        for (Param p : params) {
            List<Param> l = m.get(p.name);
            if (l == null) m.put(p.name, l = new ArrayList<Param>());
            l.add(p);
        }
        return m;
    }

    private static void diffBody(String eRaw, String rRaw, Options o,
            List<ChangeDetail> adds, List<ChangeDetail> rems, List<ChangeDetail> vals, List<ChangeDetail> skips) {
        String e = eRaw == null ? "" : eRaw.trim();
        String r = rRaw == null ? "" : rRaw.trim();
        if (e.equals(r)) return;
        if (e.isEmpty() && !r.isEmpty()) {
            adds.add(new ChangeDetail(ChangeKind.ADDED_BODY_FIELD, "Body", "", summarize(r)));
            return;
        }
        if (!e.isEmpty() && r.isEmpty()) {
            rems.add(new ChangeDetail(ChangeKind.REMOVED_BODY_FIELD, "Body", summarize(e), ""));
            return;
        }
        if ((e.startsWith("{") || e.startsWith("[")) && (r.startsWith("{") || r.startsWith("["))) {
            try {
                Json.Node en = Json.parse(e);
                Json.Node rn = Json.parse(r);
                diffJson(en, e, rn, r, "$", o, adds, rems, vals, skips);
                return;
            } catch (FormatException ignore) {
                // Fall back to raw text comparison below
            }
        }
        compareScalar("Body", e, r, o, vals, skips);
    }

    private static void diffJson(Json.Node en, String eText, Json.Node rn, String rText, String path, Options o,
            List<ChangeDetail> adds, List<ChangeDetail> rems, List<ChangeDetail> vals, List<ChangeDetail> skips) {
        if (en.type == Json.Type.OBJECT && rn.type == Json.Type.OBJECT) {
            Map<String, Json.Node> eMap = new LinkedHashMap<String, Json.Node>();
            Map<String, Json.Node> rMap = new LinkedHashMap<String, Json.Node>();
            for (Json.Node ch : en.children) eMap.put(ch.key, ch);
            for (Json.Node ch : rn.children) rMap.put(ch.key, ch);

            for (Map.Entry<String, Json.Node> entry : rMap.entrySet()) {
                String k = entry.getKey();
                Json.Node rChild = entry.getValue();
                Json.Node eChild = eMap.get(k);
                String childPath = path + "." + k;
                if (eChild == null) {
                    adds.add(new ChangeDetail(ChangeKind.ADDED_BODY_FIELD, childPath, "", jsonValue(rChild, rText)));
                } else {
                    diffJson(eChild, eText, rChild, rText, childPath, o, adds, rems, vals, skips);
                }
            }
            for (Map.Entry<String, Json.Node> entry : eMap.entrySet()) {
                String k = entry.getKey();
                if (!rMap.containsKey(k)) {
                    rems.add(new ChangeDetail(ChangeKind.REMOVED_BODY_FIELD, path + "." + k, jsonValue(entry.getValue(), eText), ""));
                }
            }
        } else if (en.type == Json.Type.ARRAY && rn.type == Json.Type.ARRAY) {
            int min = Math.min(en.children.size(), rn.children.size());
            for (int i = 0; i < min; i++) {
                diffJson(en.children.get(i), eText, rn.children.get(i), rText, path + "[" + i + "]", o, adds, rems, vals, skips);
            }
            for (int i = min; i < rn.children.size(); i++) {
                adds.add(new ChangeDetail(ChangeKind.ADDED_BODY_FIELD, path + "[" + i + "]", "", jsonValue(rn.children.get(i), rText)));
            }
            for (int i = min; i < en.children.size(); i++) {
                rems.add(new ChangeDetail(ChangeKind.REMOVED_BODY_FIELD, path + "[" + i + "]", jsonValue(en.children.get(i), eText), ""));
            }
        } else {
            String ev = jsonValue(en, eText);
            String rv = jsonValue(rn, rText);
            compareScalar("Body " + path, ev, rv, o, vals, skips);
        }
    }

    private static String jsonValue(Json.Node n, String text) {
        if (n.type == Json.Type.STRING && n.end - n.start >= 2) {
            return text.substring(n.start + 1, n.end - 1);
        }
        return text.substring(n.start, n.end);
    }

    private static void diffHeaders(Map<String, String> eh, Map<String, String> rh, Options o,
            List<ChangeDetail> adds, List<ChangeDetail> rems, List<ChangeDetail> vals, List<ChangeDetail> skips) {
        Map<String, String[]> eMap = normalizeHeaders(eh, o.ignoreVolatileHeaders);
        Map<String, String[]> rMap = normalizeHeaders(rh, o.ignoreVolatileHeaders);
        for (Map.Entry<String, String[]> entry : rMap.entrySet()) {
            String lk = entry.getKey();
            String[] rv = entry.getValue();
            String[] ev = eMap.get(lk);
            if (ev == null) {
                adds.add(new ChangeDetail(ChangeKind.ADDED_HEADER, rv[0], "", rv[1]));
            } else {
                compareScalar("Header '" + rv[0] + "'", ev[1], rv[1], o, vals, skips);
            }
        }
        for (Map.Entry<String, String[]> entry : eMap.entrySet()) {
            if (!rMap.containsKey(entry.getKey())) {
                String[] ev = entry.getValue();
                rems.add(new ChangeDetail(ChangeKind.REMOVED_HEADER, ev[0], ev[1], ""));
            }
        }
    }

    private static Map<String, String[]> normalizeHeaders(Map<String, String> src, boolean ignoreVolatile) {
        Map<String, String[]> m = new LinkedHashMap<String, String[]>();
        for (Map.Entry<String, String> e : src.entrySet()) {
            String k = e.getKey().trim();
            String lk = k.toLowerCase(Locale.ROOT);
            if (ignoreVolatile && VOLATILE_HEADERS.contains(lk)) continue;
            m.put(lk, new String[]{k, e.getValue()});
        }
        return m;
    }

    // ------------------------------------------------------------- compiled template matcher
    static boolean containsExpr(String s) {
        return s != null && JMETER_EXPR.matcher(s).find();
    }

    static boolean isPureExpr(String s) {
        if (s == null) return false;
        return JMETER_EXPR.matcher(s.trim()).matches();
    }

    private static final class CompiledTemplate {
        final List<String> exprs;
        final Pattern primary;
        final Pattern leadingPrefixFallback;

        CompiledTemplate(List<String> exprs, Pattern primary, Pattern leadingPrefixFallback) {
            this.exprs = exprs;
            this.primary = primary;
            this.leadingPrefixFallback = leadingPrefixFallback;
        }

        List<String[]> match(String candidate) {
            Matcher cm = primary.matcher(candidate);
            if (!cm.matches() && leadingPrefixFallback != null) {
                cm = leadingPrefixFallback.matcher(candidate);
            }
            if (!cm.matches()) return null;
            List<String[]> captures = new ArrayList<String[]>();
            for (int i = 0; i < exprs.size(); i++) {
                captures.add(new String[]{exprs.get(i), cm.group(i + 1)});
            }
            return captures;
        }
    }

    private static CompiledTemplate compileTemplate(String template, boolean pathMode) {
        List<String> exprs = new ArrayList<String>();
        StringBuilder regex = new StringBuilder("^");
        StringBuilder fallback = (pathMode && template.startsWith("${")) ? new StringBuilder("^") : null;
        Matcher m = JMETER_EXPR.matcher(template);
        int pos = 0;
        boolean first = true;
        while (m.find()) {
            if (m.start() > pos) {
                String q = Pattern.quote(template.substring(pos, m.start()));
                regex.append(q);
                if (fallback != null) fallback.append(q);
            }
            exprs.add(m.group());
            regex.append(pathMode ? "([^/?#]+)" : "(.*?)");
            if (fallback != null) fallback.append(first ? "(.+?)" : "([^/?#]+)");
            first = false;
            pos = m.end();
        }
        if (pos < template.length()) {
            String q = Pattern.quote(template.substring(pos));
            regex.append(q);
            if (fallback != null) fallback.append(q);
        }
        regex.append("$");
        if (fallback != null) fallback.append("$");
        int flags = pathMode ? 0 : Pattern.DOTALL;
        return new CompiledTemplate(exprs, Pattern.compile(regex.toString(), flags),
                fallback != null ? Pattern.compile(fallback.toString(), flags) : null);
    }

    static List<String[]> matchTemplate(String template, String candidate, boolean pathMode) {
        if (template == null || candidate == null) return null;
        if (template.equals(candidate)) return Collections.emptyList();
        if (!containsExpr(template)) return null;
        return compileTemplate(template, pathMode).match(candidate);
    }

    private static String normalizePath(String p) {
        if (p == null) return "/";
        String t = p.trim();
        if (t.isEmpty()) return "/";
        if (t.length() > 1 && t.endsWith("/")) t = t.substring(0, t.length() - 1);
        return t;
    }

    private static String summarize(String s) {
        return s.length() <= 120 ? s : s.substring(0, 117) + "...";
    }

    private static void writeCsvRow(Writer w, String... cols) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < cols.length; i++) {
            if (i > 0) b.append(',');
            String v = cols[i] == null ? "" : cols[i];
            b.append('"').append(v.replace("\"", "\"\"")).append('"');
        }
        b.append('\n');
        w.write(b.toString());
    }

    private static String join(List<String> items, String sep) {
        StringBuilder b = new StringBuilder();
        for (String x : items) {
            if (b.length() > 0) b.append(sep);
            b.append(x);
        }
        return b.toString();
    }
}
