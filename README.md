# Studio JMeter Plugin

A practical productivity plugin for **Apache JMeter 5.6.3** that brings modern editing, correlation, parameterization, script comparison, pacing calculation, visual mapping, and UI enhancements right inside the JMeter GUI.

---

## Installation

1. **Build the plugin** (requires Java 8+ and Maven):
   ```bash
   mvn clean package
   ```
   Or build and copy directly into your JMeter installation:
   ```bash
   mvn clean package -Pinstall -Djmeter.home=C:/apache-jmeter-5.6.3
   ```
2. **Manual install**: Copy the generated JAR from `target/` (`studio-jmeter-plugin-*.jar`) into `<JMETER_HOME>/lib/ext/`.
3. **Restart JMeter**. You will see a new **Studio** menu in the top menu bar.

---

## Key Features

### 1. Variable Inspector (`Studio > Variable Inspector` / `Ctrl+Alt+I`)
A centralized explorer for every variable in your test plan, organized into 7 clean tabs:
- **All Variables**, **CSV Variables**, **Correlation Variables**, **Parameters** (UDVs, User Parameters, Counters, etc.), **JMeter Properties**, **Script Variables** (`vars.put(...)`), and **Function Variables** (script paths, CSV folders, timestamps, randoms, UUIDs, etc.).
- Live **Filter** and **Unused only** toggle, two-way **Edit / Save** across references and CSV column order, **Add** to UDV/Properties, **Copy**, **Export to CSV**, and double-click to jump to the element in the tree.

### 2. Smart Correlation & Parameterization (Right-Click > `Studio`)
- **Find & Create Correlation from selection**: Select any dynamic value in a request body, locate its first occurrence in loaded **View Results Tree** responses, auto-detect the matching sampler (by URL, method, payload, and headers), and create a **JSONPath**, **Regex**, **XPath**, or **Boundary Extractor**.
- **Expression Validator**: Test extractor expressions inline and preview match counts and extracted values before saving.
- **NeoLoad-Style Search / Replace**: Step through occurrences across the test plan with **Replace**, **Skip**, or **Replace All**.
- **Create Variable**: Turn any selected text into a parameter stored in **User Defined Variables**, **CSV Data Set Config** (auto-discovered or newly created), or **`user.properties`**.
- **Variable Auto-Complete**: Type `$` or `${` (or press `Ctrl+Space`) in any editable field for instant variable suggestions, with `Ctrl+Z` / `Ctrl+Y` undo/redo support.

### 3. Beautifier, Linter & Editor Tools (Right-Click > `Studio > Beautifier`)
- **Beautify** or **Compact (Remove Extra Spaces)** on selection or full text with auto-detection for **JSON, XML/HTML, SQL, GraphQL, Groovy/JS, YAML, and CSV**.
- **Validate & Fix**: Highlights syntax issues with line/column numbers and offers one-click or bulk auto-fixes.
- **Word Wrap** toggle for text areas (including View Results Tree response viewers).

### 4. Visual Mapper (`Studio > Visual Mapper` / `Ctrl+Alt+M`)
- **Hierarchy Viewer** for your test plan structure.
- **API Dependency Graph** showing how extractors and variables connect samplers.
- **Live Execution Map** via `Add > Listener > Studio Execution Mapper` to monitor execution flow in real time.

### 5. Compare JMX (`Studio > Compare JMX` / `Ctrl+Alt+D`)
- Transaction-aware comparison between two `.jmx` scripts.
- Highlights differences, supports **auto-correlate merge**, and exports comparison results to CSV.

### 6. Dynamic Pacing Setup (Right-Click Thread Group)
- Little's Law-based **Dynamic Pacing** calculator and applier for Thread Groups, with transaction summaries and inline validation runs.

### 7. Tree & Search Enhancements
- **Tree Name Alignment**: Right-click elements in the test plan tree to align/normalize sampler and controller names.
- **Transaction Child Prefixing**: Option on Transaction Controllers to prefix child sampler names with the transaction name.
- **Enhanced `Ctrl+F` Search**: Cleaner search bar with **Search In** alignment and sampler/transaction name matching.

### 8. Listener SLA Highlighter & Table Tools
- **SLA Highlighter**: Highlight listener table rows against configurable SLA thresholds.
- **Table Copy & Edit**: Copy listener table contents cleanly and edit table content inline.

### 9. Remote System Manager
- Manage distributed JMeter remote hosts directly from JMeter, showing the **Master IP** in the header and saving host configurations.

### 10. UI Themes & Language Support
- **Dark Liquid Glass** (`Options > Look and Feel > Dark Liquid Glass`): Optional frosted dark theme with capsule inputs, semantic toolbar pills, and rounded menus (leaves JMeter's default Look & Feel untouched unless enabled).
- **Tamil Language Support** (`Options > Choose Language > Tamil (தமிழ்)`): Adds Tamil localization with Tamil-capable font fallback.
