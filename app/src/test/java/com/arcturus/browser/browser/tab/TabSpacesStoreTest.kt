package com.arcturus.browser.browser.tab

import android.content.SharedPreferences
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.nullable
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TabSpacesStoreTest {

    private val map = linkedMapOf<String, String?>()
    private lateinit var store: TabSpacesStore

    @Before
    fun setUp() {
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.putString(anyString(), anyString())).thenAnswer { inv ->
            map[inv.getArgument(0)] = inv.getArgument(1)
            editor
        }
        `when`(prefs.getString(anyString(), nullable(String::class.java))).thenAnswer { inv ->
            map[inv.getArgument(0)] ?: inv.getArgument(1)
        }
        store = TabSpacesStore(prefs)
    }

    @Test
    fun `creates renames isolates and deletes spaces safely`() {
        val work = store.createSpace("Work", isVault = false)
        val vault = store.createSpace("Vault", isVault = true)
        assertThat(vault.isVault).isTrue()

        store.assignTab(1, TabSpacesStore.DEFAULT_SPACE_ID)
        store.assignTab(2, work.id)
        store.assignTab(3, work.id)

        val tab1 = mock(TabModel::class.java).also { `when`(it.id).thenReturn(1) }
        val tab2 = mock(TabModel::class.java).also { `when`(it.id).thenReturn(2) }
        val tab3 = mock(TabModel::class.java).also { `when`(it.id).thenReturn(3) }

        assertThat(store.tabsInSpace(listOf(tab1, tab2, tab3), work.id).map { it.id })
            .containsExactly(2, 3)

        assertThat(store.renameSpace(work.id, "Research")).isTrue()
        assertThat(store.spaces().first { it.id == work.id }.name).isEqualTo("Research")

        assertThat(store.updateSpaceStyle(work.id, com.arcturus.browser.AccentPalette.PURPLE, "🔬")).isTrue()
        val styled = store.spaces().first { it.id == work.id }
        assertThat(styled.accent).isEqualTo(com.arcturus.browser.AccentPalette.PURPLE)
        assertThat(styled.icon).isEqualTo("🔬")

        store.setActiveSpace(work.id)
        assertThat(store.activeSpaceId()).isEqualTo(work.id)

        assertThat(store.deleteSpace(work.id)).isTrue()
        assertThat(store.activeSpaceId()).isEqualTo(TabSpacesStore.DEFAULT_SPACE_ID)
        assertThat(store.spaceForTab(2)).isEqualTo(TabSpacesStore.DEFAULT_SPACE_ID)
    }
}
