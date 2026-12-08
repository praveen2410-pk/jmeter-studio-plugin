package com.studio.jmeter.mapper;

import com.studio.jmeter.ui.Gui;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;

/** Visual Mapper window: Hierarchy, API Dependency and Execution modes. */
public final class VisualMapperFrame extends JFrame {
    private static VisualMapperFrame instance;
    private final HierarchyPanel hierarchy = new HierarchyPanel();
    private final DependencyPanel dependency = new DependencyPanel();

    public static void open() {
        if (instance == null || !instance.isDisplayable()) instance = new VisualMapperFrame();
        instance.reload();
        instance.setVisible(true);
        instance.toFront();
    }

    private VisualMapperFrame() {
        super("Studio - Visual Mapper");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1250, 760);
        setLocationRelativeTo(Gui.frame());
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("A. Hierarchy Mapper", new JScrollPane(hierarchy));
        tabs.addTab("B. API Dependency Mapper", dependency);
        tabs.addTab("C. Execution Mapper", new ExecutionPanel());
        JButton refresh = new JButton("Refresh from test plan");
        refresh.addActionListener(new ActionListener() { public void actionPerformed(ActionEvent e) { reload(); } });
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        bar.add(refresh);
        getContentPane().add(bar, BorderLayout.NORTH);
        getContentPane().add(tabs, BorderLayout.CENTER);
    }

    private void reload() {
        try { com.studio.jmeter.ui.Gui.refreshAfterModelQuiet(); } catch (RuntimeException ignore) { }
        hierarchy.rebuild();
        dependency.rebuild();
    }
}
