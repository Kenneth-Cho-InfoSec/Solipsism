package com.arcturus.browser.reader

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PageNotesStoreTest {

    @Test
    fun `add filter exportMarkdown and delete work cleanly`() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("notes-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = PageNotesStore(prefs)

        val clip = store.add("https://example.com#top", "Example", "documentation examples", "Important quote")
        assertEquals(1, store.forUrl("https://example.com").size)
        val md = store.exportMarkdown()
        assertTrue(md.contains("## Example"))
        assertTrue(md.contains("> documentation examples"))

        val js = PageNotesStore.buildHighlightJs(listOf(clip))
        assertTrue(js.contains("documentation examples"))

        store.delete(clip.id)
        assertTrue(store.all().isEmpty())
    }
}
