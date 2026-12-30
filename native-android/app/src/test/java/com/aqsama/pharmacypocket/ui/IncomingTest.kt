package com.aqsama.pharmacypocket.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IncomingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun send(type: String, stream: String? = null, text: String? = null) = Incoming.from(Intent(Intent.ACTION_SEND).setType(type).apply {
        stream?.let { putExtra(Intent.EXTRA_STREAM, Uri.parse(it)) }; text?.let { putExtra(Intent.EXTRA_TEXT, it) }
    }, context)

    @Test fun aListArrivesAsTextOrAsAFile() {
        assertEquals(Incoming.Text("#pocket"), send("text/plain", text = "#pocket"))
        val file = "content://chat.example/list.txt"
        assertEquals(Incoming.TextFile(Uri.parse(file)), send("text/plain", file))
        val own = "content://${context.packageName}.files/shared/list.txt"
        assertEquals("A list this app shared can come back to it", Incoming.TextFile(Uri.parse(own)), send("text/plain", own))
    }

    @Test fun ourOwnFilesAreNotReadBackAsPhotos() {
        assertNull(send("image/jpeg", "content://${context.packageName}.files/purchases/a/1.jpg"))
        assertNull(send("text/plain", "content://${context.packageName}.files/purchases/a/1.jpg"))
        assertNull(send("image/jpeg", "file:///data/secret.jpg"))
    }
}
