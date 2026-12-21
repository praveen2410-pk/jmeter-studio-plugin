# Studio JMeter Plugin — v1.0.0 Release Notes

**Release Tag:** `v1.0.0`  
**Target JMeter Version:** Apache JMeter 5.6.3  
**Java Version:** Java 8+

---

## Highlights

This is the **v1.0.0** release of **Studio JMeter Plugin**, bundling a full suite of scripting, correlation, parameterization, analysis, and UI productivity tools into a single JMeter `lib/ext` plugin.

### What's Included

- **Variable Inspector (`Ctrl+Alt+I`)**: 7-tab explorer (`All`, `CSV`, `Correlation`, `Parameters`, `JMeter Properties`, `Script Variables`, `Function Variables`) with live filtering, unused-variable detection, two-way refactoring, CSV column reordering, and CSV export.
- **Correlation & Parameterization**:
  - Right-click **Find & Create Correlation from selection** with automatic sampler matching across HTTP/Dummy samplers, inline expression validation (JSONPath, Regex, XPath, Boundary), and NeoLoad-style **Search / Replace** across the test plan.
  - **Create Variable** dialog supporting **User Defined Variables**, **CSV Data Set Config**, and **`user.properties`**.
  - `${` / `Ctrl+Space` variable auto-complete and `Ctrl+Z` / `Ctrl+Y` undo/redo in text editors.
- **Beautifier & Linter**: Format, compact, word-wrap, and validate/auto-fix JSON, XML/HTML, SQL, GraphQL, Groovy/JS, YAML, and CSV directly inside JMeter text fields.
- **Visual Mapper (`Ctrl+Alt+M`)**: Hierarchy view, API dependency graph, and live **Studio Execution Mapper** listener.
- **Compare JMX (`Ctrl+Alt+D`)**: Transaction-aware `.jmx` diffing, auto-correlate merge, and CSV export.
- **Dynamic Pacing Setup**: Little's Law pacing calculator and validator for Thread Groups.
- **Tree & Search Productivity**:
  - Tree name alignment and **Transaction Controller** child sampler prefixing.
  - Enhanced `Ctrl+F` tree search for samplers and transactions.
- **Listener Tools**: SLA threshold highlighter and listener table copy/edit utilities.
- **Remote System Manager**: Manage remote JMeter servers with Master IP display.
- **Themes & Localization**:
  - Opt-in **Dark Liquid Glass** Look & Feel (`Options > Look and Feel > Dark Liquid Glass`).
  - **Tamil (தமிழ்)** language option under `Options > Choose Language`.

---

## Installation

1. Build with `mvn clean package` (or download the release JAR).
2. Place `studio-jmeter-plugin-*.jar` in `<JMETER_HOME>/lib/ext/`.
3. Restart Apache JMeter 5.6.3.
