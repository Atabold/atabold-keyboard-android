package org.futo.inputmethod.latin.kbfr

import android.content.ContextWrapper
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.updates.checkForUpdate
import org.futo.inputmethod.updates.scheduleUpdateCheckingJob
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateCheckingTest {
    @Test
    fun keyboardStartupSkipsTheJobScheduler() {
        val context = object : ContextWrapper(null) {
            override fun getSystemService(name: String): Any? =
                throw AssertionError("Unexpected service lookup: $name")
        }

        scheduleUpdateCheckingJob(context)
    }

    @Test
    fun updateCheckReturnsNoCandidate() {
        assertNull(runBlocking { checkForUpdate() })
    }
}
