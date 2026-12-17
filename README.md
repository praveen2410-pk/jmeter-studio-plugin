# Studio JMeter Plugin 1.1.0 (JMeter 5.6.3)

Build and install:

```bash
mvn clean package -Pinstall -Djmeter.home=C:/apache-jmeter-5.6.3     # builds and copies the jar into lib/ext
# or: mvn clean package, copy target/studio-jmeter-plugin-1.1.0.jar to <JMETER_HOME>/lib/ext, restart JMeter
```

---

## Top-Level Menu: `Studio`
* **Variable Inspector...** (`Ctrl+Alt+I`): Clean 7-section variable explorer, editor, function catalog, and CSV column manager.
* **Visual Mapper...** (`Ctrl+Alt+M`): Hierarchy viewer, API dependency graph, and live execution map (with *Add > Listener > Studio Execution Mapper*).
* **Compare JMX...** (`Ctrl+Alt+D`): Transaction-aware JMX comparison, auto-correlate merge, and CSV export.
* **Dark Liquid Glass** *(under `Options > Look and Feel`, unchecked by default)*: Opt-in frosted dark theme built on `Darklaf - One Dark`. Leaves JMeter's default Look & Feel undisturbed unless checked; unchecking restores JMeter's default `Metal` Look & Feel. Switching prompts JMeter's standard Restart dialog and applies cleanly with or without restart.
* **About Studio plugin**: Version and quick shortcuts overview.

---

## Dark Liquid Glass UI (`Options > Look and Feel > Dark Liquid Glass`)
* **Semantic Frosted Toolbar Pills**: Emerald green **Run** pill, ruby **Stop / Shutdown** pills, sapphire **File / Open / Save / Templates** pills, violet **Search / Reset / Clear** pills, teal **Start no timers**, and a frosted **Logs / Warning** counter pill.
* **Capsule `()` Inputs & Dropdowns**: Single-line text fields (`Name`, `Comments`, `Protocol`, `Server Name or IP`, `Port`, `Path`, etc.) and `JComboBox` dropdowns use smooth full-capsule rounded ends with zero sharp corners and soft focus halos.
* **Smooth Navigation Menus**: Rounded 14px frosted glass dropdown popups (`File`, `Edit`, `Search`, `Run`, `Options`, `Tools`, `Studio`, `Help`, and right-click menus) with rounded selection pills.
* **Native Look & Feel Safety**: Choosing any theme under `Options > Look and Feel` automatically unchecks and uninstalls Dark Liquid Glass overrides; JMeter `JOptionPane` confirmation/restart dialogs always preserve native Look & Feel dimensions and `Yes` / `No` buttons.

---

## Right-Click Menu: `Studio`

### Editable Fields / Request Bodies
* **Beautifier**:
  * **Beautify** (`selection` or `all` with auto-detected language: JSON, XML/HTML, SQL, GraphQL, Groovy/JS, YAML, CSV)
  * **Remove Extra Spaces (compact)** (`selection` or `all`)
  * **Validate & Fix...**: Lists syntax issues with line/column, highlight, and per-issue or bulk auto-fixes
  * **Word Wrap**: Toggles line wrapping on `JTextArea` editors
* **Variables** *(shown only in editable fields, never in read-only response viewers)*:
  * **Replace selection with variable** / **Insert variable at cursor**: Grouped by variable source (including **Function Variables**) with value-matching suggestions
  * **Create variable...**: Opens the Create Variable dialog using the selected text as the value
  * Typing `$` or `${` (or pressing `Ctrl+Space`) opens variable auto-complete; `Ctrl+Z` / `Ctrl+Y` undoes/redoes Studio edits
* **Correlation**:
  * **Find & Create Correlation from selection...**: Searches loaded View Results Tree results (`.jtl` or test run) for the first occurrence of the selected value in response data (or response headers), switches View Results Tree to the **Response data** tab with the match highlighted, and opens the **Create Extractor** dialog.

### Read-Only Response Viewers (View Results Tree)
* **Beautifier**: **Word Wrap**
* **Correlation**:
  * **Create Extractor from selection... (JSON / Regex / XPath / Boundary)**
* **Variable Inspector...**

---

## Correlation & NeoLoad-Style Search / Replace
1. **Create Extractor (`Studio - Create Extractor (Correlation)`)**:
   * **Auto-detected target sampler** (read-only display, no dropdown): Matches the response back to the test-plan sampler by **URL/endpoint, HTTP method, body/payload, and headers** (working across HTTP Samplers, Dummy Samplers, etc., even when sampler names in an enhanced script do not match the loaded `.jtl` log). Prefers enabled samplers and selects the **first occurrence** in test-plan design order when the same API appears multiple times.
   * Supports **JSON Extractor (JSONPath)**, **Regular Expression Extractor**, **XPath Extractor**, and **Boundary Extractor**.
   * **Validate Expression**: Tests the expression and prints match count and extracted value(s) in the **Validation Output** box below *Default value:*; changing **Match No.** updates the extracted output in real time.
   * **Create Extractor and Replace the variable**: Adds the post-processor under the matched sampler, returns to the originating sampler (when started from request body search), and opens the compact floating **Search / Replace** popup.
