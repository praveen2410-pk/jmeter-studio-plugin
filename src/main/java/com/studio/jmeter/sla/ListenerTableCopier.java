package com.studio.jmeter.sla;

import java.awt.Component;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.table.TableCellRenderer;

/**
 * Copies JMeter Aggregate Report and Summary Report tables to the clipboard
 * as both rich HTML (blue centered header, All Borders, centered numbers,
 * (ms)/(sec) 3-decimal unit formatting, and SLA cell colors for Email / Excel / Word / Docs)
 * and tab-separated plain text (TSV).
 */
public final class ListenerTableCopier {

    enum TimeUnitMode {
        AUTO, MS, SEC
    }

    private ListenerTableCopier() { }

    static final class CellData {
        final String text;
        final SlaRule.Status status;

        CellData(String text, SlaRule.Status status) {
            this.text = text == null ? "" : text;
            this.status = status == null ? SlaRule.Status.NONE : status;
        }
    }

    static final class TableSnapshot {
        final List<String> headers;       // display headers (with (ms) or (sec))
        final List<String> rawHeaders;    // resolved original headers for SLA evaluation
        final List<Boolean> secColumns;   // true when column was converted from ms to sec
        final List<List<CellData>> rows;

        TableSnapshot(List<String> headers, List<List<CellData>> rows) {
            this(headers, headers, null, rows);
        }

        TableSnapshot(List<String> headers, List<String> rawHeaders, List<Boolean> secColumns, List<List<CellData>> rows) {
            this.headers = headers;
            this.rawHeaders = rawHeaders;
            this.secColumns = secColumns;
            this.rows = rows;
        }
    }

    public static int copyToClipboard(JTable table) {
        if (table == null || table.getRowCount() == 0 || table.getColumnCount() == 0) return 0;
        return copySnapshotToClipboard(extract(table));
    }

