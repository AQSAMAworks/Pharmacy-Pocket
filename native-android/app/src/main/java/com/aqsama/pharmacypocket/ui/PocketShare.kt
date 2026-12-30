package com.aqsama.pharmacypocket.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import com.aqsama.pharmacypocket.data.PharmacyDefaults
import com.aqsama.pharmacypocket.data.PocketText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/** What another app handed over: photos of invoices, or text that may hold a list. */
sealed interface Incoming {
    data class Photos(val uris: List<Uri>) : Incoming
    data class Text(val value: String) : Incoming
    data class TextFile(val uri: Uri) : Incoming

    companion object {
        fun from(intent: Intent?, context: Context): Incoming? {
            if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
            val streams = when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else -> return null
            }.filter { it.scheme == "content" && (it.authority != "${context.packageName}.files" || intent.type?.startsWith("text/") == true && it.pathSegments.firstOrNull() == "shared") } // Of our own files, only a list just shared.
            if (streams.isNotEmpty() && intent.type?.startsWith("image/") == true) return Photos(streams)
            intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { return Text(it) }
            // A long list is shared as a file.
            return streams.firstOrNull()?.takeIf { intent.type?.startsWith("text/") == true }?.let(::TextFile)
        }
    }
}

internal object PocketShare {
    private fun authority(context: Context) = "${context.packageName}.files"
    fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, authority(context), file)

    private fun sharedFolder(context: Context) = File(context.cacheDir, "shared").apply { mkdirs() }

    /** A place the camera app may write one picture to. */
    fun cameraFile(context: Context): File = File(sharedFolder(context), "camera-${System.currentTimeMillis()}.jpg")

    fun copy(context: Context, label: String, text: String) =
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))

    /** Reading shows Android's own notice, so call it only when the person asked to paste. */
    fun clipboardText(context: Context): String? = runCatching {
        context.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** Knows that text is waiting without reading it. */
    fun clipboardHasText(context: Context): Boolean = runCatching {
        context.getSystemService(ClipboardManager::class.java).primaryClipDescription?.let { it.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || it.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) } == true
    }.getOrDefault(false)

    private fun start(context: Context, intent: Intent, title: String) {
        val chooser = Intent.createChooser(intent, title)
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    /** Short lists travel as text, ready to read in any chat. Long ones would be cut there, so they go as a file. */
    suspend fun text(context: Context, title: String, text: String) {
        if (text.toByteArray().size <= 90_000) return start(context, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, text), "Share $title")
        file(context, title, "txt", "text/plain", text)
    }

    suspend fun file(context: Context, title: String, extension: String, mime: String, text: String) {
        val file = withContext(Dispatchers.IO) {
            val folder = sharedFolder(context)
            folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000L }?.forEach { it.delete() }
            File(folder, "${fileName(title)}.$extension").apply { writeText(text) }
        }
        val uri = uri(context, file)
        start(context, Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(title, uri) }, "Share $title")
    }

    /** The photos and what to do with them. Some apps drop the text when pictures come along, so it is on the clipboard too. */
    fun toAgent(context: Context, photos: List<File>) {
        copy(context, "Pharmacy Pocket instructions", PocketText.agentPrompt)
        val uris = photos.map { uri(context, it) }
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        start(context, intent.setType("image/jpeg").putExtra(Intent.EXTRA_TEXT, PocketText.agentPrompt).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newRawUri("Invoices", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } } }, "Send to your agent")
    }

    fun readable(input: InputStream): String = input.use { stream ->
        val limit = minOf(PocketText.maxCharacters * 2, PharmacyDefaults.maxBackupBytes)
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            bytes.write(buffer, 0, count)
            require(bytes.size() <= limit) { "This file is too large." }
        }
        bytes.toString(Charsets.UTF_8.name())
    }

    private fun fileName(title: String) = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().take(60).ifEmpty { "Pharmacy Pocket" }
}
