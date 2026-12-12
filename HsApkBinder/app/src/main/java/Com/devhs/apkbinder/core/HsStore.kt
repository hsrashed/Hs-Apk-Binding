package Com.devhs.apkbinder.core

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.InputStream

object HsStore {

    const val FOLDER = "Hs Apk Binder"

    fun save(context: Context, name: String, open: () -> InputStream?): String? {
        if (Build.VERSION.SDK_INT >= 29) {
            val hit = viaMedia(context, name, open)
            if (hit != null) return hit
        }
        val legacy = viaFile(name, open)
        if (legacy != null) return legacy
        return viaAppDir(context, name, open)
    }

    private fun viaMedia(context: Context, name: String, open: () -> InputStream?): String? = try {
        val resolver = context.contentResolver
        val values = ContentValues()
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        values.put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
        values.put(
            MediaStore.MediaColumns.RELATIVE_PATH,
            Environment.DIRECTORY_DOWNLOAD + "/" + FOLDER
        )
        values.put(MediaStore.MediaColumns.IS_PENDING, 1)

        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        if (uri == null) null else {
            val input = open()
            if (input == null) {
                resolver.delete(uri, null, null)
                null
            } else {
                input.use { i ->
                    resolver.openOutputStream(uri)?.use { o -> i.copyTo(o) }
                }
                val done = ContentValues()
                done.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, done, null, null)
                "/storage/emulated/0/" + Environment.DIRECTORY_DOWNLOAD + "/" + FOLDER + "/" + name
            }
        }
    } catch (t: Throwable) {
        null
    }

    @Suppress("DEPRECATION")
    private fun viaFile(name: String, open: () -> InputStream?): String? = try {
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOAD)
        val dir = File(base, FOLDER)
        if (!dir.exists()) dir.mkdirs()
        val out = File(dir, name)
        val input = open()
        if (input == null) null else {
            input.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            out.absolutePath
        }
    } catch (t: Throwable) {
        null
    }

    private fun viaAppDir(context: Context, name: String, open: () -> InputStream?): String? = try {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(base, FOLDER)
        if (!dir.exists()) dir.mkdirs()
        val out = File(dir, name)
        val input = open()
        if (input == null) null else {
            input.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            out.absolutePath
        }
    } catch (t: Throwable) {
        null
    }
}
