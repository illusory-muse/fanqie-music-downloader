package io.github.becomeillusory.fanqiemusic.core

import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 纯 Kotlin 给 m4a 嵌入标题/歌手/专辑/封面（moov/udta/meta/ilst），不重编码音频。
 * moov 在 mdat 之前时，同步修正 stco/co64 块偏移，避免音频数据错位。
 */
object M4aTagger {

    class TagException(message: String) : Exception(message)

    private class Box(val type: String, val start: Int, val size: Int, val headerSize: Int) {
        val contentStart get() = start + headerSize
        val end get() = start + size
    }

    fun embed(input: File, output: File, title: String, artist: String, album: String, cover: ByteArray?) {
        val data = input.readBytes()
        val out = embedBytes(data, title, artist, album, cover)
        output.writeBytes(out)
    }

    fun embedBytes(data: ByteArray, title: String, artist: String, album: String, cover: ByteArray?): ByteArray {
        val boxes = parseBoxes(data, 0, data.size)
        val moov = boxes.firstOrNull { it.type == "moov" }
            ?: throw TagException("不是有效的 m4a 文件（缺少 moov）")
        if (boxes.none { it.type == "mdat" }) throw TagException("不是有效的 m4a 文件（缺少 mdat）")
        if (boxes.none { it.type == "ftyp" }) throw TagException("不是有效的 m4a 文件（缺少 ftyp）")

        val newMoov = buildMoov(data, moov, title, artist, album, cover)
        val delta = newMoov.size - moov.size

        val result = ByteArrayOutputStream(data.size + delta)
        for (box in boxes) {
            if (box === moov) {
                result.write(newMoov)
            } else {
                result.write(data, box.start, box.size)
            }
        }
        var bytes = result.toByteArray()

        // moov 在 mdat 之前且大小变化时，音频块偏移整体平移 delta
        val mdat = boxes.first { it.type == "mdat" }
        if (delta != 0 && moov.start < mdat.start) {
            bytes = adjustChunkOffsets(bytes, delta)
        }
        return bytes
    }

    private fun buildMoov(
        data: ByteArray, moov: Box,
        title: String, artist: String, album: String, cover: ByteArray?,
    ): ByteArray {
        val children = parseBoxes(data, moov.contentStart, moov.end)
        val out = ByteArrayOutputStream()
        var wroteUdta = false
        for (child in children) {
            if (child.type == "udta") {
                out.write(buildUdta(data, child, title, artist, album, cover))
                wroteUdta = true
            } else {
                out.write(data, child.start, child.size)
            }
        }
        if (!wroteUdta) {
            out.write(buildUdta(null, null, title, artist, album, cover))
        }
        return box("moov", out.toByteArray())
    }

    private fun buildUdta(
        data: ByteArray?, udta: Box?,
        title: String, artist: String, album: String, cover: ByteArray?,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        if (data != null && udta != null) {
            for (child in parseBoxes(data, udta.contentStart, udta.end)) {
                if (child.type != "meta") out.write(data, child.start, child.size)
            }
        }
        out.write(buildMeta(title, artist, album, cover))
        return box("udta", out.toByteArray())
    }

    private fun buildMeta(title: String, artist: String, album: String, cover: ByteArray?): ByteArray {
        val ilst = ByteArrayOutputStream()
        if (title.isNotBlank()) ilst.write(textItem("©nam", title))
        if (artist.isNotBlank()) {
            ilst.write(textItem("©ART", artist))
            ilst.write(textItem("aART", artist))
        }
        if (album.isNotBlank()) ilst.write(textItem("©alb", album))
        if (cover != null && cover.isNotEmpty()) {
            val typeFlag = when {
                cover.size > 8 && cover[0] == 0x89.toByte() && cover[1] == 0x50.toByte() -> 14 // png
                else -> 13 // jpeg
            }
            ilst.write(dataItem("covr", typeFlag, cover))
        }

        val meta = ByteArrayOutputStream()
        meta.write(byteArrayOf(0, 0, 0, 0)) // version/flags
        meta.write(buildHdlr())
        meta.write(box("ilst", ilst.toByteArray()))
        return box("meta", meta.toByteArray())
    }

