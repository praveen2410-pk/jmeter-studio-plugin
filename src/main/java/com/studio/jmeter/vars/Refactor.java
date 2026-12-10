package com.studio.jmeter.vars;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.testelement.TestElement;

/** Rename / replace across the entire plan: headers, URL paths, parameters, bodies, assertions, configs... */
public final class Refactor {
    private Refactor() { }

    /** Renames a variable everywhere: ${old}, ${old_g1}/${old_matchNr}, its definitions and vars.get/put("old"). */
    public static int rename(String oldName, String newName, final boolean includeDefinitions, final boolean includeScripts) {
        final String o = oldName, n = newName;
        final Pattern ref = Pattern.compile("\\$\\{" + Pattern.quote(o) + "(?=(?:_g\\d*|_\\d+(?:_g\\d+)?|_matchNr|_ALL)?\\})");
        final String refRepl = Matcher.quoteReplacement("${" + n);
        final Pattern script = Pattern.compile("(vars\\.(?:get|put|getObject|putObject|remove)\\(\\s*[\"'])" + Pattern.quote(o) + "([\"'])");
        return PropertyWalker.walkAll(new PropertyWalker.Visitor() {
            @Override public String visit(JMeterTreeNode node, TestElement el, String top, String path, String value) {
                if (VariableIndex.isScriptKey(top)) return includeScripts ? script.matcher(value).replaceAll("$1" + Matcher.quoteReplacement(n) + "$2") : null;
                String v = ref.matcher(value).replaceAll(refRepl);
                if (includeDefinitions) {
                    String kl = top.toLowerCase();
                    if (kl.endsWith("refname") || kl.endsWith("referencenames") || kl.endsWith("refnames") || top.equals("variableNames")
                            || top.equals("resultVariable") || top.equals("CounterConfig.name") || top.equals("ForeachController.returnVal")
                            || top.equals("variableName")) {
                        v = replaceToken(v, o, n);
                    } else if (el instanceof Arguments && path.endsWith("/Argument.name") && v.trim().equals(o)) {
                        v = n;
                    }
                }
                return v;
            }
        });
    }

    /** Renames a JMeter property across ${__P(old)}, ${__property(old)}, ${__setProperty(old)} and props.get/put/setProperty("old"). */
    public static int renameProperty(String oldName, String newName) {
        final String o = oldName, n = newName;
        final Pattern propRef = Pattern.compile("(\\$\\{\\s*(?:__P|__property|__setProperty)\\(\\s*)" + Pattern.quote(o) + "(?=\\s*[,)])");
        final String propRepl = "$1" + Matcher.quoteReplacement(n);
        final Pattern script = Pattern.compile("(props\\.(?:get|put|setProperty|getProperty|remove)\\(\\s*[\"'])" + Pattern.quote(o) + "([\"'])");
        return PropertyWalker.walkAll(new PropertyWalker.Visitor() {
            @Override public String visit(JMeterTreeNode node, TestElement el, String top, String path, String value) {
                if (VariableIndex.isScriptKey(top)) {
                    String s = script.matcher(value).replaceAll("$1" + Matcher.quoteReplacement(n) + "$2");
                    return propRef.matcher(s).replaceAll(propRepl);
                }
                return propRef.matcher(value).replaceAll(propRepl);
            }
        });
    }

    /** Literal find &amp; replace in every string property of the plan. */
    public static int replaceText(final String find, final String replace) {
        if (find.isEmpty()) return 0;
        return PropertyWalker.walkAll(new PropertyWalker.Visitor() {
            @Override public String visit(JMeterTreeNode node, TestElement el, String top, String path, String value) {
                return value.contains(find) ? value.replace(find, replace) : null;
            }
        });
    }

    private static String replaceToken(String list, String o, String n) {
        StringBuilder b = new StringBuilder();
        for (String part : list.split("(?<=[;,])|(?=[;,])")) {
            if (part.equals(";") || part.equals(",")) b.append(part);
            else b.append(part.trim().equals(o) ? part.replace(o, n) : part);
        }
        return b.toString();
    }
}
