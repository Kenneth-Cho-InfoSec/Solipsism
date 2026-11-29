package com.arcturus.browser.adblock.custom

import android.app.Activity
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.arcturus.browser.extensions.setViewWithDialogMargins
import com.arcturus.browser.R
import com.arcturus.browser.extensions.toast
import com.arcturus.browser.haptics.HapticFeedbackController
import java.net.URI
import javax.inject.Inject

class ElementPickerController @Inject constructor(
    private val activity: Activity,
    private val repository: CustomFilterRepository,
    private val hapticFeedback: HapticFeedbackController
) {
    data class InspectedElement(
        val selector: String,
        val tag: String,
        val outerHtml: String,
        val computedCss: String,
    )

    private var webView: WebView? = null
    private var pageUrl = ""
    private var active = false
    private var inspectorCallback: ((InspectedElement) -> Unit)? = null
    private var watchpinCallback: ((String, String) -> Unit)? = null
    private val pickerBridge = PickerBridge()

    fun attach(view: WebView) {
        if (view.getTag(BRIDGE_TAG) == true) return
        view.addJavascriptInterface(pickerBridge, BRIDGE_NAME)
        view.setTag(BRIDGE_TAG, true)
    }

    fun start(view: WebView, url: String) {
        stop()
        attach(view)
        webView = view
        pageUrl = url
        inspectorCallback = null
        active = true
        view.evaluateJavascript(PICKER_SCRIPT, null)
    }

    fun startForInspector(view: WebView, url: String, onPicked: (InspectedElement) -> Unit) {
        stop()
        attach(view)
        webView = view
        pageUrl = url
        inspectorCallback = onPicked
        active = true
        view.evaluateJavascript(PICKER_SCRIPT, null)
    }

    fun startForWatchpin(view: WebView, url: String, onPicked: (selector: String, sampleText: String) -> Unit) {
        stop()
        attach(view)
        webView = view
        pageUrl = url
        watchpinCallback = onPicked
        active = true
        view.evaluateJavascript(PICKER_SCRIPT, null)
    }

    fun stop() {
        webView?.let { view ->
            view.evaluateJavascript("window.__arcturusStopPicker && window.__arcturusStopPicker();", null)
            view.removeJavascriptInterface(BRIDGE_NAME)
            view.setTag(BRIDGE_TAG, null)
        }
        active = false
        inspectorCallback = null
        watchpinCallback = null
        webView = null
    }

    private fun confirm(selector: String) {
        val host = runCatching { URI(pageUrl).host }.getOrNull().orEmpty()
        if (host.isBlank()) return stop()
        val input = android.widget.EditText(activity).apply { setText(selector); setSingleLine(true); selectAll() }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.block_element)
            .setMessage(activity.getString(R.string.block_element_host, host))
            .setViewWithDialogMargins(input)
            .setNegativeButton(R.string.action_cancel) { _, _ -> stop() }
            .setPositiveButton(R.string.action_ok) { _, _ ->
                runCatching { repository.add("$host##${input.text.toString().trim()}", CustomFilterSource.PICKER) }
                    .onSuccess {
                        hapticFeedback.success(HapticFeedbackController.Category.ADBLOCK)
                        val target = webView
                        stop()
                        activity.toast(R.string.block_element_saved)
                        target?.reload()
                    }
                    .onFailure {
                        android.widget.Toast.makeText(
                            activity,
                            it.message ?: activity.getString(R.string.custom_filters_invalid, 1),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                        stop()
                    }
            }
            .setOnCancelListener { stop() }
            .show()
    }

    private inner class PickerBridge {
        @JavascriptInterface fun selected(selector: String, payloadJson: String?) {
            if (!active) return
            activity.runOnUiThread {
                val wpCallback = watchpinCallback
                if (wpCallback != null && payloadJson != null) {
                    val obj = runCatching { org.json.JSONObject(payloadJson) }.getOrNull()
                    val sel = obj?.optString("selector").takeUnless { it.isNullOrBlank() } ?: selector
                    val txt = obj?.optString("innerText").orEmpty().trim()
                    stop()
                    wpCallback(sel, txt)
                    return@runOnUiThread
                }
                val callback = inspectorCallback
                if (callback != null && payloadJson != null) {
                    val obj = runCatching { org.json.JSONObject(payloadJson) }.getOrNull()
                    val element = InspectedElement(
                        selector = obj?.optString("selector").takeUnless { it.isNullOrBlank() } ?: selector,
                        tag = obj?.optString("tag").orEmpty(),
                        outerHtml = obj?.optString("outerHtml").orEmpty(),
                        computedCss = obj?.optString("computedCss").orEmpty(),
                    )
                    stop()
                    callback(element)
                } else {
                    confirm(selector)
                }
            }
        }
    }

    private companion object {
        const val BRIDGE_NAME = "ArcturusElementPicker"
        const val BRIDGE_TAG = 0x534f4c50
        const val PICKER_SCRIPT = """
            (function(){
              'use strict'; if(window.__arcturusPickerActive)return; window.__arcturusPickerActive=true;
              var hovered=null, box=document.createElement('div'); box.id='__arcturus_picker_overlay';
              box.style.cssText='position:fixed;z-index:2147483646;pointer-events:none;border:3px solid #ffb300;background:rgba(255,179,0,.16);display:none;box-sizing:border-box;';
              document.documentElement.appendChild(box);
              function selector(node){
                if(!node||node===document.body||node===document.documentElement)return null;
                if(node.id&&/^[A-Za-z][A-Za-z0-9_-]{0,80}$/.test(node.id))return '#'+CSS.escape(node.id);
                var attrs=['data-testid','data-ad','aria-label','role'];
                for(var i=0;i<attrs.length;i++){var v=node.getAttribute&&node.getAttribute(attrs[i]);if(v&&v.length<80){var a=node.tagName.toLowerCase()+'['+attrs[i]+'="'+CSS.escape(v)+'"]';try{if(document.querySelectorAll(a).length===1)return a;}catch(e){}}}
                var classes=node.classList?Array.prototype.filter.call(node.classList,function(c){return /^[A-Za-z_-][A-Za-z0-9_-]{0,40}$/.test(c)&&!/[0-9a-f]{8,}/i.test(c);}).slice(0,3):[];
                if(classes.length){var c=node.tagName.toLowerCase()+'.'+classes.map(CSS.escape).join('.');try{if(document.querySelectorAll(c).length===1)return c;}catch(e){}}
                var parts=[],cur=node;while(cur&&cur.nodeType===1&&cur!==document.body&&parts.length<5){var p=cur.tagName.toLowerCase(),s=cur.parentElement?Array.prototype.filter.call(cur.parentElement.children,function(x){return x.tagName===cur.tagName;}):[];if(s.length>1)p+=':nth-of-type('+(s.indexOf(cur)+1)+')';parts.unshift(p);cur=cur.parentElement;}return parts.join(' > ');
              }
              function inspectPayload(node, s){
                try {
                  var cs = window.getComputedStyle ? getComputedStyle(node) : null;
                  var props = ['display','position','width','height','color','background-color','font-size','margin','padding','z-index'];
                  var cssText = cs ? props.map(function(p){ return p+': '+cs.getPropertyValue(p); }).join('; ') : '';
                  var html = (node.outerHTML || '').slice(0, 1200);
                  var txt = (node.innerText || node.textContent || '').replace(/\\s+/g, ' ').trim().slice(0, 240);
                  return JSON.stringify({ selector: s, tag: node.tagName.toLowerCase(), outerHtml: html, computedCss: cssText, innerText: txt });
                } catch(e) { return JSON.stringify({ selector: s }); }
              }
              function move(e){var n=document.elementFromPoint(e.clientX,e.clientY);if(n===box)return;hovered=n;if(!n){box.style.display='none';return;}var r=n.getBoundingClientRect();box.style.display='block';box.style.left=r.left+'px';box.style.top=r.top+'px';box.style.width=r.width+'px';box.style.height=r.height+'px';}
              function choose(e){e.preventDefault();e.stopPropagation();var s=selector(hovered);if(s)window.ArcturusElementPicker.selected(s, inspectPayload(hovered, s));}
              document.addEventListener('mousemove',move,true);document.addEventListener('touchmove',function(e){if(e.touches[0])move(e.touches[0]);},true);document.addEventListener('click',choose,true);
              window.__arcturusStopPicker=function(){document.removeEventListener('mousemove',move,true);document.removeEventListener('click',choose,true);box.remove();window.__arcturusPickerActive=false;};
            })();
        """
    }
}
