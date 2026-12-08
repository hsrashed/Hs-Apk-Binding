package Com.devhs.apkbinder.binder

import java.io.ByteArrayOutputStream

object A11yRes {

    private const val UTF8 = 0x100
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_BOOLEAN = 0x12
    private const val NS = "http://schemas.android.com/apk/res/android"

    private const val ATTR_EVENTS = 0x01010380
    private const val ATTR_FEEDBACK = 0x01010382
    private const val ATTR_FLAGS = 0x01010386
    private const val ATTR_CONTENT = 0x01010384
    private const val ATTR_GESTURES = 0x01010527
    private const val ATTR_TIMEOUT = 0x01010383

    fun buildXml(): ByteArray {
        val names = listOf(
            "accessibilityEventTypes",
            "accessibilityFeedbackType",
            "accessibilityFlags",
            "canRetrieveWindowContent",
            "canPerformGestures",
            "notificationTimeout",
            "accessibility-service",
            "android",
            NS
        )
        val ids = listOf(ATTR_EVENTS, ATTR_FEEDBACK, ATTR_FLAGS, ATTR_CONTENT, ATTR_GESTURES, ATTR_TIMEOUT)

        val pool = pool(names)
        val map = ByteArrayOutputStream()
        map.u16(0x0180)
        map.u16(8)
        map.i32(8 + ids.size * 4)
        ids.forEach { map.i32(it) }

        val body = ByteArrayOutputStream()
        body.write(pool)
        body.write(map.toByteArray())
        body.u16(0x0100)
        body.u16(16)
        body.i32(24)
        body.i32(1)
        body.i32(-1)
        body.i32(7)
        body.i32(8)

        val attrCount = 6
        body.u16(0x0102)
        body.u16(16)
        body.i32(36 + attrCount * 20)
        body.i32(1)
        body.i32(-1)
        body.i32(-1)
        body.i32(6)
        body.u16(20)
        body.u16(20)
        body.u16(attrCount)
        body.u16(0)
        body.u16(0)
        body.u16(0)

        attr(body, 8, 0, TYPE_INT_DEC, -1)
        attr(body, 8, 1, TYPE_INT_DEC, 1)
        attr(body, 8, 2, TYPE_INT_DEC, 0x58)
        attr(body, 8, 3, TYPE_INT_BOOLEAN, -1)
        attr(body, 8, 4, TYPE_INT_BOOLEAN, -1)
        attr(body, 8, 5, TYPE_INT_DEC, 40)

        body.u16(0x0103)
        body.u16(16)
        body.i32(24)
        body.i32(1)
        body.i32(-1)
        body.i32(-1)
        body.i32(6)

        body.u16(0x0101)
        body.u16(16)
        body.i32(24)
        body.i32(1)
        body.i32(-1)
        body.i32(7)
        body.i32(8)

        val bytes = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.i32(0x0003)
        out.i32(8)
        out.i32(bytes.size + 8)
        out.write(bytes)
        return out.toByteArray()
    }

    private fun attr(out: ByteArrayOutputStream, ns: Int, name: Int, type: Int, data: Int) {
        out.i32(ns)
        out.i32(name)
        out.i32(-1)
        out.u16(8)
        out.write(0)
        out.write(type)
        out.i32(data)
    }

    private fun pool(items: List<String>): ByteArray {
        val data = ByteArrayOutputStream()
        val offs = IntArray(items.size)
        for ((i, s) in items.withIndex()) {
            while (data.size() % 4 != 0) data.write(0)
            offs[i] = data.size()
            val b = s.toByteArray(Charsets.UTF_8)
            data.write(s.length)
            data.write(b.size)
            data.write(b)
            data.write(0)
        }
        while (data.size() % 4 != 0) data.write(0)

        val out = ByteArrayOutputStream()
        out.u16(0x0001)
        out.u16(28)
        out.i32(28 + items.size * 4 + data.size())
        out.i32(items.size)
        out.i32(0)
        out.i32(UTF8)
        out.i32(28 + items.size * 4)
        out.i32(0)
        offs.forEach { out.i32(it) }
        out.write(data.toByteArray())
        return out.toByteArray()
    }

    // ---------------- resources.arsc ----------------

    fun addXml(arsc: ByteArray, path: String): Pair<ByteArray, Int>? = try {
        val headerSize = i32(arsc, 2) and 0xFFFF
        val gPoolStart = headerSize
        val gPoolSize = i32(arsc, gPoolStart + 4)
        val pkgStart = gPoolStart + gPoolSize
        if (u16(arsc, pkgStart) != 0x0200) null else run(arsc, pkgStart, path)
    } catch (t: Throwable) {
        null
    }

