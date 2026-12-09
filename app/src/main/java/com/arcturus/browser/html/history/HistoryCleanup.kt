package com.arcturus.browser.html.history

import com.arcturus.browser.migration.Cleanup
import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

class HistoryCleanup @Inject constructor(
    private val application: Application
) : Cleanup.Action {
    override val versionCode: Int = 101

    override suspend fun execute() {
        withContext(Dispatchers.IO) {
            File(application.filesDir, "generated-html").listFiles()
                ?.filter { it.endsWith(HistoryPageFactory.FILENAME) }
                ?.forEach(File::delete)
        }
    }
}
