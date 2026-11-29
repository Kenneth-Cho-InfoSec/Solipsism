package com.arcturus.browser.userscript

import com.arcturus.browser.R

data class StudioScriptTemplate(
    val id: String,
    val titleRes: Int,
    val summaryRes: Int,
    val namespace: String,
    val source: String,
)

/**
 * Curated built-in Tampermonkey-compatible scripts and Console+ promotion helpers
 * for UserScript Studio.
 */
object UserScriptStudioCatalog {

    val TEMPLATES: List<StudioScriptTemplate> = listOf(
        StudioScriptTemplate(
            id = "amp_tracking_cleaner",
            titleRes = R.string.studio_mod_amp_title,
            summaryRes = R.string.studio_mod_amp_summary,
            namespace = "https://arcturus.browser/studio/amp-tracking-cleaner",
            source = """
                // ==UserScript==
                // @name         Clean AMP & Tracking Links
                // @namespace    https://arcturus.browser/studio/amp-tracking-cleaner
                // @version      1.0
                // @description  Strips common tracking parameters from links on the page.
                // @match        *://*/*
                // @run-at       document-idle
                // @grant        none
                // ==/UserScript==
                (() => {
                  const params = ['utm_source','utm_medium','utm_campaign','utm_term','utm_content','fbclid','gclid','igshid','mc_cid','mc_eid'];
                  document.querySelectorAll('a[href]').forEach((a) => {
                    try {
                      const u = new URL(a.href);
                      let changed = false;
                      params.forEach((p) => { if (u.searchParams.has(p)) { u.searchParams.delete(p); changed = true; } });
                      if (changed) a.href = u.toString();
                    } catch (_) {}
                  });
                })();
            """.trimIndent(),
        ),
        StudioScriptTemplate(
            id = "unlock_copy_context",
            titleRes = R.string.studio_mod_copy_title,
            summaryRes = R.string.studio_mod_copy_summary,
            namespace = "https://arcturus.browser/studio/unlock-copy-context",
            source = """
                // ==UserScript==
                // @name         Unlock Copy & Right-Click
                // @namespace    https://arcturus.browser/studio/unlock-copy-context
                // @version      1.0
                // @description  Restores text selection, copy, and context menu on restrictive sites.
                // @match        *://*/*
                // @run-at       document-idle
                // @grant        none
                // ==/UserScript==
                (() => {
                  const s = document.createElement('style');
                  s.textContent = '* { user-select: text !important; -webkit-user-select: text !important; }';
                  document.head.appendChild(s);
                  ['copy','cut','paste','contextmenu','selectstart'].forEach((ev) => {
                    document.addEventListener(ev, (e) => e.stopPropagation(), true);
                  });
                })();
            """.trimIndent(),
        ),
        StudioScriptTemplate(
            id = "video_speed_overlay",
            titleRes = R.string.studio_mod_speed_title,
            summaryRes = R.string.studio_mod_speed_summary,
            namespace = "https://arcturus.browser/studio/video-speed-overlay",
            source = """
                // ==UserScript==
                // @name         Universal Video Speed Controls
                // @namespace    https://arcturus.browser/studio/video-speed-overlay
                // @version      1.0
                // @description  Adds a compact floating speed cycler when HTML5 video is present.
                // @match        *://*/*
                // @run-at       document-idle
                // @grant        none
                // ==/UserScript==
                (() => {
                  const videos = document.querySelectorAll('video');
                  if (!videos.length || document.getElementById('__arcturus_speed_btn')) return;
                  const rates = [1, 1.25, 1.5, 2, 0.75];
                  let idx = 0;
                  const btn = document.createElement('button');
                  btn.id = '__arcturus_speed_btn';
                  btn.textContent = '1x';
                  Object.assign(btn.style, {
                    position: 'fixed', right: '12px', bottom: '84px', zIndex: '2147483647',
                    padding: '6px 10px', borderRadius: '16px', border: '1px solid rgba(255,255,255,0.3)',
                    background: 'rgba(0,0,0,0.72)', color: '#fff', fontSize: '12px', fontWeight: 'bold'
                  });
                  btn.onclick = () => {
                    idx = (idx + 1) % rates.length;
                    const r = rates[idx];
                    document.querySelectorAll('video').forEach((v) => { v.playbackRate = r; });
                    btn.textContent = r + 'x';
                  };
                  document.body.appendChild(btn);
                })();
            """.trimIndent(),
        ),
        StudioScriptTemplate(
            id = "cookie_banner_hider",
            titleRes = R.string.studio_mod_cookie_title,
            summaryRes = R.string.studio_mod_cookie_summary,
            namespace = "https://arcturus.browser/studio/cookie-banner-hider",
            source = """
                // ==UserScript==
                // @name         Auto-Hide Cookie & Annoyance Banners
                // @namespace    https://arcturus.browser/studio/cookie-banner-hider
                // @version      1.0
                // @description  Hides common cookie consent and overlay banners.
                // @match        *://*/*
                // @run-at       document-idle
                // @grant        none
                // ==/UserScript==
                (() => {
                  const s = document.createElement('style');
                  s.textContent = '[id*="cookie" i][class*="banner" i], [class*="cookie-consent" i], [id*="onetrust" i], #CybotCookiebotDialog { display: none !important; }';
                  document.head.appendChild(s);
                })();
            """.trimIndent(),
        ),
        StudioScriptTemplate(
            id = "force_dark_web",
            titleRes = R.string.studio_mod_dark_title,
            summaryRes = R.string.studio_mod_dark_summary,
            namespace = "https://arcturus.browser/studio/force-dark-web",
            source = """
                // ==UserScript==
                // @name         Force Clean Dark Web CSS
                // @namespace    https://arcturus.browser/studio/force-dark-web
                // @version      1.0
                // @description  Applies a lightweight dark palette to bright pages.
                // @match        *://*/*
                // @run-at       document-end
                // @grant        none
                // ==/UserScript==
                (() => {
                  const s = document.createElement('style');
                  s.textContent = 'html { filter: invert(0.9) hue-rotate(180deg); background: #111 !important; } img, video, picture, canvas { filter: invert(1) hue-rotate(180deg); }';
                  document.head.appendChild(s);
                })();
            """.trimIndent(),
        ),
    )

    fun findInstalled(template: StudioScriptTemplate, installed: List<UserScript>): UserScript? =
        installed.firstOrNull { it.metadata.namespace == template.namespace }

    fun buildPromotedScript(
        name: String,
        host: String,
        jsBody: String,
        description: String = "Promoted from Console+",
    ): String {
        val cleanHost = host.trim().ifBlank { "*" }
        val matchPattern = if (cleanHost == "*") "*://*/*" else "*://$cleanHost/*"
        return """
            // ==UserScript==
            // @name         ${name.trim().ifBlank { "Console+ Mod" }}
            // @namespace    https://arcturus.browser/studio/promoted
            // @version      1.0
            // @description  $description
            // @match        $matchPattern
            // @run-at       document-idle
            // @grant        none
            // ==/UserScript==
            $jsBody
        """.trimIndent()
    }

    fun buildCssModScript(
        name: String,
        host: String,
        selector: String,
        cssBody: String,
    ): String {
        val rule = "$selector { $cssBody }"
        val escaped = rule.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ")
        val js = """
            (() => {
              const s = document.createElement('style');
              s.textContent = '$escaped';
              document.head.appendChild(s);
            })();
        """.trimIndent()
        return buildPromotedScript(
            name = name,
            host = host,
            jsBody = js,
            description = "CSS mod for $selector",
        )
    }
}
