package com.studio.jmeter.sla;

import com.studio.jmeter.ui.Gui;
import com.studio.jmeter.ui.StudioUi;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.TableColumnModel;

/**
 * Dialog for configuring per-column SLA highlight thresholds on Aggregate / Summary Report tables.
 * Dynamically loads all metric columns from the target JTable.
 */
public final class SlaHighlighterDialog extends JDialog {
    private static final class ColumnRow {
        final String header;
        final JCheckBox check;
        final JSpinner spinner;

        ColumnRow(String header, JCheckBox check, JSpinner spinner) {
            this.header = header;
            this.check = check;
            this.spinner = spinner;
        }
    }

    private final JTable targetTable;
    private final List<ColumnRow> columnRows = new ArrayList<ColumnRow>();
    private final JCheckBox passWarnCheck;

    public static void open(JTable table, String listenerName) {
        if (table == null) {
            Gui.info(Gui.frame(), "Open an Aggregate Report or Summary Report first.");
            return;
        }
        new SlaHighlighterDialog(table, listenerName).setVisible(true);
    }

    private SlaHighlighterDialog(JTable table, String listenerName) {
        super(Gui.frame(), "Studio - SLA Highlighter" + (listenerName != null ? " (" + listenerName + ")" : ""), true);
        this.targetTable = table;

        SlaRule current = SlaTableHighlighter.getRule(table);
        boolean hasExisting = current != null;

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(500, 340));
        setSize(540, 440);
        setLocationRelativeTo(Gui.frame());

        JPanel root = new JPanel(new BorderLayout(0, StudioUi.GAP));
        root.setBorder(StudioUi.outerBorder());

        JLabel info = new JLabel("Select columns & SLA thresholds:");
        info.setFont(info.getFont().deriveFont(Font.BOLD));
        root.add(info, BorderLayout.NORTH);

        JPanel form = StudioUi.cardPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 6, 4, 6);
        c.anchor = GridBagConstraints.WEST;

        List<String> headers = extractMetricHeaders(table);
        int row = 0;
        for (String header : headers) {
            Double existingVal = hasExisting ? current.getThreshold(header) : null;
            boolean enabled = hasExisting
                    ? existingVal != null
                    : isDefaultChecked(header);
            double value = existingVal != null
                    ? existingVal.doubleValue()
                    : SlaRule.defaultThresholdFor(header);

            String unit = SlaRule.unitForColumn(header);
            double maxBound = "%".equals(unit) ? 100.0 : 3600000.0;
            double step = "%".equals(unit) ? 0.5 : 50.0;

            final JCheckBox cb = new JCheckBox(header, enabled);
            final JSpinner spinner = new JSpinner(new SpinnerNumberModel(Math.min(value, maxBound), 0.0, maxBound, step));
            cb.setOpaque(false);
            spinner.setEnabled(enabled);
            spinner.setPreferredSize(new Dimension(105, spinner.getPreferredSize().height));
            cb.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) {
                    spinner.setEnabled(cb.isSelected());
                }
            });

            c.gridy = row++;
            c.gridx = 0; c.weightx = 0.5; form.add(cb, c);
            c.gridx = 1; c.weightx = 0.35; form.add(spinner, c);
            c.gridx = 2; c.weightx = 0.15; form.add(new JLabel(unit), c);

            columnRows.add(new ColumnRow(header, cb, spinner));
        }

        javax.swing.JScrollPane scroll = StudioUi.smoothScroll(form);
        scroll.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        root.add(scroll, BorderLayout.CENTER);

        // Footer: [x] Pass / Warning Colors  |  Clear All  Cancel  Apply SLA
        JPanel footer = new JPanel(new BorderLayout(StudioUi.GAP, 0));
        footer.setOpaque(false);

        passWarnCheck = new JCheckBox("Pass / Warning Colors",
                hasExisting && current.highlightPassAndWarning);
        passWarnCheck.setOpaque(false);
        passWarnCheck.setToolTipText("Highlight values < 95% of SLA in Green, 95%-99.9% in Yellow, and >= SLA in Red");

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(passWarnCheck);

        JButton clearBtn = StudioUi.secondaryButton("Clear All");
        clearBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                SlaTableHighlighter.apply(targetTable, SlaRule.disabled());
                dispose();
            }
        });

        JButton cancelBtn = StudioUi.secondaryButton("Cancel");
        cancelBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { dispose(); }
        });

        JButton applyBtn = StudioUi.primaryButton("Apply SLA");
        applyBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                Map<String, Double> map = new LinkedHashMap<String, Double>();
                for (ColumnRow cr : columnRows) {
                    if (cr.check.isSelected()) {
                        map.put(cr.header, ((Number) cr.spinner.getValue()).doubleValue());
                    }
                }
                SlaTableHighlighter.apply(targetTable, new SlaRule(map, passWarnCheck.isSelected()));
                dispose();
            }
        });

        buttons.add(clearBtn);
        buttons.add(cancelBtn);
        buttons.add(applyBtn);
        footer.add(buttons, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);

        setContentPane(root);
        getRootPane().setDefaultButton(applyBtn);
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancel");
        getRootPane().getActionMap().put("cancel", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { dispose(); }
        });
    }

    private static List<String> extractMetricHeaders(JTable table) {
        List<String> out = new ArrayList<String>();
        TableColumnModel cm = table.getColumnModel();
        if (cm != null) {
            for (int i = 0; i < cm.getColumnCount(); i++) {
                Object hv = cm.getColumn(i).getHeaderValue();
                String raw = hv != null ? hv.toString() : "";
                String header = SlaRule.resolveHeader(raw);
                if (SlaRule.isMetricColumn(header)) {
                    out.add(header);
                }
            }
        }
        return out;
    }

    private static boolean isDefaultChecked(String header) {
        String h = SlaRule.normalizeHeader(header);
        return h.equals("average") || h.equals("avg") || h.contains("90%") || SlaRule.isPercentColumn(h);
    }
}
