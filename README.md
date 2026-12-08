# Studio JMeter Plugin 1.1 (JMeter 5.6.3)

Build and install:

    mvn clean package -Pinstall -Djmeter.home=C:/apache-jmeter-5.6.3     # copies the jar into lib/ext
    # or: mvn clean package, copy target/studio-jmeter-plugin-1.1.0.jar to <JMETER_HOME>/lib/ext, restart JMeter

## Right-click menu: Studio
**Editable fields / bodies**
* **Beautifier**: Beautify, *Remove Extra Spaces (compact)*, *Validate & Fix...*, Copy Formatted, Language (auto / forced), Syntax Highlight, Word Wrap, Find & Replace, Undo (Ctrl+Z), Redo (Ctrl+Y), *Payload History...*. Works on the selection, or the whole field when nothing is selected.
* **Validate & Fix**: every syntax problem is listed with line/column, highlighted in the editor and explained. Per issue: *Fix this*, *Skip* (not a real error), *Previous*; or *Fix all*. Auto-fixes: JSON (commas, quotes, brackets, True/False), XML/HTML (unclosed / mismatched tags, `&`, attribute quotes), Groovy/JS (brackets, strings, missing `;` as an optional warning), SQL/GraphQL (brackets, quotes), YAML (tabs, `key:value`), CSV (missing columns).
* **Payload History**: before every Studio change (beautify, compact, fixes, parameterize, restore) the previous payload is saved on disk (`~/.jmeter-studio/history`). After a test run you can reopen *Payload History...* on the same element and restore an older version - it also works after restarting JMeter.
* **Variables**: *Insert variable* / *Replace selection with variable* (acts exactly on the text you selected), *Parameterize selection...*, *Create variable...*. Typing `$` or `${` (or Ctrl+Space) opens the variable list.
* Studio never shows the Variables menu in read-only response viewers.

**Response viewers (View Results Tree text/JSON panes)**
* **Correlation > Create Extractor from selection**: JSON (JSONPath), Regular Expression, XPath or Boundary extractor on the sampler that produced the response. Expression is generated from your selection, with match count preview, default `<var>_not_found`, Match No. and "Apply to" (body / headers / URL / code). `${var}` is copied to the clipboard. Also *Copy JSONPath* / *Copy XPath*.

## Parameterization (Variables > Parameterize selection / Create variable)
Select a value in a request, choose where to store it, edit the name and values, press *Store*:
| Store in | What happens |
|---|---|
| User Defined Variables | One UDV element at the **top of the Thread Group** that holds the request. More variables update that same element (existing names get the new value). |
| CSV Data Set Config | `studio_testdata.csv` is written next to the saved script: row 1 = variable names, rows below = values under each variable. A single CSV Data Set element at the top of the Thread Group reads it (`ignoreFirstRow=true`). Existing variable: new values are added below (duplicates skipped) or overwrite its values - your choice in the dialog. |
| JMeter properties | Written to `bin/user.properties` (existing names updated) and active immediately; use `${__P(name)}`. |
Name and expression are always identical (`${name}`, or `${__P(name)}` for properties). The selected text is replaced by the expression.

## Variable Inspector (Studio menu)
Detects variables from User Defined Variables (including the Test Plan's), CSV Data Set, User Parameters, JSON/Regex/Boundary/XPath/CSS/JMESPath extractors, JDBC result variables, Counters, ForEach, Random Variable, **script `vars.put()`**, and **functions** such as `${__counter(FALSE,id)}`, `${__Random(1,9,num)}`. Tabs: *Variables* (occurrences, where defined: type + pre/post/config, locations, rename / replace everywhere), *Missing variables* (used but never defined - select and create them as UDV/CSV/property in one step; ideal for old/imported scripts), *Correlation hints* (hard-coded tokens/IDs/UUIDs, unused extractor variables), *Possible typos* (`$ {x}`, `${ x }`, `{{x}}`, unclosed `${` with one-click fix).

## Visual Mapper
Studio > Visual Mapper: hierarchy (click, drag to move, right-click enable/disable), API dependency graph, live execution map (add *Add > Listener > Studio Execution Mapper*).

## Notes
* Beautify for Groovy/JS keeps line breaks (significant in Groovy). *Remove Extra Spaces* only strips whitespace/comments.
* The View Results Tree "XML" view is a JMeter tree, not text - use its *Text* or *JSON* view (or the raw response) to select values.
* Test-plan edits made by Studio mark the plan as modified; save the plan to keep them.
