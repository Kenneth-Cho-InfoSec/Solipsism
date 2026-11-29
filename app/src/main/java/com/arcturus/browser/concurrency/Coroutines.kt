package com.arcturus.browser.concurrency

import kotlinx.coroutines.CoroutineDispatcher

/**
 * Common dispatchers used throughout the app.
 *
 * @property main The main thread dispatcher.
 * @property io The disk thread dispatcher.
 * @property default The default dispatcher.
 */
class CoroutineDispatchers(
    val main: CoroutineDispatcher,
    val io: CoroutineDispatcher,
    val default: CoroutineDispatcher
)
