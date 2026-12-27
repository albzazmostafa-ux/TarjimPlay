package tarjimplay.app

import android.content.ContentValues
import android.graphics.Bitmap
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves diagnostic text as a .txt file in the device's Downloads folder. */
object LogExporter {

    /**
     * Writes [text] to a new TarjimPlay-log-<time>.txt in Downloads and returns where it went.
     * On Android 10+ (this TV runs Android 12) this uses MediaStore, which needs no storage
     * permission for files the app itself creates. Older versions fall back to the app's own
     * Downloads folder, which also needs no permission.
     */
    fun saveToDownloads(context: Context, text: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val name = "TarjimPlay-log-$stamp.txt"
        val bytes = text.toByteArray(Charsets.UTF_8)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("could not create the file in Downloads")
            try {
                val out = resolver.openOutputStream(uri)
                    ?: throw IOException("could not open the new file for writing")
                out.use { it.write(bytes) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                resolver.delete(uri, null, null)
                throw e
            }
            return "Download/$name"
        }

        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("no external storage available")
        val file = File(dir, name)
        file.writeBytes(bytes)
        return file.absolutePath
    }

    /** Saves one captured frame as a PNG in Downloads, so it can be opened and inspected. */
    fun saveBitmapToDownloads(context: Context, bitmap: Bitmap): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val name = "TarjimPlay-frame-$stamp.png"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "image/png")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("could not create the frame file")
            try {
                val out = resolver.openOutputStream(uri)
                    ?: throw IOException("could not open the frame file for writing")
                out.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                resolver.delete(uri, null, null)
                throw e
            }
            return "Download/$name"
        }
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("no external storage available")
        val file = File(dir, name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file.absolutePath
    }
}