    private fun run(arsc: ByteArray, pkgStart: Int, path: String): Pair<ByteArray, Int>? {
        val pkgId = i32(arsc, pkgStart + 8) and 0xFF
        val typeOff = i32(arsc, pkgStart + 268)
        val keyOff = i32(arsc, pkgStart + 276)
        val typePoolStart = pkgStart + typeOff
        val keyPoolStart = pkgStart + keyOff

        val typeNames = readPool(arsc, typePoolStart)
        var typeId = 0
        for ((i, s) in typeNames.withIndex()) if (s == "xml") typeId = i + 1
        if (typeId == 0) return null

        val keyName = "hsa11y"
        val newTypePool = appendString(arsc, typePoolStart, null)
        val newKeyPool = appendString(arsc, keyPoolStart, keyName)
        val keyIndex = readPool(newKeyPool, 0).size - 1

        val gPoolStart = i32(arsc, 2) and 0xFFFF
        val newGPool = appendString(arsc, gPoolStart, path)
        val gIndex = readPool(newGPool, 0).size - 1

        val out = ByteArrayOutputStream()
        out.write(arsc, 0, 12)
        out.write(newGPool)

        val pkgStartNew = 12 + newGPool.size
        out.write(arsc, pkgStart, 268)

        val tsField = pkgStartNew + 268
        out.i32(0)
        val tsStart = 12 + newGPool.size + 268 + 4
        out.write(newTypePool)

        val ksField = 12 + newGPool.size + 268 + 4 + newTypePool.size
        out.i32(0)
        val ksStart = ksField + 4
        out.write(newKeyPool)

        val lastPub = ksStart + newKeyPool.size
        out.write(arsc, pkgStart + 284, 4)

        var pos = pkgStart + 284
        val pkgEnd = pkgStart + i32(arsc, pkgStart + 4)
        var touched = false

        while (pos + 8 <= pkgEnd) {
            val t = u16(arsc, pos)
            val size = i32(arsc, pos + 4)
            if (size < 8 || pos + size > pkgEnd) break

            if (t == 0x0201 && !touched && (arsc[pos + 8].toInt() and 0xFF) == typeId) {
                val flags = arsc[pos + 9].toInt() and 0xFF
                if (flags and 0x03 == 0) {
                    out.write(appendEntry(arsc, pos, keyIndex, gIndex))
                    touched = true
                } else {
                    out.write(arsc, pos, size)
                }
            } else if (t == 0x0202 && (arsc[pos + 8].toInt() and 0xFF) == typeId) {
                out.write(growSpec(arsc, pos))
            } else {
                out.write(arsc, pos, size)
            }
            pos += size
        }

        out.write(arsc, pkgEnd, arsc.size - pkgEnd)
        val result = out.toByteArray()

        putI32(result, 4, result.size)
        putI32(result, tsField, tsStart - pkgStartNew)
        putI32(result, ksField, ksStart - pkgStartNew)
        putI32(result, pkgStartNew + 4, lastPub - pkgStartNew)

        val entryIndex = u16(arsc, findType(arsc, pkgStart, typeId) + 32) - 1
        return result to (((pkgId and 0xFF) shl 24) or (typeId shl 16) or entryIndex)
    }

    private fun findType(arsc: ByteArray, pkgStart: Int, typeId: Int): Int {
        var pos = pkgStart + 284
        val end = pkgStart + i32(arsc, pkgStart + 4)
        while (pos + 8 <= end) {
            val t = u16(arsc, pos)
            val size = i32(arsc, pos + 4)
            if (t == 0x0201 && (arsc[pos + 8].toInt() and 0xFF) == typeId) return pos
            pos += size
        }
        return pkgStart
    }

    private fun appendEntry(arsc: ByteArray, pos: Int, keyIndex: Int, value: Int): ByteArray {
        val size = i32(arsc, pos + 4)
        val headerSize = i32(arsc, pos + 2) and 0xFFFF
        val count = i32(arsc, pos + 12)
        val entriesStart = i32(arsc, pos + 16)

        val out = ByteArrayOutputStream()
        out.write(arsc, pos, pos + size - pos)
        out.i32(0)
        val entryOff = size + 4 - entriesStart

        out.i32(8)
        out.u16(0)
        out.u16(keyIndex)
        out.u16(8)
        out.write(0)
        out.write(0x03)
        out.i32(value)

        val result = out.toByteArray()
        putI32(result, 12, count + 1)
        putI32(result, 4, result.size)
        putI32(result, headerSize + count * 4, entryOff)
        return result
    }

