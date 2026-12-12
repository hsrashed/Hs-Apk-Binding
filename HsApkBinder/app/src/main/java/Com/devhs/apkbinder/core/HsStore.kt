package Com.devhs.apkbinder.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Bound APK সেভ করার জায়গা — কোনো ফোল্ডার পিকার ছাড়া।
 *
 * উৎস যেকোনো কিছু হতে পারে: File, InputStream, ByteArray, Uri, DocumentFile
 * অথবা null (তখন ক্যাশে থাকা সবচেয়ে নতুন APK ধরা হয়)।
 *
 * গন্তব্য সবসময়: Download/Hs Apk Binder
 * চেইন: MediaStore (API 29+) -> পাবলিক Download (API < 29) -> অ্যাপের নিজের ফোল্ডার
 */
object HsStore {

    /** Download-এর ভেতরে যে ফোল্ডারে সেভ হবে। */
    const val FOLDER = "Hs Apk Binder"

    /** পাবলিক Download ডিরেক্টরির নাম (Environment.DIRECTORY_DOWNLOAD-এর মান)। */
    private const val DL = "Download"

    private const val MIME = "application/vnd.android.package-archive"

    /**
     * সেভ করে দেখানোর মতো পাথ রিটার্ন করে, সব ফেল করলে null।
     * কোনো ওভারলোড নেই — তাই কল সাইটে টাইপ মিললেই আর অ্যাম্বিগুইটি হয় না।
     */
    fun save(context: Context, fileName: String, source: Any?): String? {
        val name = safeName(fileName)
        val tmp = File(context.cacheDir, "hs_store_" + System.currentTimeMillis() + ".apk")
        return try {
            if (!fillTmp(context, source, tmp)) return null
            if (tmp.length() <= 0L) return null
            saveToFolder(context, name, tmp)
        } catch (t: Throwable) {
            null
        } finally {
            runCatching { tmp.delete() }
        }
    }

    // ---------- উৎস -> টেম্প ফাইল ----------

    private fun fillTmp(context: Context, source: Any?, tmp: File): Boolean {
        when (source) {
            null -> return fromNewestCached(context, tmp)

            is File -> {
                if (!source.exists() || source.length() <= 0L) return false
                if (source.absolutePath == tmp.absolutePath) return true
                source.copyTo(tmp, true)
                return true
            }

            is InputStream -> {
                source.use { i -> tmp.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
                return true
            }

            is ByteArray -> {
                if (source.isEmpty()) return false
                tmp.writeBytes(source)
                return true
            }

            is Uri -> {
                val i = context.contentResolver.openInputStream(source) ?: return false
                i.use { input -> tmp.outputStream().use { o -> input.copyTo(o, 64 * 1024) } }
                return true
            }

            is DocumentFile -> {
                if (!source.isFile) return fromNewestCached(context, tmp)
                val i = context.contentResolver.openInputStream(source.uri) ?: return false
                i.use { input -> tmp.outputStream().use { o -> input.copyTo(o, 64 * 1024) } }
                return true
            }

            else -> return false
        }
    }

    /** ফোল্ডার বা null এলে ক্যাশের সবচেয়ে নতুন APK ধরি। */
    private fun fromNewestCached(context: Context, tmp: File): Boolean {
        val guess = newestApk(context.cacheDir) ?: return false
        if (guess.absolutePath == tmp.absolutePath) return true
        return try {
            guess.copyTo(tmp, true)
            true
        } catch (t: Throwable) {
            false
        }
    }

    private fun newestApk(dir: File): File? = dir.listFiles()
        ?.filter { it.isFile && it.length() > 0L && it.name.lowercase().endsWith(".apk") }
        ?.maxByOrNull { it.lastModified() }

    // ---------- টেম্প ফাইল -> Download/Hs Apk Binder ----------

    private fun saveToFolder(context: Context, name: String, source: File): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val viaMedia = saveViaMedia(context, name, source)
            if (viaMedia != null) return viaMedia
        }
        val viaPublic = saveViaPublicDir(name, source)
        if (viaPublic != null) return viaPublic
        return saveViaAppDir(context, name, source)
    }

    // ১ম ধাপ: MediaStore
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

    // ২য় ধাপ: পাবলিক Download (পুরনো অ্যান্ড্রয়েড)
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

    // ৩য় ধাপ: অ্যাপের নিজের ফোল্ডার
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
