package com.studio.jmeter.vars;

import java.util.Enumeration;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.MultiProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.testelement.property.TestElementProperty;

/** Walks every string property of every element of the open test plan (including nested collections). */
public final class PropertyWalker {
    public interface NodeVisitor { void visit(JMeterTreeNode node, TestElement element); }

    public interface Visitor {
        /** Return the new value, or the same/ null to leave unchanged. */
        String visit(JMeterTreeNode node, TestElement el, String topKey, String path, String value);
    }

    private PropertyWalker() { }

    public static void forEachNode(NodeVisitor v) {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null) return;
        JMeterTreeNode root = (JMeterTreeNode) gp.getTreeModel().getRoot();
        Enumeration<?> en = root.preorderEnumeration();
        while (en.hasMoreElements()) {
            Object o = en.nextElement();
            if (!(o instanceof JMeterTreeNode)) continue;
            JMeterTreeNode n = (JMeterTreeNode) o;
            TestElement te = n.getTestElement();
            if (te != null) v.visit(n, te);
        }
    }

    /** @return number of values changed */
    public static int walk(final JMeterTreeNode node, final TestElement te, final Visitor v) {
        int changes = 0;
        PropertyIterator it = te.propertyIterator();
        while (it.hasNext()) {
            JMeterProperty p = it.next();
            String k = p.getName();
            if (TestElement.GUI_CLASS.equals(k) || TestElement.TEST_CLASS.equals(k)) continue;
            changes += walkProp(node, te, te, p, k, k, v);
        }
        return changes;
    }

    private static int walkProp(JMeterTreeNode node, TestElement te, TestElement owner, JMeterProperty p, String top, String path, Visitor v) {
        int c = 0;
        if (p instanceof MultiProperty) {
            int i = 0;
            PropertyIterator it = ((MultiProperty) p).iterator();
            while (it.hasNext()) { c += walkProp(node, te, owner, it.next(), top, path + "[" + i + "]", v); i++; }
        } else if (p instanceof TestElementProperty) {
            TestElement el = ((TestElementProperty) p).getElement();
            if (el != null) {
                PropertyIterator it = el.propertyIterator();
                while (it.hasNext()) { JMeterProperty sp = it.next(); c += walkProp(node, te, el, sp, top, path + "/" + sp.getName(), v); }
            }
        } else {
            String val = p.getStringValue();
            if (val == null || val.isEmpty()) return 0;
            String nv = v.visit(node, te, top, path, val);
            if (nv != null && !nv.equals(val)) {
                String propName = p.getName();
                if (owner != null && propName != null && !propName.isEmpty() && owner.getProperty(propName) == p) {
                    owner.setProperty(propName, nv);
                } else {
                    p.setObjectValue(nv);
                }
                c++;
            }
        }
        return c;
    }

    public static int walkAll(final Visitor v) {
        final int[] total = {0};
        forEachNode(new NodeVisitor() {
            @Override public void visit(JMeterTreeNode node, TestElement element) { total[0] += walk(node, element, v); }
        });
        return total[0];
    }
}