    private fun growSpec(arsc: ByteArray, pos: Int): ByteArray {
        val size = i32(arsc, pos + 4)
        val count = i32(arsc, pos + 12)
        val out = ByteArrayOutputStream()
        out.write(arsc, pos, size)
        out.i32(0)
        val result = out.toByteArray()
        putI32(result, 12, count + 1)
        putI32(result, 4, result.size)
        return result
    }

    private fun appendString(src: ByteArray, start: Int, s: String?): ByteArray {
        val headerSize = u16(src, start + 2)
        val size = i32(src, start + 4)
        val count = i32(src, start + 8)
        val styleCount = i32(src, start + 12)
        val flags = i32(src, start + 16)
        val stringsStart = i32(src, start + 20)
        val stylesStart = i32(src, start + 24)
        val dataEnd = if (styleCount > 0 && stylesStart > 0) stylesStart else size

        val data = ByteArrayOutputStream()
        data.write(src, start + stringsStart, dataEnd - stringsStart)
        var extra = -1
        if (s != null) {
            while (data.size() % 4 != 0) data.write(0)
            extra = data.size()
            val b = s.toByteArray(Charsets.UTF_8)
            if (flags and UTF8 != 0) {
                data.write(s.length)
                data.write(b.size)
            } else {
                data.u16(s.length)
            }
            data.write(b)
            if (flags and UTF8 != 0) data.write(0) else data.u16(0)
        }
        while (data.size() % 4 != 0) data.write(0)

        val newCount = if (s == null) count else count + 1
        val newStringsStart = headerSize + newCount * 4 + styleCount * 4
        val newData = data.toByteArray()

        val out = ByteArrayOutputStream()
        out.write(src, start, headerSize)
        putI32(out, 4, newStringsStart + newData.size)
        putI32(out, 8, newCount)
        putI32(out, 20, newStringsStart)
        for (i in 0 until count) out.i32(i32(src, start + headerSize + i * 4))
        if (extra >= 0) out.i32(extra)
        if (styleCount > 0) {
            for (i in 0 until styleCount) {
                out.i32(i32(src, start + headerSize + count * 4 + i * 4))
            }
        }
        out.write(newData)
        if (styleCount > 0 && stylesStart > 0) {
            out.write(src, start + stylesStart, size - stylesStart)
        }
        return out.toByteArray()
    }

    private fun readPool(b: ByteArray, start: Int): List<String> {
        val headerSize = u16(b, start + 2)
        val count = i32(b, start + 8)
        val flags = i32(b, start + 16)
        val stringsStart = i32(b, start + 20)
        val data = start + stringsStart
        val utf8 = flags and UTF8 != 0
        val out = ArrayList<String>(count)
        for (i in 0 until count) {
            var p = data + i32(b, start + headerSize + i * 4)
            if (utf8) {
                p += if (b[p].toInt() and 0x80 != 0) 2 else 1
                var len = b[p].toInt() and 0xFF
                if (len and 0x80 != 0) {
                    len = ((len and 0x7F) shl 8) or (b[p + 1].toInt() and 0xFF)
                    p += 2
                } else p += 1
                out.add(String(b, p, len, Charsets.UTF_8))
            } else {
                val len = u16(b, p)
                out.add(String(b, p + 2, len * 2, Charsets.UTF_16LE))
            }
        }
        return out
    }

    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun i32(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun putI32(b: ByteArray, o: Int, v: Int) {
        b[o] = v.toByte()
        b[o + 1] = (v shr 8).toByte()
        b[o + 2] = (v shr 16).toByte()
        b[o + 3] = (v shr 24).toByte()
    }

    private fun putI32(o: ByteArrayOutputStream, at: Int, v: Int) {
        val a = o.toByteArray()
        a[at] = v.toByte()
        a[at + 1] = (v shr 8).toByte()
        a[at + 2] = (v shr 16).toByte()
        a[at + 3] = (v shr 24).toByte()
        o.reset()
        o.write(a)
    }

    private fun ByteArrayOutputStream.u16(v: Int) {
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
    }

    private fun ByteArrayOutputStream.i32(v: Int) {
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
        write((v shr 16) and 0xFF)
        write((v shr 24) and 0xFF)
    }
}
