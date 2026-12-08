package com.studio.jmeter.gui;

import com.studio.jmeter.mapper.ExecutionPanel;
import com.studio.jmeter.mapper.ExecutionStats;
import java.awt.BorderLayout;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.visualizers.gui.AbstractVisualizer;

/** Listener (Add > Listener > Studio Execution Mapper) that feeds the live Execution Mapper. */
public class ExecutionMapperVisualizer extends AbstractVisualizer {
    private static final long serialVersionUID = 1L;

    public ExecutionMapperVisualizer() {
        super();
        setLayout(new BorderLayout(0, 5));
        setBorder(makeBorder());
        add(makeTitlePanel(), BorderLayout.NORTH);
        add(new ExecutionPanel(), BorderLayout.CENTER);
    }

    @Override public String getLabelResource() { return "studio_execution_mapper"; }

    @Override public String getStaticLabel() { return "Studio Execution Mapper"; }

    @Override public void add(SampleResult s) {
        ExecutionStats.INSTANCE.record(s.getSampleLabel(), s.isSuccessful(), s.getTime(), s.getStartTime(), s.getResponseCode(), s.getResponseMessage());
    }

    @Override public void clearData() { ExecutionStats.INSTANCE.reset(); }

    @Override public boolean isStats() { return false; }
}
