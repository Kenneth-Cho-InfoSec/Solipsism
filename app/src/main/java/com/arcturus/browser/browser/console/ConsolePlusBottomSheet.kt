package com.arcturus.browser.browser.console

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.arcturus.browser.adblock.custom.ElementPickerController
import com.arcturus.browser.extensions.setViewWithDialogMargins
import com.arcturus.browser.userscript.UserScript
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.arcturus.browser.R
import io.reactivex.rxjava3.disposables.CompositeDisposable
import org.json.JSONObject

class ConsolePlusBottomSheet : BottomSheetDialogFragment() {

    interface ConsoleHost : ConsoleBottomSheet.ConsoleHost {
        fun currentWebView(): WebView?
        fun currentUrl(): String
        fun elementsHtmlBeautify(): Boolean
        fun startElementInspector()
        fun lastInspectedElement(): ElementPickerController.InspectedElement?
        fun hideInspectedElement(url: String, selector: String): Boolean
        fun matchingUserScripts(url: String): List<UserScript>
        fun runUserScriptNow(script: UserScript)
        fun editUserScript(scriptId: String)
        fun promoteToUserScriptStudio(initialSource: String)
        fun openUserScriptStudio()
    }

    private var tabId: Int = -1
    private val disposables = CompositeDisposable()
    private val consoleAdapter = ConsoleLogAdapter()
    private val domAdapter = SimpleTextAdapter()
    private var displayedNetworkEntries: List<NetworkLog.Entry> = emptyList()
    private var displayedScripts: List<UserScript> = emptyList()
    private val netAdapter = SimpleTextAdapter { index ->
        displayedNetworkEntries.getOrNull(index)?.let(::showNetworkEntryDialog)
    }
    private val kvAdapter = SimpleTextAdapter()
    private val scriptsAdapter = SimpleTextAdapter { index ->
        displayedScripts.getOrNull(index)?.let(::showScriptActionDialog)
    }

    private fun host(): ConsoleHost? = activity as? ConsoleHost

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.dialog_console_plus, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        tabId = arguments?.getInt(ARG_TAB_ID, -1) ?: -1
        val tabs = view.findViewById<TabLayout>(R.id.console_plus_tabs)
        val container = view.findViewById<ViewGroup>(R.id.console_plus_container)
        val close = view.findViewById<View>(R.id.console_plus_close)

        val panelIds = listOf(
            R.layout.dialog_console,
            R.layout.dialog_console_plus_elements,
            R.layout.dialog_console_plus_network,
            R.layout.dialog_console_plus_storage,
            R.layout.dialog_console_plus_scripts
        )
        val panels = panelIds.map { layoutInflater.inflate(it, container, false) }
        panels.forEach { container.addView(it) }
        val initialTab = (arguments?.getInt(ARG_INITIAL_TAB, 0) ?: 0).coerceIn(0, panelIds.lastIndex)
        panels.forEachIndexed { i, v -> v.visibility = if (i == initialTab) View.VISIBLE else View.GONE }

        tabs.addTab(tabs.newTab().setText("Console"))
        tabs.addTab(tabs.newTab().setText("Elements"))
        tabs.addTab(tabs.newTab().setText("Network"))
        tabs.addTab(tabs.newTab().setText("Storage"))
        tabs.addTab(tabs.newTab().setText(R.string.console_tab_scripts))
        val selectedColor = 0xFFFFFFFF.toInt()
        val normalColor = 0xB3FFFFFF.toInt() // white, ~70% opacity when unfocused
        tabs.setTabTextColors(normalColor, selectedColor)
        tabs.setSelectedTabIndicatorColor(selectedColor)
        tabs.isTabIndicatorFullWidth = true
        tabs.setBackgroundColor(android.graphics.Color.TRANSPARENT)