2. **Search / Replace Popup**:
   * Initial buttons: **Replace Manually** | **Replace All** | **Cancel**.
   * **Replace Manually** steps through each occurrence in the test plan (excluding disabled elements, listeners, extractors, and `RESPONSE_DATA`) with **Replace** | **Skip** | **Replace All**, highlighting each match in JMeter's editor and updating both the `TestElement` property and active GUI.

---

## Create Variable / Parameterization (`Variables > Create variable...`)
* Automatically generates unique default variable names (`value1`, `value2`, ...) so the selected literal goes into **Value(s)** instead of becoming the variable name, and replaces the selected text with `${name}` on save.
* Two-way synced **Variable name** and **Expression** columns (`${name}` — no `__P` prefix), both editable directly in the table.
* Single action button: **Add variable** (closing the dialog cancels).
* **Storage options**:

| Store in | Behavior |
|---|---|
| **User Defined Variables** | Creates or updates a single `Arguments` element at the top of the current Thread Group. |
| **CSV Data Set Config** | Discovers enabled CSV configs **on the sampler or above it inside the same Thread Group** (never outside the Thread Group). Uses 1 matching CSV automatically; opens a compact selector dropdown if 2+ match; creates `studio_testdata.csv` at the top of the Thread Group if none exist. Appends new values below matching columns or adds new columns, preserving existing delimiter and `ignoreFirstRow` settings. |
| **JMeter properties (`user.properties`)** | Saves `name=value` to `bin/user.properties` and activates it immediately in the current JMeter session. |

---

## Variable Inspector (`Studio > Variable Inspector...`)
Clean 7-section table (`Name | Expression | Value | Source | Usage`) with live **Filter** and **Unused only** toggle per section:
* **All Variables**
* **CSV Variables** (*Value* displays `Column 1`, `Column 2`, ...)
* **Correlation Variables** (*Value* displays the extractor's JSONPath / Regex / Boundary / XPath expression)
* **Parameters** (User Defined Variables, User Parameters, Counters, Generators, and undefined references)
* **JMeter Properties** (`${__P(...)}`, `${__property(...)}`, `${__setProperty(...)}`, `props.get/put`)
* **Script Variables** (view-only: `vars.put(...)` / `vars.putObject(...)` variables from JSR223/BeanShell scripts and Post-Processors)
* **Function Variables** (`Name | Expression | Value` — Source and Usage columns omitted): Auto-loaded **Script JMX Path**, **Script Folder**, auto-discovered **CSV Data Folder / CSV Data Files** near the script or one directory up, timestamps `${__time(,)}`, `${__time(HH:mm:ss,)}`, `${__time(dd-MM-yyyy,)}`, `${__time(dd-MM-yyyy HH:mm:ss.SSS,)}`, 12-digit `${__Random(100000000000,999999999999,)}`, `${__UUID()}`, `${__RandomString(...)}`, `${__timeShift(...)}`, `${__counter(...)}`, `${__threadNum}`, plus script-defined function variables. Supports **Edit / Save** to customize variable names and function expressions, and appears in right-click **Studio > Variables > Replace selection with variable**.

**Actions**:
* **Add**: Enabled on `CSV Variables`, `Correlation Variables`, `Parameters`, `JMeter Properties`, and `Function Variables` (stores selected or preset function/path variables into User Defined Variables or JMeter Properties).
* **Copy**: Copies selected or all expressions in the active section (right-click any row to copy **Expression**, **Value / Path**, or **Name**).
* **Export**: Exports the active section's visible rows to CSV.
* **Edit / Save**: Two-way editing of **Name** and **Expression** across definitions, `${...}` references (including `FunctionProperty` fields), and `vars.get/put()` scripts; on **Function Variables**, edits **Name** and **Function Expression** directly and persists overrides; editing CSV **Column N** swaps/reorders `variableNames` alignment on the `CSVDataSet` element (`a,b` -> `b,a`). Disabled on **Script Variables**.
* **Refresh**: Re-scans the open test plan. Double-clicking any row selects that element in JMeter's tree.

---

## Notes
* Beautify for Groovy/JS preserves line breaks (significant in Groovy). *Remove Extra Spaces* strips unnecessary whitespace/comments.
* In View Results Tree, use the **Text** or **JSON** response view to select values for correlation.
* Edits made by Studio mark the test plan as modified; save the `.jmx` file to persist them.
