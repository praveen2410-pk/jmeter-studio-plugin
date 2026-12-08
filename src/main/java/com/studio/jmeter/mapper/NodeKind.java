package com.studio.jmeter.mapper;

import java.awt.Color;
import org.apache.jmeter.assertions.Assertion;
import org.apache.jmeter.config.ConfigElement;
import org.apache.jmeter.control.Controller;
import org.apache.jmeter.processor.PostProcessor;
import org.apache.jmeter.processor.PreProcessor;
import org.apache.jmeter.samplers.SampleListener;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.timers.Timer;

/** Classifies JMeter elements for the visual mappers. */
final class NodeKind {
    private NodeKind() { }

    static String of(TestElement te) {
        if (te instanceof TestPlan) return "Test Plan";
        if (te instanceof AbstractThreadGroup) return "Thread Group";
        if (te instanceof Controller && !(te instanceof Sampler)) return "Controller";
        if (te instanceof Sampler) return "Sampler";
        if (te instanceof Assertion) return "Assertion";
        if (te instanceof PostProcessor) return "Post-processor";
        if (te instanceof PreProcessor) return "Pre-processor";
        if (te instanceof Timer) return "Timer";
        if (te instanceof ConfigElement) return "Config";
        if (te instanceof SampleListener) return "Listener";
        return "Other";
    }

    static Color color(String kind) {
        switch (kind) {
            case "Test Plan": return new Color(0x5B6CFF);
            case "Thread Group": return new Color(0x7E57C2);
            case "Controller": return new Color(0x00897B);
            case "Sampler": return new Color(0x1E88E5);
            case "Assertion": return new Color(0xE53935);
            case "Post-processor": return new Color(0xF4511E);
            case "Pre-processor": return new Color(0xFB8C00);
            case "Timer": return new Color(0x8D6E63);
            case "Config": return new Color(0x6D8B3A);
            case "Listener": return new Color(0x546E7A);
            default: return new Color(0x757575);
        }
    }
}
