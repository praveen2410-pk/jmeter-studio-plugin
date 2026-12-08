package com.studio.jmeter.beautify;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Builds an XPath for the XML element/attribute under a text offset of a raw XML document. */
public final class XPathBuilder {
    private static final class El {
        String name; int start, contentStart, contentEnd; El parent; final List<El> kids = new ArrayList<El>(); int index = 1, same = 1;
    }

    private XPathBuilder() { }

    /** @return {absolute path, short //name path} or null when the offset is not inside an element. */
    public static String[] build(String s, int offset) {
        List<El> all = new ArrayList<El>();
        El cur = null;
        int n = s.length(), i = 0;
        while (i < n) {
            if (s.charAt(i) != '<') { i++; continue; }
            if (s.startsWith("<!--", i)) { int e = s.indexOf("-->", i); i = e < 0 ? n : e + 3; continue; }
            if (s.startsWith("<![CDATA[", i)) { int e = s.indexOf("]]>", i); i = e < 0 ? n : e + 3; continue; }
            if (s.startsWith("<?", i) || s.startsWith("<!", i)) { int e = s.indexOf('>', i); i = e < 0 ? n : e + 1; continue; }
            if (i + 1 < n && s.charAt(i + 1) == '/') {
                int e = s.indexOf('>', i);
                if (e < 0) break;
                if (cur != null) { cur.contentEnd = i; cur = cur.parent; }
                i = e + 1; continue;
            }
            int e = tagEnd(s, i);
            if (e < 0) break;
            int ns = i + 1, ne = ns;
            while (ne < n && !Character.isWhitespace(s.charAt(ne)) && s.charAt(ne) != '>' && s.charAt(ne) != '/') ne++;
            El el = new El();
            el.name = s.substring(ns, ne); el.start = i; el.contentStart = e + 1; el.parent = cur;
            if (cur != null) cur.kids.add(el);
            all.add(el);
            if (s.charAt(e - 1) == '/') el.contentEnd = e + 1; else { el.contentEnd = n; cur = el; }
            i = e + 1;
        }
        for (El el : all) {
            Map<String, Integer> cnt = new HashMap<String, Integer>();
            for (El k : el.kids) { Integer c = cnt.get(k.name); cnt.put(k.name, c == null ? 1 : c + 1); k.index = cnt.get(k.name); }
            for (El k : el.kids) k.same = cnt.get(k.name);
        }
        El hit = null;
        String attr = null;
        for (El el : all) {
            if (offset > el.start && offset < el.contentStart) {
                Matcher m = Pattern.compile("([\\w:.-]+)\\s*=\\s*[\"'][^\"']*$").matcher(s.substring(el.start, offset));
                if (m.find()) { hit = el; attr = m.group(1); }
                else hit = el;
                break;
            }
        }
        if (hit == null) for (El el : all) if (offset >= el.contentStart && offset <= el.contentEnd) hit = el; // last match = deepest
        if (hit == null) return null;
        StringBuilder abs = new StringBuilder();
        List<El> chain = new ArrayList<El>();
        for (El e = hit; e != null; e = e.parent) chain.add(0, e);
        for (El e : chain) abs.append('/').append(seg(e, true));
        String shortP = "//" + seg(hit, false);
        if (attr != null) { abs.append("/@").append(attr); shortP += "/@" + attr; }
        return new String[]{abs.toString(), shortP};
    }

    private static String seg(El e, boolean withIndex) {
        String nm = e.name.indexOf(':') >= 0 ? "*[local-name()='" + e.name.substring(e.name.indexOf(':') + 1) + "']" : e.name;
        return withIndex && e.same > 1 ? nm + "[" + e.index + "]" : nm;
    }

    private static int tagEnd(String s, int from) {
        char q = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q != 0) { if (c == q) q = 0; }
            else if (c == '"' || c == '\'') q = c;
            else if (c == '>') return i;
        }
        return -1;
    }
}
