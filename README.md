# Studio JMeter Plugin

[![Version](https://img.shields.io/badge/version-1.1.0-blue.svg)](CHANGELOG.md)
[![JMeter](https://img.shields.io/badge/Apache%20JMeter-5.6.3-orange.svg)](https://jmeter.apache.org/)
[![Java](https://img.shields.io/badge/Java-17%2B-red.svg)](https://adoptium.net/)
[![License](https://img.shields.io/badge/License-Apache%202.0-green.svg)](LICENSE)

Productivity plugin for **Apache JMeter 5.6.3** (Java 17) — all features follow JMeter's active Look & Feel.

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

## Features

1. **Beautifier & Linter** — Format, compact, word-wrap, and validate/auto-fix JSON, XML/HTML, SQL, GraphQL, Groovy/JS, YAML, and CSV payloads and scripts.
2. **Correlation Value Finder** — Search loaded View Results Tree responses for selected request values and auto-detect the matching sampler.
3. **Parameterization** — Convert selected values into parameters stored in User Defined Variables, CSV Data Set Config, or `user.properties`.
4. **Sampler Aligner & TX Prefixing** — Align/normalize tree element names and prefix child samplers with their Transaction Controller name.
5. **Sampler & Transaction Search (`Ctrl+F`)** — Enhanced JMeter tree search for samplers and transactions.
6. **Runtime Aggregate Report SLA Highlighter** — Highlight Aggregate Report rows against configurable SLA thresholds in real time.
7. **Copy & Edit Aggregate Results** — Copy listener table contents cleanly and edit table values inline.
8. **Auto Response Extraction from Results Tree** — Create JSONPath, Regex, XPath, or Boundary Extractors directly from View Results Tree responses with live validation and NeoLoad-style Search / Replace.
9. **Variable Selector & Two-Way Update** — Right-click variable replacement/insertion and `${` / `Ctrl+Space` auto-complete, with two-way refactoring across the test plan.
10. **Auto Variable Detection & Variable Inspector (`Ctrl+Alt+I`)** — 7-tab explorer (`All`, `CSV`, `Correlation`, `Parameters`, `JMeter Properties`, `Script Variables`, `Function Variables`) with unused-variable filtering and CSV export.
11. **Dynamic Pacing (Little's Law)** — Calculate, apply, and validate Thread Group pacing using Little's Law.
12. **Git Support & JMX-Only Backup (`Ctrl+Alt+G`)** — Commit, push, pull, branch, and restore `.jmx` files (Bitbucket/GitHub/GitLab) with encrypted tokens and automatic offline local JMX snapshots (works even without Git installed).
13. **Undo & Redo for Saved Scripts** — Native-themed `↶` / `↷` toolbar buttons (up to 5 saved steps) with instant JMeter tree reload.
14. **Compare JMX (`Ctrl+Alt+D`)** — Transaction-aware `.jmx` diffing, auto-correlate merge, and CSV export.
15. **Visual Mapper (`Ctrl+Alt+M`)** — Test Plan Hierarchy and API Dependency Graph views.
16. **Remote System Manager** — Manage distributed JMeter remote hosts with Master IP display.
17. **Dark Liquid Glass & Tamil Language** — Opt-in Dark Liquid Glass theme (`Options > Look and Feel`) and Tamil localization (`Options > Choose Language`).
