package com.arcturus.browser.database.vault

data class VaultEntry(
    val id: Long,
    val url: String,
    val title: String,
    val savedAt: Long
)
