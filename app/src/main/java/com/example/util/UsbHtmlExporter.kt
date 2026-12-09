package com.example.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.KlicLinkContainer
import java.io.File

object UsbHtmlExporter {

    private const val ASSET_NAME = "kliclink_usb.html"

    fun shareUsbHtmlViaEmail(context: Context): Result<Unit> = runCatching {
        val str = KlicLinkContainer.currentStrings()
        val shareDir = File(context.cacheDir, "share").apply { mkdirs() }
        val outFile = File(shareDir, ASSET_NAME)

        context.assets.open(ASSET_NAME).use { input ->
            outFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }

        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, outFile)

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/html"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, str.usbHtmlEmailSubject)
            putExtra(Intent.EXTRA_TEXT, str.usbHtmlEmailBody)
            clipData = ClipData.newUri(context.contentResolver, ASSET_NAME, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(sendIntent, str.sendUsbHtmlEmail).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }

    fun shareFirmwareFile(
        context: Context,
        filename: String,
        content: String
    ): Result<Unit> = runCatching {
        val shareDir = File(context.cacheDir, "share").apply { mkdirs() }
        val safeName = filename.substringAfterLast('/').ifBlank { "esp32_c3_kliclink.ino" }
        val outFile = File(shareDir, safeName)
        outFile.writeText(content, Charsets.UTF_8)

        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, outFile)

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, safeName)
            putExtra(Intent.EXTRA_TEXT, safeName)
            clipData = ClipData.newUri(context.contentResolver, safeName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(sendIntent, safeName).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }
}