        var elementsLoaded = false
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                val i = tab?.position ?: 0
                panels.forEachIndexed { idx, v -> v.visibility = if (idx == i) View.VISIBLE else View.GONE }
                if (i == 1 && !elementsLoaded) {
                    elementsLoaded = true
                    loadElementsHtml(panels[1])
                } else if (i == 4) {
                    wireScripts(panels[4])
                }
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        close.setOnClickListener { dismiss() }

        // Console panel wiring
        // Hide duplicated chrome: Console+ provides the drag handle, title, and close.
        val consolePanel = panels[0] as? ViewGroup
        consolePanel?.getChildAt(0)?.visibility = View.GONE // drag handle
        (consolePanel?.getChildAt(1) as? ViewGroup)?.let { header ->
            // title TextView (index 0), context (index 1), spacer (index 2), clear (index 3), close (index 4)
            header.getChildAt(0)?.visibility = View.GONE
            header.findViewById<View>(R.id.console_context)?.visibility = View.GONE
            header.findViewById<View>(R.id.console_clear)?.visibility = View.GONE
            header.findViewById<View>(R.id.console_close)?.visibility = View.GONE
        }
        wireConsole(panels[0])
        // Elements (lazy-loaded when tab selected)
        wireElements(panels[1])
        // Network
        wireNetwork(panels[2])
        // Storage
        wireStorage(panels[3])
        // Scripts
        wireScripts(panels[4])
        if (initialTab > 0) {
            tabs.getTabAt(initialTab)?.select()
            if (initialTab == 1) {
                elementsLoaded = true
                loadElementsHtml(panels[1])
            }
        }
    }

    private fun wireConsole(v: View) {
        val list = v.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.console_list)
        list.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(requireContext())
        list.adapter = consoleAdapter
        val input = v.findViewById<android.widget.EditText>(R.id.console_input)
        fun runCommand() {
            val code = input.text.toString()
            val trimmed = code.trim()
            if (trimmed.isEmpty()) return
            if (trimmed == "clear") {
                host()?.consoleStore(tabId)?.clear()
            } else {
                host()?.evaluateConsole(tabId, code)
            }
            input.text.clear()
        }
        v.findViewById<View>(R.id.console_run).setOnClickListener { runCommand() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND ||
                actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                runCommand(); true
            } else false
        }
        // Syntax highlighting on the console input
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (s == null) return
                val text = s.toString()
                // remove existing spans
                s.getSpans(0, s.length, ForegroundColorSpan::class.java).forEach { s.removeSpan(it) }
                CONSOLE_INPUT_RULES.forEach { applyColorSpans(s, text, it.regex, it.color, group = it.group) }
            }
        })
        val emptyView = v.findViewById<View>(R.id.console_empty)
        host()?.consoleStore(tabId)?.entries()?.let { obs ->
            obs.observeOn(io.reactivex.rxjava3.android.schedulers.AndroidSchedulers.mainThread())
                .subscribe { list ->
                    consoleAdapter.submitList(list)
                    emptyView?.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                }
                .let { disposables.add(it) }
        }
    }

    private fun wireElements(v: View) {
        val tree = v.findViewById<RecyclerView>(R.id.dom_tree)
        val props = v.findViewById<TextView>(R.id.props_rows)
        val pickBtn = v.findViewById<Button>(R.id.elements_pick)
        val hideBtn = v.findViewById<Button>(R.id.elements_hide)
        val cssBtn = v.findViewById<Button>(R.id.elements_css)
        val refreshBtn = v.findViewById<Button>(R.id.elements_refresh)
        tree.layoutManager = LinearLayoutManager(requireContext())
        tree.adapter = domAdapter

        val inspected = host()?.lastInspectedElement()
        hideBtn.isEnabled = inspected != null
        cssBtn.isEnabled = inspected != null
        if (inspected != null) {
            domAdapter.submit(
                listOf(
                    "Selected: ${inspected.selector} (<${inspected.tag}>)",
                    "CSS: ${inspected.computedCss}",
                )
            )
            props?.text = highlightHtmlWithEmbedded(inspected.outerHtml)
        } else {
            domAdapter.submit(listOf("(select Elements to load page HTML)"))
            props?.text = ""
        }

        pickBtn.setOnClickListener {
            dismiss()
            host()?.startElementInspector()
        }
        hideBtn.setOnClickListener {
            val target = host()?.lastInspectedElement() ?: return@setOnClickListener
            val pageUrl = host()?.currentUrl().orEmpty()
            if (host()?.hideInspectedElement(pageUrl, target.selector) == true) {
                host()?.currentWebView()?.evaluateJavascript(
                    "(function(){document.querySelectorAll(${JSONObject.quote(target.selector)}).forEach(function(e){e.style.setProperty('display','none','important');});})();",
                    null,
                )
                Toast.makeText(requireContext(), R.string.block_element_saved, Toast.LENGTH_SHORT).show()
            }
        }
        cssBtn.setOnClickListener {
            val target = host()?.lastInspectedElement() ?: return@setOnClickListener
            val input = EditText(requireContext()).apply {
                hint = getString(R.string.console_elements_css_hint)
                setText(R.string.console_elements_css_sample)
            }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.console_elements_css_title, target.selector))
                .setViewWithDialogMargins(input)
                .setNegativeButton(R.string.action_cancel, null)
                .setNeutralButton(R.string.userscript_studio_promote) { _, _ ->
                    val cssBody = input.text.toString().trim()
                    if (cssBody.isNotEmpty()) {
                        val host = runCatching { java.net.URI(host()?.currentUrl().orEmpty()).host }
                            .getOrNull().orEmpty().ifBlank { "*" }
                        val script = com.arcturus.browser.userscript.UserScriptStudioCatalog.buildCssModScript(
                            name = "CSS Mod ($host)",
                            host = host,
                            selector = target.selector,
                            cssBody = cssBody,
                        )
                        host()?.promoteToUserScriptStudio(script)
                    }
                }
                .setPositiveButton(R.string.action_ok) { _, _ ->
                    val cssBody = input.text.toString().trim()
                    if (cssBody.isNotEmpty()) {
                        val rule = "${target.selector} { $cssBody }"
                        val js = "(function(){var s=document.createElement('style');s.textContent=${JSONObject.quote(rule)};document.head.appendChild(s);})();"
                        host()?.currentWebView()?.evaluateJavascript(js, null)
                    }
                }
                .show()
        }
        refreshBtn.setOnClickListener { loadElementsHtml(v, forceRefresh = true) }
    }

    private fun loadElementsHtml(v: View, forceRefresh: Boolean = false) {
        val inspected = host()?.lastInspectedElement()
        val props = v.findViewById<TextView>(R.id.props_rows)
        if (!forceRefresh && inspected != null && props?.text?.isNotBlank() == true) {
            return
        }
        domAdapter.submit(listOf("(loading page HTML…)"))
        props?.text = ""

        val js = "(function(){ try { return document.documentElement.outerHTML; } catch(e){ return '<error: '+e.message+'>'; } })();"
        val beautify = host()?.elementsHtmlBeautify() ?: true
        val cb: (String?) -> Unit = { res ->
            Thread {
                val raw = res?.let {
                    try { org.json.JSONArray("[$it]").optString(0) } catch (_: Exception) { it.trim('"') }
                } ?: ""
                val max = 20_000
                val truncated = raw.length > max
                var html = if (truncated) raw.take(max) else raw
                if (beautify) html = beautifyHtmlCode(html)
                if (truncated) html += "\n\n… (truncated, ${raw.length} chars total)"
                val highlighted: CharSequence = try {
                    highlightHtmlWithEmbedded(html)
                } catch (_: Throwable) {
                    html
                }
                activity?.runOnUiThread {
                    if (!isAdded) return@runOnUiThread
                    try {
                        domAdapter.submit(listOf(if (truncated) "Full page HTML (truncated, beautified=${beautify})" else "Full page HTML (beautified=${beautify})"))
                        props?.text = highlighted
                    } catch (_: Throwable) {
                        domAdapter.submit(listOf("(failed to display page HTML)"))
                    }
                }
            }.start()
        }
        val wv = host()?.currentWebView()
        if (wv != null) wv.evaluateJavascript(js, android.webkit.ValueCallback { r -> cb(r) })
        else domAdapter.submit(listOf("(page HTML unavailable for this tab)"))
    }

    private fun beautifyHtmlCode(input: String): String {
        val s = input.replace("\r\n", "\n")
        val voidTags = setOf("area","base","br","col","embed","hr","img","input","link","meta","param","source","track","wbr")
        val out = StringBuilder(s.length + 256)
        var i = 0
        var indent = 0
        fun appendIndent() { repeat(indent.coerceAtLeast(0)) { out.append("  ") } }
        while (i < s.length) {
            when {
                s.startsWith("<!--", i) -> {
                    val end = s.indexOf("-->", i + 4).let { if (it == -1) s.length else it + 3 }
                    appendIndent(); out.append(s.substring(i, end)).append('\n')
                    i = end
                }
                s.startsWith("<?", i) -> {
                    val end = s.indexOf("?>", i + 2).let { if (it == -1) s.length else it + 2 }
                    val block = s.substring(i, end)
                    block.lines().forEach { line ->
                        appendIndent(); out.append(line.trimEnd()).append('\n')
                    }
                    i = end
                }
                s.startsWith("</", i) -> {
                    val end = s.indexOf('>', i).let { if (it == -1) s.length else it + 1 }
                    indent = (indent - 1).coerceAtLeast(0)
                    appendIndent(); out.append(s.substring(i, end).trim()).append('\n')
                    i = end
                }
                s[i] == '<' -> {
                    val end = s.indexOf('>', i).let { if (it == -1) s.length else it + 1 }
                    val tag = s.substring(i, end)
                    val nameMatch = Regex("^<\\s*([a-zA-Z0-9:-]+)").find(tag)
                    val name = nameMatch?.groupValues?.get(1)?.lowercase() ?: ""
                    val selfClosing = tag.trimEnd().endsWith("/>") || name in voidTags
                    appendIndent(); out.append(tag.trim()).append('\n')
                    if (name == "script" || name == "style") {
                        val closeTag = "</$name>"
                        val closeIdx = s.indexOf(closeTag, end, ignoreCase = true)
                        val contentEnd = if (closeIdx == -1) s.length else closeIdx
                        val content = s.substring(end, contentEnd)
                        if (content.isNotBlank()) {
                            indent++
                            content.trim('\n', '\r').lines().forEach { line ->
                                if (line.isBlank()) out.append('\n') else { appendIndent(); out.append(line.trimEnd()).append('\n') }
                            }
                            indent = (indent - 1).coerceAtLeast(0)
                        }
                        if (closeIdx != -1) {
                            val cEnd = s.indexOf('>', closeIdx).let { if (it == -1) s.length else it + 1 }
                            appendIndent(); out.append(s.substring(closeIdx, cEnd).trim()).append('\n')
                            i = cEnd
                        } else {
                            i = contentEnd
                        }
                        continue
                    }
                    if (!selfClosing && name.isNotEmpty() && !name.startsWith("!")) indent++
                    i = end
                }
                else -> {
                    val next = s.indexOf('<', i).let { if (it == -1) s.length else it }
                    val text = s.substring(i, next)
                    if (text.isNotBlank()) {
                        text.trim('\n', '\r').lines().forEach { line ->
                            if (line.isNotBlank()) { appendIndent(); out.append(line.trim()).append('\n') }
                        }
                    }
                    i = next
                }
            }
        }
        return out.toString().trimEnd()
    }

    private fun applyColorSpans(
        spannable: Spannable,
        source: CharSequence,
        regex: Regex,
        color: Int,
        offset: Int = 0,
        group: Int = 0
    ) {
        regex.findAll(source).forEach { m ->
            val range = if (group == 0) m.range else (m.groups[group]?.range ?: return@forEach)
            spannable.setSpan(
                ForegroundColorSpan(color),
                offset + range.first,
                offset + range.last + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    private fun highlightHtmlWithEmbedded(html: String): CharSequence {
        val span = SpannableString(html)
        // Base HTML highlighting
        HTML_RULES.forEach { applyColorSpans(span, html, it.regex, it.color, group = it.group) }
        // PHP, <style>, and <script> blocks
        highlightEmbeddedBlock(span, html, PHP_BLOCK_REGEX, PHP_RULES, group = 0)
        highlightEmbeddedBlock(span, html, STYLE_BLOCK_REGEX, CSS_RULES, group = 1)
        highlightEmbeddedBlock(span, html, SCRIPT_BLOCK_REGEX, JS_RULES, group = 1)
        return span
    }

    private fun highlightEmbeddedBlock(
        span: Spannable,
        html: String,
        blockRegex: Regex,
        rules: List<HighlightRule>,
        group: Int
    ) {
        blockRegex.findAll(html).forEach { m ->
            val range = if (group == 0) m.range else (m.groups[group]?.range ?: return@forEach)
            val region = html.substring(range.first, range.last + 1)
            rules.forEach { applyColorSpans(span, region, it.regex, it.color, offset = range.first, group = it.group) }
        }
    }

    private fun wireNetwork(v: View) {
        val list = v.findViewById<RecyclerView>(R.id.net_list)
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = netAdapter
        val thrNone = v.findViewById<Button>(R.id.thr_none)
        val thrSlow = v.findViewById<Button>(R.id.thr_slow)
        val thrOff = v.findViewById<Button>(R.id.thr_off)
        val copyHar = v.findViewById<Button>(R.id.net_copy_har)
        val clearBtn = v.findViewById<Button>(R.id.net_clear)

        fun updateThrottleUi() {
            val mode = NetworkLog.throttleMode
            thrNone.alpha = if (mode == NetworkThrottleMode.NONE) 1f else 0.55f
            thrSlow.alpha = if (mode == NetworkThrottleMode.SLOW_3G) 1f else 0.55f
            thrOff.alpha = if (mode == NetworkThrottleMode.OFFLINE) 1f else 0.55f
        }

        fun refresh() {
            updateThrottleUi()
            val entries = NetworkLog.all().reversed()
            displayedNetworkEntries = entries
            val items = entries.map { e ->
                val short = e.url.removePrefix("https://").removePrefix("http://").take(42)
                val prefix = if (e.blocked) "[BLOCKED]" else if (e.status <= 0) "-" else "${e.method} ${e.status}"
                "$prefix  $short  ${e.sizeBytes}B  ${e.durationMs}ms"
            }
            netAdapter.submit(if (items.isEmpty()) listOf("(no intercepted requests yet; reload the page to capture)") else items)
        }

        refresh()
        thrNone.setOnClickListener { NetworkLog.throttleMode = NetworkThrottleMode.NONE; refresh() }
        thrSlow.setOnClickListener { NetworkLog.throttleMode = NetworkThrottleMode.SLOW_3G; refresh() }
        thrOff.setOnClickListener { NetworkLog.throttleMode = NetworkThrottleMode.OFFLINE; refresh() }
        copyHar.setOnClickListener {
            val har = NetworkLog.exportHarJson()
            val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Arcturus HAR", har))
            Toast.makeText(requireContext(), R.string.console_network_har_copied, Toast.LENGTH_SHORT).show()
        }
        clearBtn.setOnClickListener {
            NetworkLog.clear()
            refresh()
        }
    }

    private fun showNetworkEntryDialog(entry: NetworkLog.Entry) {
        val headersText = if (entry.requestHeaders.isEmpty()) {
            "-"
        } else {
            entry.requestHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" }
        }
        val details = buildString {
            appendLine("${entry.method} ${entry.url}")
            appendLine("Status: ${if (entry.blocked) "BLOCKED" else entry.status}")
            appendLine("Size: ${entry.sizeBytes} B  Duration: ${entry.durationMs} ms")
            if (entry.mimeType.isNotBlank()) appendLine("MIME: ${entry.mimeType}")
            appendLine()
            append("Headers:\n$headersText")
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.console_network_request_details)
            .setMessage(details)
            .setPositiveButton(R.string.action_ok, null)
            .show()
    }

    private fun wireScripts(v: View) {
        val list = v.findViewById<RecyclerView>(R.id.scripts_list)
        val empty = v.findViewById<TextView>(R.id.scripts_empty)
        if (list.layoutManager == null) {
            list.layoutManager = LinearLayoutManager(requireContext())
            list.adapter = scriptsAdapter
        }
        val url = host()?.currentUrl().orEmpty()
        val scripts = host()?.matchingUserScripts(url).orEmpty()
        displayedScripts = scripts
        empty.visibility = if (scripts.isEmpty()) View.VISIBLE else View.GONE
        scriptsAdapter.submit(
            scripts.map { script ->
                "${script.metadata.name} (v${script.metadata.version}) • ${script.metadata.runAt.name.lowercase()}"
            }
        )
    }

    private fun showScriptActionDialog(script: UserScript) {
        val actions = arrayOf(
            getString(R.string.console_scripts_run_now),
            getString(R.string.action_edit),
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(script.metadata.name)
            .setItems(actions) { _, which ->
                if (which == 0) {
                    host()?.runUserScriptNow(script)
                    Toast.makeText(requireContext(), R.string.console_scripts_ran, Toast.LENGTH_SHORT).show()
                } else {
                    dismiss()
                    host()?.editUserScript(script.id)
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun wireStorage(v: View) {
        val list = v.findViewById<RecyclerView>(R.id.kv_list)
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = kvAdapter

        fun currentWv(): WebView? = host()?.currentWebView()

        fun loadCookies() {
            val url = host()?.currentUrl() ?: currentWv()?.url ?: ""
            if (url.isBlank()) {
                kvAdapter.submit(listOf("(no URL available for cookies)"))
                return
            }
            val cookieStr = android.webkit.CookieManager.getInstance().getCookie(url) ?: ""
            val items = cookieStr.split(";").map { it.trim() }.filter { it.isNotEmpty() }
            kvAdapter.submit(if (items.isEmpty()) listOf("(no cookies for $url)") else items)
        }
        fun loadJsonStorage(kind: String) {
            val wv = currentWv()
            if (wv == null) {
                kvAdapter.submit(listOf("($kind unavailable: no WebView for this tab)"))
                return
            }
            val js = "(function(){try{return JSON.stringify(Object.keys($kind).map(function(k){return k+' = '+$kind.getItem(k);}));}catch(e){return JSON.stringify(['<error: '+e.message+'>']);}})();"
            wv.evaluateJavascript(js) { res ->
                activity?.runOnUiThread {
                    val arrJson = try { org.json.JSONArray("[$res]").optString(0, "[]") } catch (_: Exception) { "[]" }
                    val arr = try { org.json.JSONArray(arrJson) } catch (_: Exception) { org.json.JSONArray() }
                    val items = (0 until arr.length()).map { arr.optString(it) }
                    kvAdapter.submit(if (items.isEmpty()) listOf("(empty)") else items)
                }
            }
        }
        loadCookies()
        v.findViewById<Button>(R.id.store_cookies).setOnClickListener { loadCookies() }
        v.findViewById<Button>(R.id.store_local).setOnClickListener { loadJsonStorage("localStorage") }
        v.findViewById<Button>(R.id.store_session).setOnClickListener { loadJsonStorage("sessionStorage") }
    }

    override fun onDestroy() {
        super.onDestroy()
        disposables.clear()
    }

    private class HighlightRule(val regex: Regex, val color: Int, val group: Int = 0)

    companion object {
        private const val ARG_TAB_ID = "tab_id"
        private const val ARG_INITIAL_TAB = "initial_tab"
        private val CONSOLE_INPUT_RULES = listOf(
            HighlightRule(Regex("\\b(?:function|var|let|const|if|else|return|for|while|true|false|null|undefined)\\b"), 0xFF6750A4.toInt()),
            HighlightRule(Regex("\"[^\"]*\"|'[^']*'"), 0xFF2E7D32.toInt()),
            HighlightRule(Regex("\\b\\d+\\b"), 0xFFE65100.toInt())
        )
        private val HTML_RULES = listOf(
            HighlightRule(Regex("</?[a-zA-Z][a-zA-Z0-9:-]*"), 0xFF4FC3F7.toInt()),
            HighlightRule(Regex("\\s([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*="), 0xFFCE93D8.toInt(), group = 1),
            HighlightRule(Regex("=\\s*(\"[^\"]*\"|'[^']*')"), 0xFFA5D6A7.toInt(), group = 1),
            HighlightRule(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), 0xFF9E9E9E.toInt())
        )
        private val PHP_BLOCK_REGEX = Regex("<\\?(?:php|=)?[\\s\\S]*?\\?>", RegexOption.IGNORE_CASE)
        private val STYLE_BLOCK_REGEX = Regex("<style\\b[^>]*>([\\s\\S]*?)</style>", RegexOption.IGNORE_CASE)
        private val SCRIPT_BLOCK_REGEX = Regex("<script\\b[^>]*>([\\s\\S]*?)</script>", RegexOption.IGNORE_CASE)
        private val CSS_RULES = listOf(
            HighlightRule(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), 0xFF9E9E9E.toInt()), // comments
            HighlightRule(Regex("\"[^\"]*\"|'[^']*'", RegexOption.DOT_MATCHES_ALL), 0xFFA5D6A7.toInt()), // strings
            HighlightRule(Regex("#[0-9a-fA-F]{3,8}\\b", RegexOption.DOT_MATCHES_ALL), 0xFFFFCC80.toInt()), // colors
            HighlightRule(Regex("\\b\\d+(?:\\.\\d+)?(?:px|em|rem|%|vh|vw|s|ms)?\\b", RegexOption.DOT_MATCHES_ALL), 0xFFFFCC80.toInt()), // numbers/units
            HighlightRule(Regex("\\b[a-zA-Z-]+(?=\\s*:)", RegexOption.DOT_MATCHES_ALL), 0xFF80DEEA.toInt()), // properties
            HighlightRule(Regex("[.#]?[a-zA-Z_][\\w-]*(?=\\s*[{,])", RegexOption.DOT_MATCHES_ALL), 0xFFFFF59D.toInt()) // selectors (rough)
        )
        private val JS_RULES = listOf(
            HighlightRule(Regex("//.*", RegexOption.MULTILINE), 0xFF9E9E9E.toInt()), // single-line comments
            HighlightRule(Regex("/\\*[\\s\\S]*?\\*/", RegexOption.MULTILINE), 0xFF9E9E9E.toInt()), // block comments
            HighlightRule(Regex("\"(?:\\\\.|[^\"])*\"|'(?:\\\\.|[^'])*'|`(?:\\\\.|[^`])*`", RegexOption.MULTILINE), 0xFFA5D6A7.toInt()), // strings
            HighlightRule(Regex("\\b(function|var|let|const|if|else|return|for|while|do|switch|case|break|continue|try|catch|finally|throw|new|class|extends|import|export|default|async|await|typeof|instanceof|in|of|true|false|null|undefined|this)\\b", RegexOption.MULTILINE), 0xFFCE93D8.toInt()), // keywords
            HighlightRule(Regex("\\b\\d+(?:\\.\\d+)?\\b", RegexOption.MULTILINE), 0xFFFFCC80.toInt()), // numbers
            HighlightRule(Regex("\\b([a-zA-Z_$][\\w$]*)(?=\\s*\\()", RegexOption.MULTILINE), 0xFF80DEEA.toInt(), group = 1) // function calls
        )
        private val PHP_RULES = listOf(
            HighlightRule(Regex("//.*", RegexOption.MULTILINE), 0xFF9E9E9E.toInt()),
            HighlightRule(Regex("#.*", RegexOption.MULTILINE), 0xFF9E9E9E.toInt()),
            HighlightRule(Regex("/\\*[\\s\\S]*?\\*/", RegexOption.DOT_MATCHES_ALL), 0xFF9E9E9E.toInt()),
            HighlightRule(Regex("\"(?:\\\\.|[^\"])*\"|'(?:\\\\.|[^'])*'", RegexOption.MULTILINE), 0xFFA5D6A7.toInt()),
            HighlightRule(Regex("\\$[a-zA-Z_\\x7f-\\xff][a-zA-Z0-9_\\x7f-\\xff]*", RegexOption.MULTILINE), 0xFFFFCC80.toInt()), // variables
            HighlightRule(Regex("\\b(echo|print|function|return|if|else|elseif|foreach|for|while|switch|case|break|continue|class|public|private|protected|static|new|use|namespace|require|include|require_once|include_once|array|true|false|null)\\b", RegexOption.IGNORE_CASE), 0xFFCE93D8.toInt())
        )
        fun newInstance(tabId: Int, initialTab: Int = 0) = ConsolePlusBottomSheet().apply {
            arguments = Bundle().apply {
                putInt(ARG_TAB_ID, tabId)
                putInt(ARG_INITIAL_TAB, initialTab)
            }
        }
    }
}

class SimpleTextAdapter(
    private val onItemClick: ((Int) -> Unit)? = null,
) : androidx.recyclerview.widget.ListAdapter<String, SimpleTextAdapter.VH>(STRING_DIFF) {
    fun submit(list: List<String>) = submitList(list.toList())
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val tv = android.widget.TextView(parent.context).apply {
            setPadding(8, 6, 8, 6); textSize = 12f; typeface = android.graphics.Typeface.MONOSPACE
            if (onItemClick != null) {
                isClickable = true
                isFocusable = true
            }
            // Ensure good contrast in dark-themed sheets
            val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
            if (night) {
                setTextColor(0xFFECECEC.toInt())
            } else {
                val typedValue = android.util.TypedValue()
                val theme = context.theme
                val resolved = theme.resolveAttribute(com.google.android.material.R.attr.colorOnSurface, typedValue, true)
                    || theme.resolveAttribute(android.R.attr.textColorPrimary, typedValue, true)
                setTextColor(if (resolved) typedValue.data else 0xFF1C1B1F.toInt())
            }
        }
        return VH(tv).apply {
            if (onItemClick != null) {
                tv.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) onItemClick.invoke(pos)
                }
            }
        }
    }
    override fun onBindViewHolder(holder: VH, position: Int) { (holder.itemView as android.widget.TextView).text = getItem(position) }
    class VH(v: View) : RecyclerView.ViewHolder(v)

    private companion object {
        val STRING_DIFF = object : androidx.recyclerview.widget.DiffUtil.ItemCallback<String>() {
            override fun areItemsTheSame(oldItem: String, newItem: String): Boolean = oldItem == newItem
            override fun areContentsTheSame(oldItem: String, newItem: String): Boolean = oldItem == newItem
        }
    }
}
