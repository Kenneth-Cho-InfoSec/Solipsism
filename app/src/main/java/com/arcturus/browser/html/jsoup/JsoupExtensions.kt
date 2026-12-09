@file:Suppress("NOTHING_TO_INLINE")

package com.arcturus.browser.html.jsoup

import org.jsoup.Jsoup
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements

inline fun parse(string: String): Document = Jsoup.parse(string)

infix fun Document.andBuild(build: Document.() -> Unit): String {
    build()
    return outerHtml()
}

inline fun Document.title(provide: () -> String) {
    this.title(provide())
}

inline fun Elements.only(): Element = first()!!

inline fun Document.style(mutate: (String) -> String) {
    head().getElementsByTag("style").only().apply {
        childNodes().filterIsInstance<DataNode>().first().apply {
            wholeData = mutate(wholeData)
        }
    }
}

inline fun Document.body(build: Element.() -> Unit) {
    build(body())
}

inline fun Element.tag(tag: String, build: Element.() -> Unit): Element {
    return getElementsByTag(tag).only().also(build)
}

inline fun Element.clone(edit: Element.() -> Unit): Element {
    return clone().also(edit)
}

inline fun Element.id(string: String, build: Element.() -> Unit): Element {
    return getElementById(string)!!.also(build)
}

inline fun Element.findId(string: String): Element {
    return getElementById(string)!!
}

inline fun Element.removeElement(): Element {
    return also(Element::remove)
}

/** ARGB color -> CSS hex without '#', alpha last (e.g. ff000080 for translucent red). padded so short hex values stay 8 digits. */
fun Int.toCssColor(): String {
    val string = Integer.toHexString(this).padStart(8, '0')

    return string.substring(2) + string.substring(0, 2)
}
