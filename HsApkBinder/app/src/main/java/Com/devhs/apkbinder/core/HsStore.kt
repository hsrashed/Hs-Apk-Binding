package Com.devhs.apkbinder.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Bound APK সেভ করার জায়গা — কোনো ফোল্ডার পিকার ছাড়া।
 *
 * চেইন: MediaStore (API 29+)  ->  পাবলিক Download ফোল্ডার (API < 29)
 *       ->  অ্যাপের নিজের এক্সটার্নাল ফোল্ডার (সব ফেল হলে)
 *
 * প্রতিটি ধাপই Download/Hs Apk Binder বানানোর চেষ্টা করে,
 * সফল হলে দেখানোর মতো পাথ রিটার্ন করে, সব ফেল করলে null।
 */
object HsStore {

    /** Download-এর ভেতরে যে ফোল্ডারে সেভ হবে। */
    const val FOLDER = "Hs Apk Binder"

    /** পাবলিক Download ডিরেক্টরির নাম (Environment.DIRECTORY_DOWNLOAD-এর মান)। */
    private const val DL = "Download"

    private const val MIME = "application/vnd.android.package-archive"

    /** ফাইল থেকে সেভ করে পাথ (বা null) রিটার্ন করে। */
    fun save(context: Context, fileName: String, source: File): String? {
        if (!source.exists() || source.length() <= 0L) return null
        val name = safeName(fileName)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val viaMedia = saveViaMedia(context, name, source)
            if (viaMedia != null) return viaMedia
        }

        val viaPublic = saveViaPublicDir(name, source)
        if (viaPublic != null) return viaPublic

        return saveViaAppDir(context, name, source)
    }

    /** স্ট্রিম থেকে সেভ করে পাথ (বা null) রিটার্ন করে। */
    fun save(context: Context, fileName: String, input: InputStream): String? {
        val tmp = File(context.cacheDir, "hs_store_" + System.currentTimeMillis() + ".apk")
        return try {
            tmp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
            save(context, fileName, tmp)
        } catch (t: Throwable) {
            null
        } finally {
            runCatching { tmp.delete() }
        }
    }

    // ---------- ১ম ধাপ: MediaStore ----------

    private fun saveViaMedia(context: Context, name: String, source: File): String? {
        var uri: Uri? = null
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, MIME)
                put(MediaStore.MediaColumns.RELATIVE_PATH, DL + "/" + FOLDER)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val target = context.contentResolver
                .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            uri = target

            val out: OutputStream = context.contentResolver.openOutputStream(target)
                ?: return null
            out.use { o -> source.inputStream().use { i -> i.copyTo(o, 64 * 1024) } }

            val done = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            runCatching { context.contentResolver.update(target, done, null, null) }

            DL + "/" + FOLDER + "/" + name
        } catch (t: Throwable) {
            val stale = uri
            if (stale != null) runCatching { context.contentResolver.delete(stale, null, null) }
            null
        }
    }

    // ---------- ২য় ধাপ: পাবলিক Download (পুরনো অ্যান্ড্রয়েড) ----------

    @Suppress("DEPRECATION")
    private fun saveViaPublicDir(name: String, source: File): String? {
        return try {
            val base = Environment.getExternalStoragePublicDirectory(DL)
            val dir = File(base, FOLDER)
            if (!dir.exists() && !dir.mkdirs()) return null
            val out = File(dir, name)
            source.inputStream().use { i ->
                FileOutputStream(out).use { o -> i.copyTo(o, 64 * 1024) }
            }
            if (out.length() <= 0L) null else out.absolutePath
        } catch (t: Throwable) {
            null
        }
    }

    // ---------- ৩য় ধাপ: অ্যাপের নিজের ফোল্ডার ----------

    private fun saveViaAppDir(context: Context, name: String, source: File): String? {
        return try {
            val base = context.getExternalFilesDir(null) ?: context.filesDir
            val dir = File(base, FOLDER)
            if (!dir.exists() && !dir.mkdirs()) return null
            val out = File(dir, name)
            source.inputStream().use { i ->
                FileOutputStream(out).use { o -> i.copyTo(o, 64 * 1024) }
            }
            if (out.length() <= 0L) null else out.absolutePath
        } catch (t: Throwable) {
            null
        }
    }

    // ---------- নাম পরিষ্কার ----------

    private fun safeName(raw: String): String {
        var n = raw.trim()
        if (n.isEmpty()) n = "bound.apk"
        if (!n.lowercase().endsWith(".apk")) n = n + ".apk"
        n = n.replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (n.length > 100) n = n.take(96) + ".apk"
        return n
    }
}
