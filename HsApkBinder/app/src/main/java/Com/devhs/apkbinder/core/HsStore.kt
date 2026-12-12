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
 * উৎস: File, InputStream, ByteArray, Uri, DocumentFile, Function0 (ট্রেইলিং ল্যাম্বডা) বা null।
 * ল্যাম্বডা/ফোল্ডার/null এলে অ্যাপের ডিরেক্টরি গভীরে খুঁজে সবচেয়ে নতুন APK ধরা হয়।
 * গন্তব্য সবসময়: Download/Hs Apk Binder
 */
object HsStore {

    const val FOLDER = "Hs Apk Binder"

    /** পাবলিক Download ডিরেক্টরির নাম। */
    private const val DL = "Download"

    private const val MIME = "application/vnd.android.package-archive"

    /** কত লেভেল গভীর পর্যন্ত APK খুঁজবে। */
    private const val MAX_DEPTH = 4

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

            // ট্রেইলিং ল্যাম্বডা: { signed.inputStream() }
            is Function0<*> -> {
                val produced = try {
                    source.invoke()
                } catch (t: Throwable) {
                    null
                }
                if (produced == null) return fromNewestCached(context, tmp)
                return fillTmp(context, produced, tmp)
            }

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

    /** ফোল্ডার, null বা খালি ল্যাম্বডা এলে অ্যাপের ডিরেক্টরি গভীরে খুঁজে নতুন APK ধরি। */
    private fun fromNewestCached(context: Context, tmp: File): Boolean {
        val guess = newestApk(context) ?: return false
        if (guess.absolutePath == tmp.absolutePath) return true
        return try {
            guess.copyTo(tmp, true)
            true
        } catch (t: Throwable) {
            false
        }
    }

    private fun searchRoots(context: Context): List<File> {
        val out = ArrayList<File>(5)
        runCatching { context.cacheDir }.getOrNull()?.let { out.add(it) }
        runCatching { context.filesDir }.getOrNull()?.let { out.add(it) }
        runCatching { context.externalCacheDir }.getOrNull()?.let { out.add(it) }
        runCatching { context.getExternalFilesDir(null) }.getOrNull()?.let { out.add(it) }
        runCatching { context.noBackupFilesDir }.getOrNull()?.let { out.add(it) }
        return out
    }

    private fun newestApk(context: Context): File? {
        var best: File? = null
        var bestTime = 0L
        for (root in searchRoots(context)) {
            walkApks(root, 0) { f ->
                val t = runCatching { f.lastModified() }.getOrDefault(0L)
                if (t > bestTime) {
                    bestTime = t
                    best = f
                }
            }
        }
        return best
    }

    private fun walkApks(dir: File, depth: Int, onFound: (File) -> Unit) {
        if (depth > MAX_DEPTH) return
        val kids = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (k in kids) {
            if (runCatching { k.isDirectory }.getOrDefault(false)) {
                walkApks(k, depth + 1, onFound)
            } else if (runCatching { k.length() }.getOrDefault(0L) > 0L &&
                k.name.lowercase().endsWith(".apk") &&
                !k.name.startsWith("hs_store_")
            ) {
                onFound(k)
            }
        }
    }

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

    // ৩য় ধাপ: অ্যাপের নিজের ফোল্ডার (সবসময় কাজ করে)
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
