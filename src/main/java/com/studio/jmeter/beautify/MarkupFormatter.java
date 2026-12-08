package com.studio.jmeter.beautify;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/** XML (DOM based) and HTML (tag based, lenient) formatting. */
final class MarkupFormatter {
    private static final Set<String> VOID = new HashSet<String>(Arrays.asList(
            "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr"));
    private static final Set<String> RAW = new HashSet<String>(Arrays.asList("script", "style", "pre", "textarea"));
    private static final Pattern TAG = Pattern.compile("<!--.*?-->|<![^>]*>|<\\?.*?\\?>|<[^>]+>", Pattern.DOTALL);

    private MarkupFormatter() { }

    // ------------------------------------------------------------------ XML
    static Document parseXml(String src) throws FormatException {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            try { f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true); } catch (Exception ignore) { }
            try { f.setFeature("http://xml.org/sax/features/external-general-entities", false); } catch (Exception ignore) { }
            try { f.setFeature("http://xml.org/sax/features/external-parameter-entities", false); } catch (Exception ignore) { }
            DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(new DefaultHandler());
            return b.parse(new InputSource(new StringReader(src)));
        } catch (SAXParseException e) {
            throw new FormatException(e.getMessage() + " (line " + e.getLineNumber() + ", column " + e.getColumnNumber() + ")",
                    FormatException.offsetOf(src, e.getLineNumber(), e.getColumnNumber()));
        } catch (Exception e) {
            throw new FormatException(String.valueOf(e.getMessage()), -1);
        }
    }

    static void validateXml(String src) throws FormatException { parseXml(src); }

    static String xml(String src, boolean pretty) throws FormatException {
        Document d = parseXml(src);
        stripWs(d.getDocumentElement());
        try {
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.setOutputProperty(OutputKeys.INDENT, pretty ? "yes" : "no");
            if (pretty) t.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            boolean decl = src.trim().startsWith("<?xml");
            t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, decl ? "no" : "yes");
            if (decl && d.getXmlEncoding() != null) t.setOutputProperty(OutputKeys.ENCODING, d.getXmlEncoding());
            StringWriter w = new StringWriter();
            t.transform(new DOMSource(d), new StreamResult(w));
            return w.toString().replace("\r\n", "\n").trim();
        } catch (Exception e) {
            throw new FormatException(String.valueOf(e.getMessage()), -1);
        }
    }

    private static void stripWs(Node n) {
        boolean hasText = false;
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
            if ((c.getNodeType() == Node.TEXT_NODE || c.getNodeType() == Node.CDATA_SECTION_NODE)
                    && !c.getNodeValue().trim().isEmpty()) { hasText = true; break; }
        }
        Node c = n.getFirstChild();
        while (c != null) {
            Node next = c.getNextSibling();
            if (c.getNodeType() == Node.TEXT_NODE && !hasText && c.getNodeValue().trim().isEmpty()) n.removeChild(c);
            else if (c.getNodeType() == Node.ELEMENT_NODE) stripWs(c);
            c = next;
        }
    }

    // ----------------------------------------------------------------- HTML
    private static String tagName(String tag) {
        Matcher m = Pattern.compile("^</?\\s*([A-Za-z][A-Za-z0-9:-]*)").matcher(tag);
        return m.find() ? m.group(1).toLowerCase() : "";
    }

    static void validateHtml(String src) throws FormatException {
        ArrayDeque<String> st = new ArrayDeque<String>();
        Matcher m = TAG.matcher(src);
        while (m.find()) {
            String tag = m.group();
            if (tag.startsWith("<!") || tag.startsWith("<?")) continue;
            String name = tagName(tag);
            if (name.isEmpty()) continue;
            if (tag.startsWith("</")) {
                if (st.isEmpty() || !st.peek().equals(name))
                    throw new FormatException("Unexpected closing tag </" + name + ">", m.start());
                st.pop();
            } else if (!tag.endsWith("/>") && !VOID.contains(name)) {
                st.push(name);
                if (RAW.contains(name)) {
                    int e = src.toLowerCase().indexOf("</" + name, m.end());
                    if (e < 0) throw new FormatException("Unclosed <" + name + ">", m.start());
                    m.region(e, src.length());
                }
            }
        }
        if (!st.isEmpty()) throw new FormatException("Unclosed <" + st.peek() + ">", src.length());
    }

    static String html(String src, boolean pretty) throws FormatException {
        if (!pretty) return htmlMinify(src);
        StringBuilder o = new StringBuilder();
        Matcher m = TAG.matcher(src);
        int pos = 0, depth = 0;
        while (m.find()) {
            text(o, src.substring(pos, m.start()), depth);
            String tag = m.group();
            String name = tagName(tag);
            if (tag.startsWith("</")) {
                depth = Math.max(0, depth - 1);
                line(o, depth, tag);
                pos = m.end();
            } else if (tag.startsWith("<!") || tag.startsWith("<?") || tag.endsWith("/>") || VOID.contains(name) || name.isEmpty()) {
                line(o, depth, tag);
                pos = m.end();
            } else if (RAW.contains(name)) {
                int e = src.toLowerCase().indexOf("</" + name, m.end());
                if (e < 0) e = src.length();
                line(o, depth, tag);
                String body = src.substring(m.end(), e);
                if (name.equals("pre") || name.equals("textarea")) {
                    o.append(body);
                } else {
                    for (String l : body.trim().split("\n")) { if (!l.trim().isEmpty()) line(o, depth + 1, l.trim()); }
                }
                int close = src.indexOf('>', e);
                if (close < 0) close = src.length() - 1;
                if (name.equals("pre") || name.equals("textarea")) o.append(src, e, close + 1).append('\n');
                else line(o, depth, src.substring(e, close + 1));
                pos = close + 1;
                m.region(Math.min(pos, src.length()), src.length());
            } else {
                line(o, depth, tag);
                depth++;
                pos = m.end();
            }
        }
        text(o, src.substring(Math.min(pos, src.length())), depth);
        return o.toString().trim();
    }

    private static void text(StringBuilder o, String txt, int depth) {
        String t = txt.replaceAll("\\s+", " ").trim();
        if (!t.isEmpty()) line(o, depth, t);
    }

    private static void line(StringBuilder o, int depth, String s) {
        if (o.length() > 0 && o.charAt(o.length() - 1) != '\n') o.append('\n');
        for (int i = 0; i < depth; i++) o.append("  ");
        o.append(s).append('\n');
    }

    private static String htmlMinify(String src) {
        java.util.List<String> keep = new java.util.ArrayList<String>();
        Matcher m = Pattern.compile("(?is)<(script|style|pre|textarea)\\b.*?</\\1\\s*>").matcher(src);
        StringBuffer sb = new StringBuffer();
        while (m.find()) { keep.add(m.group()); m.appendReplacement(sb, "\u0001" + (keep.size() - 1) + "\u0002"); }
        m.appendTail(sb);
        String r = sb.toString().replaceAll("(?s)<!--(?!\\[if).*?-->", "").replaceAll(">\\s+<", "><").replaceAll("\\s{2,}", " ").trim();
        for (int i = 0; i < keep.size(); i++) r = r.replace("\u0001" + i + "\u0002", keep.get(i));
        return r;
    }
}