    private fun buildHdlr(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0, 0, 0, 0)) // version/flags
        out.write(byteArrayOf(0, 0, 0, 0)) // pre_defined
        out.write("mdir".toByteArray(Charsets.ISO_8859_1))
        out.write(ByteArray(12)) // reserved
        out.write(0) // name, empty null-terminated
        return box("hdlr", out.toByteArray())
    }

    private fun textItem(type: String, text: String): ByteArray =
        dataItem(type, 1, text.toByteArray(Charsets.UTF_8))

    private fun dataItem(type: String, typeFlag: Int, payload: ByteArray): ByteArray {
        val dataBox = ByteArrayOutputStream()
        dataBox.writeInt32(typeFlag)
        dataBox.writeInt32(0) // locale
        dataBox.write(payload)
        return box(type, box("data", dataBox.toByteArray()))
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 8)
        out.writeInt32(payload.size + 8)
        // © 在 ISO-8859-1 里是单字节 0xA9，与 MP4 标签类型一致
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
        return out.toByteArray()
    }

    private fun parseBoxes(data: ByteArray, from: Int, until: Int): List<Box> {
        val boxes = mutableListOf<Box>()
        var pos = from
        while (pos + 8 <= until) {
            var size = readUInt32(data, pos)
            val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
            var header = 8
            if (size == 1L) {
                if (pos + 16 > until) break
                size = readUInt64(data, pos + 8)
                header = 16
            } else if (size == 0L) {
                size = (until - pos).toLong()
            }
            if (size < header || pos + size > until) break
            boxes += Box(type, pos, size.toInt(), header)
            pos += size.toInt()
        }
        return boxes
    }

    /** 找到新文件里所有 stco/co64，把条目加上 delta。 */
    private fun adjustChunkOffsets(data: ByteArray, delta: Int): ByteArray {
        val out = data.copyOf()
        fun walk(from: Int, until: Int) {
            for (box in parseBoxes(out, from, until)) {
                when (box.type) {
                    "moov", "trak", "mdia", "minf", "stbl" -> walk(box.contentStart, box.end)
                    "stco" -> {
                        val count = readUInt32(out, box.contentStart + 4).toInt()
                        var p = box.contentStart + 8
                        repeat(count) {
                            if (p + 4 <= box.end) {
                                writeUInt32(out, p, readUInt32(out, p) + delta)
                                p += 4
                            }
                        }
                    }
                    "co64" -> {
                        val count = readUInt32(out, box.contentStart + 4).toInt()
                        var p = box.contentStart + 8
                        repeat(count) {
                            if (p + 8 <= box.end) {
                                writeUInt64(out, p, readUInt64(out, p) + delta)
                                p += 8
                            }
                        }
                    }
                }
            }
        }
        walk(0, out.size)
        return out
    }

    private fun readUInt32(data: ByteArray, pos: Int): Long =
        ((data[pos].toLong() and 0xFF) shl 24) or
            ((data[pos + 1].toLong() and 0xFF) shl 16) or
            ((data[pos + 2].toLong() and 0xFF) shl 8) or
            (data[pos + 3].toLong() and 0xFF)

    private fun readUInt64(data: ByteArray, pos: Int): Long =
        (readUInt32(data, pos) shl 32) or readUInt32(data, pos + 4)

    private fun writeUInt32(data: ByteArray, pos: Int, value: Long) {
        data[pos] = (value shr 24).toByte()
        data[pos + 1] = (value shr 16).toByte()
        data[pos + 2] = (value shr 8).toByte()
        data[pos + 3] = value.toByte()
    }

    private fun writeUInt64(data: ByteArray, pos: Int, value: Long) {
        writeUInt32(data, pos, value shr 32)
        writeUInt32(data, pos + 4, value)
    }

    private fun ByteArrayOutputStream.writeInt32(value: Int) {
        write(value shr 24); write(value shr 16); write(value shr 8); write(value)
    }
}
