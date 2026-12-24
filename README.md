# Studio JMeter Plugin

[![Version](https://img.shields.io/badge/version-1.1.0-blue.svg)](CHANGELOG.md)
[![JMeter](https://img.shields.io/badge/Apache%20JMeter-5.6.3-orange.svg)](https://jmeter.apache.org/)
[![Java](https://img.shields.io/badge/Java-17%2B-red.svg)](https://adoptium.net/)
[![License](https://img.shields.io/badge/License-Apache%202.0-green.svg)](LICENSE)

Productivity plugin for **Apache JMeter 5.6.3** (Java 17) — all features follow JMeter's active Look & Feel.

![Studio JMeter Plugin - Dark Liquid Glass UI](sample/sample_Image/f17.png)

---
## Features

### 1. Beautifier & Linter
Format, compact, word-wrap, and validate/auto-fix JSON, XML/HTML, SQL, GraphQL, Groovy/JS, YAML, and CSV payloads and scripts.

![Beautifier & Linter](sample/sample_Image/f1.png)

### 2. Auto Response Extraction & Correlation
Create JSONPath, Regex, XPath, or Boundary Extractors directly from **View Results Tree** responses with live validation, auto-matched target samplers, and NeoLoad-style Search / Replace.

![View Results Tree Correlation Menu](sample/sample_Image/f2.png)

![Create Extractor with Live Validation](sample/sample_Image/f2_1.png)

### 3. Variable Selector, Parameterization & Inspector (`Ctrl+Alt+I`)
Right-click variable replacement/insertion (including **Function Variables**), `${` / `Ctrl+Space` auto-complete, parameterization into UDV / CSV / `user.properties`, and a 7-tab **Variable Inspector** with two-way refactoring.

![Variable Selector & Function Variables](sample/sample_Image/f3.png)

### 4. Sampler Aligner & Transaction Child Prefixing
Align/normalize tree element names and prefix child samplers with their Transaction Controller name.

![Transaction Child Prefixing](sample/sample_Image/f4.png)

### 5. Enhanced Sampler & Transaction Search (`Ctrl+F`)
Search and highlight samplers and transactions directly in JMeter's tree.

![Enhanced Search Tree](sample/sample_Image/f5.png)

### 6. Runtime Aggregate Report SLA Highlighter
Highlight Aggregate Report rows in real time against configurable SLA thresholds (green / yellow / red).

![Runtime Aggregate Report SLA Highlighter](sample/sample_Image/f6.png)

### 7. Copy & Edit Aggregate Results
Copy listener table contents cleanly (`ms` / `sec` toggle, column selector) and edit or remove rows inline.

![Copy & Edit Aggregate Results](sample/sample_Image/f7.png)

### 8. Dynamic Pacing (Little's Law)
Calculate, apply, and validate Thread Group pacing using Little's Law.

![Dynamic Pacing Setup](sample/sample_Image/f11.png)

### 9. Git Support & JMX-Only Backup (`Ctrl+Alt+G`)
Commit, push, pull, branch, and restore `.jmx` files (Bitbucket / GitHub / GitLab) with encrypted tokens and optional offline local JMX snapshots (works even without Git installed).

> **Note (Opt-in by default):** Automatic backup, Git commit, and Git push on Save/Run are **off by default** and never modify your `.gitignore` or push to your remote automatically. To enable them, open `Studio > Git & JMX Backup > Setup` and explicitly check **Auto-backup & sync on Save** or **Auto-commit & push on Run**.

![Git & JMX Backup](sample/sample_Image/f12.png)

### 10. Action-by-Action Undo & Redo (`Ctrl+Z` / `Ctrl+Y`)
Automatically enables JMeter's native undo history (`undo.history.size=5` by default in `user.properties`, respecting any custom value you set) and adds global `Ctrl+Z` / `Ctrl+Y` (`Ctrl+Shift+Z`) shortcuts for both JMeter tree actions and Notepad-style text editing across unsaved and saved `.jmx` plans.

### 11. Visual Mapper (`Ctrl+Alt+M`)
Interactive **Test Plan Hierarchy** and **API Dependency Graph** views.

![Visual Mapper](sample/sample_Image/f15.png)

### 12. Remote System Manager
Manage distributed JMeter remote hosts with Master IP display and live status checks.

![Remote System Manager](sample/sample_Image/f16.png)

### 13. Compare JMX (`Ctrl+Alt+D`), Dark Liquid Glass & Tamil Language
- **Compare JMX**: Transaction-aware `.jmx` diffing, auto-correlate merge, and CSV export.
- **Dark Liquid Glass** (`Options > Look and Feel`): Opt-in frosted dark theme with capsule inputs and semantic toolbar pills.
- **Tamil Language** (`Options > Choose Language`): Tamil (`தமிழ்`) localization with Tamil-capable font fallback.

---
## Installation

1. Build the JAR:
   ```bash
   mvn clean package
   ```
   Or build and copy directly to JMeter:
   ```bash
   mvn clean package -Pinstall -Djmeter.home=C:/apache-jmeter-5.6.3
   ```
2. Copy `target/studio-jmeter-plugin-1.0.0.jar` to `<JMETER_HOME>/lib/ext/`.
3. Restart Apache JMeter.

---