    static int copySnapshotToClipboard(TableSnapshot snap) {
        if (snap == null || snap.rows.isEmpty() || snap.headers.isEmpty()) return 0;
        String html = toHtml(snap);
        String tsv = toTsv(snap);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new HtmlAndTextTransferable(html, tsv), null);
        return snap.rows.size();
    }

    static TableSnapshot extract(JTable table) {
        return extract(table, TimeUnitMode.AUTO);
    }

    static TableSnapshot extract(JTable table, TimeUnitMode unitMode) {
        int colCount = table.getColumnCount();
        int rowCount = table.getRowCount();
        SlaRule rule = SlaTableHighlighter.getRule(table);

        List<String> rawHeaders = new ArrayList<String>(colCount);
        for (int c = 0; c < colCount; c++) {
            rawHeaders.add(SlaRule.resolveHeader(table.getColumnName(c)));
        }

        // Determine per-column unit ((ms) vs (sec))
        boolean[] isTimeCol = new boolean[colCount];
        boolean[] useSec = new boolean[colCount];
        for (int c = 0; c < colCount; c++) {
            String h = rawHeaders.get(c);
            if (!isTimeMsColumn(h)) continue;
            isTimeCol[c] = true;
            if (unitMode == TimeUnitMode.SEC) {
                useSec[c] = true;
            } else if (unitMode == TimeUnitMode.MS) {
                useSec[c] = false;
            } else {
                boolean hasValue = false;
                boolean allAtLeast1Sec = true;
                for (int r = 0; r < rowCount; r++) {
                    Double ms = SlaRule.parseNumericValue(table.getValueAt(r, c), h);
                    if (ms != null) {
                        hasValue = true;
                        if (ms.doubleValue() < 1000.0) {
                            allAtLeast1Sec = false;
                            break;
                        }
                    }
                }
                useSec[c] = hasValue && allAtLeast1Sec;
            }
        }

        List<String> displayHeaders = new ArrayList<String>(colCount);
        List<Boolean> secFlags = new ArrayList<Boolean>(colCount);
        for (int c = 0; c < colCount; c++) {
            String h = rawHeaders.get(c);
            secFlags.add(Boolean.valueOf(useSec[c]));
            if (isTimeCol[c]) {
                String lower = h.toLowerCase(Locale.ROOT);
                if (lower.endsWith("(ms)") || lower.endsWith("(sec)")) {
                    displayHeaders.add(h);
                } else {
                    displayHeaders.add(h + (useSec[c] ? " (sec)" : " (ms)"));
                }
            } else {
                displayHeaders.add(h);
            }
        }

        List<List<CellData>> rows = new ArrayList<List<CellData>>(rowCount);
        for (int r = 0; r < rowCount; r++) {
            List<CellData> row = new ArrayList<CellData>(colCount);
            for (int c = 0; c < colCount; c++) {
                Object rawVal = table.getValueAt(r, c);
                String origHeader = rawHeaders.get(c);
                // Evaluate SLA using original ms value and original header
                SlaRule.Status status = rule != null ? rule.evaluate(origHeader, rawVal) : SlaRule.Status.NONE;
                String text;
                if (useSec[c]) {
                    Double ms = SlaRule.parseNumericValue(rawVal, origHeader);
                    text = ms != null
                            ? String.format(Locale.ROOT, "%.3f", ms.doubleValue() / 1000.0)
                            : renderText(table, r, c, rawVal);
                } else {
                    text = renderText(table, r, c, rawVal);
                }
                row.add(new CellData(text, status));
            }
            rows.add(row);
        }
        return new TableSnapshot(displayHeaders, rawHeaders, secFlags, rows);
    }

    static boolean isTimeMsColumn(String resolvedHeader) {
        String h = SlaRule.normalizeHeader(resolvedHeader);
        if (h.isEmpty() || "label".equals(h) || "sampler_label".equals(h)) return false;
        if (h.contains("sample") || h.contains("error") || h.contains("throughput")
                || h.contains("kb/") || h.contains("bytes")) {
            return false;
        }
        return h.equals("average") || h.equals("avg") || h.equals("median")
                || h.equals("min") || h.equals("max") || h.equals("maximum")
                || h.contains("% line") || h.contains("std. dev");
    }

    private static String renderText(JTable table, int row, int col, Object rawVal) {
        try {
            TableCellRenderer renderer = table.getCellRenderer(row, col);
            if (renderer != null) {
                Component comp = renderer.getTableCellRendererComponent(table, rawVal, false, false, row, col);
                if (comp instanceof JLabel) {
                    String txt = ((JLabel) comp).getText();
                    if (txt != null) return txt;
                }
            }
        } catch (RuntimeException ignore) { }
        return rawVal == null ? "" : rawVal.toString();
    }

    static String toHtml(TableSnapshot snap) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!--StartFragment-->");
        sb.append("<table border=\"1\" bordercolor=\"#4B5563\" cellspacing=\"0\" cellpadding=\"5\" ")
          .append("style=\"border-collapse:collapse;border:1px solid #4B5563;mso-border-alt:solid windowtext .5pt;font-family:Segoe UI,Arial,sans-serif;font-size:12px;color:#111827;\">\n");

        // Header row: blue background, white bold text, centered, All Borders
        sb.append("<thead><tr bgcolor=\"#1F4E78\" style=\"background-color:#1F4E78;color:#FFFFFF;\">");
        for (int c = 0; c < snap.headers.size(); c++) {
            sb.append("<th align=\"center\" valign=\"middle\" bgcolor=\"#1F4E78\" ")
              .append("style=\"border:1px solid #4B5563;mso-border-alt:solid windowtext .5pt;padding:6px 12px;background-color:#1F4E78;color:#FFFFFF;font-weight:700;text-align:center;vertical-align:middle;white-space:nowrap;\">")
              .append(escHtml(snap.headers.get(c)))
              .append("</th>");
        }
        sb.append("</tr></thead>\n<tbody>\n");

        // Data rows: Label left-aligned, numeric cells center-aligned, All Borders
        for (int r = 0; r < snap.rows.size(); r++) {
            List<CellData> row = snap.rows.get(r);
            boolean isTotal = !row.isEmpty() && "TOTAL".equalsIgnoreCase(row.get(0).text.trim());
            String defaultBg = isTotal ? "#F3F4F6" : (r % 2 == 1 ? "#F9FAFB" : "#FFFFFF");

            sb.append("<tr>");
            for (int c = 0; c < row.size(); c++) {
                CellData cell = row.get(c);
                String align = c == 0 ? "left" : "center";
                String bg = bgColorFor(cell.status, defaultBg);
                String fg = fgColorFor(cell.status);
                boolean bold = isTotal || cell.status == SlaRule.Status.BREACH_RED;

                sb.append("<td align=\"").append(align).append("\" valign=\"middle\" bgcolor=\"").append(bg).append("\" ")
                  .append("style=\"border:1px solid #4B5563;mso-border-alt:solid windowtext .5pt;padding:5px 12px;background-color:").append(bg)
                  .append(";color:").append(fg).append(";text-align:").append(align).append(";vertical-align:middle;");
                if (bold) sb.append("font-weight:700;");
                if (c == 0) sb.append("white-space:nowrap;");
                sb.append("\">").append(escHtml(cell.text)).append("</td>");
            }
            sb.append("</tr>\n");
        }
        sb.append("</tbody></table><!--EndFragment-->");
        return sb.toString();
    }

    static String toTsv(TableSnapshot snap) {
        StringBuilder sb = new StringBuilder();
        for (int c = 0; c < snap.headers.size(); c++) {
            if (c > 0) sb.append('\t');
            sb.append(cleanTsv(snap.headers.get(c)));
        }
        sb.append('\n');
        for (List<CellData> row : snap.rows) {
            for (int c = 0; c < row.size(); c++) {
                if (c > 0) sb.append('\t');
                sb.append(cleanTsv(row.get(c).text));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String bgColorFor(SlaRule.Status s, String fallback) {
        switch (s) {
            case BREACH_RED: return "#FFDADA";
            case WARN_YELLOW: return "#FFF3C4";
            case PASS_GREEN: return "#DCF8E2";
            default: return fallback;
        }
    }

    private static String fgColorFor(SlaRule.Status s) {
        switch (s) {
            case BREACH_RED: return "#AA1414";
            case WARN_YELLOW: return "#915F00";
            case PASS_GREEN: return "#14732D";
            default: return "#111827";
        }
    }

    private static String cleanTsv(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }

    private static String escHtml(String s) {
        if (s == null || s.isEmpty()) return "&nbsp;";
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '&': b.append("&amp;"); break;
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                case '"': b.append("&quot;"); break;
                case '\'': b.append("&#39;"); break;
                default: b.append(ch);
            }
        }
        return b.toString();
    }

    static final class HtmlAndTextTransferable implements Transferable {
        // On Windows, exposing allHtmlFlavor or selectionHtmlFlavor causes WDataTransferer
        // to skip HTMLCodec.convertToHTMLFormat(), omitting the required CF_HTML header.
        private static final DataFlavor[] FLAVORS = {
            DataFlavor.fragmentHtmlFlavor,
            DataFlavor.stringFlavor
        };

        private final String html;
        private final String plain;

        HtmlAndTextTransferable(String html, String plain) {
            this.html = html;
            this.plain = plain;
        }

        @Override public DataFlavor[] getTransferDataFlavors() {
            return FLAVORS.clone();
        }

        @Override public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.fragmentHtmlFlavor.equals(flavor) || DataFlavor.stringFlavor.equals(flavor);
        }

        @Override public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (DataFlavor.stringFlavor.equals(flavor)) return plain;
            if (DataFlavor.fragmentHtmlFlavor.equals(flavor)) return html;
            throw new UnsupportedFlavorException(flavor);
        }
    }
}
