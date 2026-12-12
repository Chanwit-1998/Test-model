package com.chanwit.testmodel

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.min

data class ShpFile(
    val name: String,
    val width: Int,
    val height: Int,
    val frames: List<ByteArray>,
    val isTerrain: Boolean = false
)

enum class TeamColor(val label: String, val baseColor: Int) {
    RED("แดง (Soviet)", Color.rgb(220, 35, 35)),
    BLUE("น้ำเงิน (Allies)", Color.rgb(50, 120, 235)),
    GREEN("เขียว", Color.rgb(55, 195, 65)),
    YELLOW("เหลือง", Color.rgb(235, 205, 45)),
    ORANGE("ส้ม", Color.rgb(240, 130, 30)),
    TEAL("ฟ้าอมเขียว", Color.rgb(45, 200, 195)),
    PURPLE("ม่วง", Color.rgb(165, 65, 215)),
    NONE("สีต้นฉบับ", 0)
}

object ShpDecoder {

    private fun u16(b: ByteArray, off: Int): Int {
        if (off + 1 >= b.size) return 0
        return (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
    }

    private fun u32(b: ByteArray, off: Int): Long {
        if (off + 3 >= b.size) return 0L
        return ((b[off].toLong() and 0xFF)) or
            ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or
            ((b[off + 3].toLong() and 0xFF) shl 24)
    }

    fun loadPalette(bytes: ByteArray): IntArray {
        val pal = IntArray(256)
        if (bytes.size < 768) return pal
        for (i in 0 until 256) {
            if (i == 0) {
                pal[i] = Color.TRANSPARENT
            } else {
                val r = min(255, (bytes[i * 3].toInt() and 0xFF) * 4)
                val g = min(255, (bytes[i * 3 + 1].toInt() and 0xFF) * 4)
                val b = min(255, (bytes[i * 3 + 2].toInt() and 0xFF) * 4)
                pal[i] = Color.rgb(r, g, b)
            }
        }
        return pal
    }

    fun parseSprite(name: String, data: ByteArray): ShpFile = parseAny(name, data)

    fun parseAny(name: String, data: ByteArray): ShpFile {
        val lower = name.lowercase()
        return if (lower.endsWith(".shp")) {
            parseShp(name, data)
        } else {
            val magicRA = if (data.size >= 28) u16(data, 26) else 0
            val magicTD = if (data.size >= 24) u32(data, 20) else 0L
            when {
                magicRA == 0x2C73 -> parseTmpRA(name, data)
                magicTD == 0x0D1AFFFFL -> parseTmpTD(name, data)
                else -> parseTmpRA(name, data)
            }
        }
    }

    fun parseTmpRA(name: String, data: ByteArray): ShpFile {
        require(data.size >= 40) { "ไฟล์ $name มีขนาดเล็กเกินไป" }
        val width = u16(data, 0)
        val height = u16(data, 2)
        val count = u16(data, 4)
        val magic = u16(data, 26)
        require(magic == 0x2C73 && count in 1..1024 && width in 1..256 && height in 1..256) {
            "รูปแบบหัวไฟล์ TmpRA ของ $name ไม่ถูกต้อง"
        }
        val imgStart = u32(data, 16).toInt()
        val indexStart = u32(data, 36).toInt()
        val tileBytes = width * height
        val frames = ArrayList<ByteArray>(count)
        for (i in 0 until count) {
            val idxPos = indexStart + i
            val tIdx = if (idxPos in data.indices) (data[idxPos].toInt() and 0xFF) else 0xFF
            if (tIdx == 0xFF) {
                frames.add(ByteArray(tileBytes))
            } else {
                val srcOff = imgStart + tIdx * tileBytes
                val out = ByteArray(tileBytes)
                if (srcOff >= 0 && srcOff + tileBytes <= data.size) {
                    System.arraycopy(data, srcOff, out, 0, tileBytes)
                }
                frames.add(out)
            }
        }
        return ShpFile(name = name, width = width, height = height, frames = frames, isTerrain = true)
    }

    fun parseTmpTD(name: String, data: ByteArray): ShpFile {
        require(data.size >= 32) { "ไฟล์ $name มีขนาดเล็กเกินไป" }
        val width = u16(data, 0)
        val height = u16(data, 2)
        val count = u16(data, 4)
        val magic = u32(data, 20)
        require(magic == 0x0D1AFFFFL && count in 1..1024 && width in 1..256 && height in 1..256) {
            "รูปแบบหัวไฟล์ TmpTD ของ $name ไม่ถูกต้อง"
        }
        val imgStart = u32(data, 12).toInt()
        val indexStart = u32(data, 28).toInt()
        val tileBytes = width * height
        val frames = ArrayList<ByteArray>(count)
        for (i in 0 until count) {
            val idxPos = indexStart + i
            val tIdx = if (idxPos in data.indices) (data[idxPos].toInt() and 0xFF) else 0xFF
            if (tIdx == 0xFF) {
                frames.add(ByteArray(tileBytes))
            } else {
                val srcOff = imgStart + tIdx * tileBytes
                val out = ByteArray(tileBytes)
                if (srcOff >= 0 && srcOff + tileBytes <= data.size) {
                    System.arraycopy(data, srcOff, out, 0, tileBytes)
                }
                frames.add(out)
            }
        }
        return ShpFile(name = name, width = width, height = height, frames = frames, isTerrain = true)
    }

    fun parseShp(name: String, data: ByteArray): ShpFile {
        require(data.size >= 14) { "ไฟล์ $name มีขนาดเล็กเกินไป" }
        val count = u16(data, 0)
        val width = u16(data, 6)
        val height = u16(data, 8)
        require(count in 1..4096 && width in 1..1024 && height in 1..1024) {
            "รูปแบบหัวไฟล์ .shp ไม่ถูกต้อง ($count เฟรม, ${width}x${height})"
        }
        val tableEnd = 14 + (count + 2) * 8
        require(data.size >= tableEnd) { "ตารางเฟรมไฟล์ $name ไม่สมบูรณ์" }

        val fmts = IntArray(count + 2)
        val ptrs = IntArray(count + 2)
        val refs = IntArray(count + 2)
        for (k in 0 until count + 2) {
            val base = 14 + k * 8
            val offField = u32(data, base)
            val refField = u32(data, base + 4)
            fmts[k] = ((offField ushr 24) and 0xFFL).toInt()
            ptrs[k] = (offField and 0xFFFFFFL).toInt()
            refs[k] = (refField and 0xFFFFFFL).toInt()
        }

        val frameSize = width * height
        val decoded = arrayOfNulls<ByteArray>(count)

        fun decodeAt(idx: Int, depth: Int = 0): ByteArray {
            decoded[idx]?.let { return it }
            if (depth > 32) return ByteArray(frameSize)
            val start = ptrs[idx].coerceIn(0, data.size)
            val end = ptrs[idx + 1].coerceIn(start, data.size)
            val fmt = fmts[idx]
            val result = when (fmt) {
                0x80 -> lcwDecompress(data, start, end, frameSize)
                0x40 -> {
                    val prev = if (idx > 0) decodeAt(idx - 1, depth + 1) else ByteArray(frameSize)
                    val xor = lcwDecompress(data, start, end, frameSize)
                    ByteArray(frameSize) { i -> (prev[i].toInt() xor xor[i].toInt()).toByte() }
                }
                0x20 -> {
                    val refPtr = refs[idx]
                    val refIdx = (0 until idx).firstOrNull { ptrs[it] == refPtr } ?: (idx - 1).coerceAtLeast(0)
                    val baseFrame = decodeAt(refIdx, depth + 1)
                    val xor = lcwDecompress(data, start, end, frameSize)
                    ByteArray(frameSize) { i -> (baseFrame[i].toInt() xor xor[i].toInt()).toByte() }
                }
                else -> {
                    val out = ByteArray(frameSize)
                    val copyLen = min(frameSize, end - start)
                    if (copyLen > 0) System.arraycopy(data, start, out, 0, copyLen)
                    out
                }
            }
            decoded[idx] = result
            return result
        }

        val frames = List(count) { i -> decodeAt(i) }
        return ShpFile(name = name, width = width, height = height, frames = frames)
    }

    private fun lcwDecompress(src: ByteArray, startOffset: Int, endOffset: Int, expectedSize: Int): ByteArray {
        val out = ByteArray(expectedSize)
        var outPos = 0
        var i = startOffset

        while (i < endOffset && outPos < expectedSize) {
            val cmd = src[i++].toInt() and 0xFF
            if (cmd == 0x80) break

            if ((cmd and 0x80) == 0) {
                if (i >= endOffset) break
                val count = (cmd ushr 4) + 3
                val pos = ((cmd and 0x0F) shl 8) or (src[i++].toInt() and 0xFF)
                val copyStart = outPos - pos
                for (k in 0 until count) {
                    if (outPos >= expectedSize) break
                    val srcIdx = copyStart + k
                    out[outPos++] = if (srcIdx in 0 until outPos) out[srcIdx] else 0
                }
            } else if ((cmd and 0xC0) == 0x80) {
                val count = cmd and 0x3F
                for (k in 0 until count) {
                    if (i >= endOffset || outPos >= expectedSize) break
                    out[outPos++] = src[i++]
                }
            } else if (cmd == 0xFE) {
                if (i + 2 >= endOffset) break
                val count = (src[i].toInt() and 0xFF) or ((src[i + 1].toInt() and 0xFF) shl 8)
                val value = src[i + 2]
                i += 3
                for (k in 0 until count) {
                    if (outPos >= expectedSize) break
                    out[outPos++] = value
                }
            } else if (cmd == 0xFF) {
                if (i + 3 >= endOffset) break
                val count = (src[i].toInt() and 0xFF) or ((src[i + 1].toInt() and 0xFF) shl 8)
                val pos = (src[i + 2].toInt() and 0xFF) or ((src[i + 3].toInt() and 0xFF) shl 8)
                i += 4
                for (k in 0 until count) {
                    if (outPos >= expectedSize) break
                    val srcIdx = pos + k
                    out[outPos++] = if (srcIdx in 0 until expectedSize) out[srcIdx] else 0
                }
            } else {
                if (i + 1 >= endOffset) break
                val count = (cmd and 0x3F) + 3
                val pos = (src[i].toInt() and 0xFF) or ((src[i + 1].toInt() and 0xFF) shl 8)
                i += 2
                for (k in 0 until count) {
                    if (outPos >= expectedSize) break
                    val srcIdx = pos + k
                    out[outPos++] = if (srcIdx in 0 until expectedSize) out[srcIdx] else 0
                }
            }
        }
        return out
    }

    fun renderFrame(
        indices: ByteArray,
        width: Int,
        height: Int,
        palette: IntArray,
        teamColor: TeamColor,
        shadowAsBlack: Boolean,
        isTerrain: Boolean = false
    ): Bitmap {
        val pixels = IntArray(width * height)
        val rBase = Color.red(teamColor.baseColor)
        val gBase = Color.green(teamColor.baseColor)
        val bBase = Color.blue(teamColor.baseColor)

        for (i in pixels.indices) {
            val idx = if (i < indices.size) (indices[i].toInt() and 0xFF) else 0
            pixels[i] = when {
                idx == 0 -> Color.TRANSPARENT
                !isTerrain && idx == 4 && shadowAsBlack -> 0x88000000.toInt()
                !isTerrain && idx in 80..95 && teamColor != TeamColor.NONE -> {
                    val shade = (1.0f - (idx - 80) * 0.055f).coerceIn(0.15f, 1.0f)
                    Color.rgb(
                        (rBase * shade).toInt(),
                        (gBase * shade).toInt(),
                        (bBase * shade).toInt()
                    )
                }
                else -> palette[idx]
            }
        }
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        return bmp
    }
}
