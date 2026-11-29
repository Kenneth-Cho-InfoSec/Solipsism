package com.arcturus.browser.reader

import android.app.Application
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OfflineArchiveStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `saves lists reads and deletes offline articles`() {
        val app = mock(Application::class.java)
        `when`(app.filesDir).thenReturn(tempFolder.root)
        val store = OfflineArchiveStore(app)

        val saved = store.save("Test Article", "https://example.com/1", "<html><body>Hi</body></html>")
        assertThat(store.list()).hasSize(1)
        assertThat(store.readHtml(saved.id)).contains("Hi")

        // Saving the same URL deduplicates previous copy
        val updated = store.save("Updated Article", "https://example.com/1", "<html><body>Updated</body></html>")
        assertThat(store.list()).hasSize(1)
        assertThat(store.readHtml(updated.id)).contains("Updated")

        assertThat(store.delete(updated.id)).isTrue()
        assertThat(store.list()).isEmpty()
    }
}
