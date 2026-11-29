package com.arcturus.browser.audio

import java.util.Locale

/**
 * Generates self-contained WebView JavaScript for per-tab mute, playback rate, and play/pause.
 */
object MediaHubScripts {

    val SUPPORTED_PLAYBACK_RATES: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f)

    fun clampPlaybackRate(rate: Float): Float = rate.coerceIn(0.5f, 2.5f)

    fun applyTabMediaStateJs(muted: Boolean, playbackRate: Float): String {
        val clamped = clampPlaybackRate(playbackRate)
        val rateLiteral = String.format(Locale.US, "%.2f", clamped)
        return """
            (() => {
              window.__arcturusMediaState = { muted: $muted, rate: $rateLiteral };
              const applyAll = () => {
                const st = window.__arcturusMediaState;
                document.querySelectorAll('audio,video').forEach((el) => {
                  try {
                    el.muted = st.muted;
                    if (Math.abs(el.playbackRate - st.rate) > 0.01) el.playbackRate = st.rate;
                  } catch (_) {}
                });
              };
              applyAll();
              if (!window.__arcturusMediaObserver && document.documentElement) {
                window.__arcturusMediaObserver = new MutationObserver(applyAll);
                window.__arcturusMediaObserver.observe(document.documentElement, { childList: true, subtree: true });
              }
            })();
        """.trimIndent()
    }

    fun togglePlayPauseJs(): String = """
        (() => {
          document.querySelectorAll('audio,video').forEach((el) => {
            try { if (el.paused) el.play(); else el.pause(); } catch (_) {}
          });
        })();
    """.trimIndent()
}
