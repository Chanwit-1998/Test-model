package com.chanwit.testmodel

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import kotlin.math.min

object ShpEncoder {

    private fun writeU16(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeU32(out: ByteArrayOutputStream, v: Long) {
        out.write((v and 0xFF).toInt())
        out.write(((v ushr 8) and 0xFF).toInt())
        out.write(((v ushr 16) and 0xFF).toInt())
        out.write(((v ushr 24) and 0xFF).toInt())
    }

    fun encodeSprite(shp: ShpFile): ByteArray {
        return if (shp.isTerrain) encodeTmpRA(shp) else encodeShp(shp)
    }

    fun encodeShp(shp: ShpFile): ByteArray {
        val count = shp.frames.size.coerceAtLeast(1)
        val frameSize = shp.width * shp.height
        val compressedFrames = shp.frames.map { frame ->
            val normalized = if (frame.size == frameSize) frame else frame.copyOf(frameSize)
            lcwCompress(normalized)
        }

        val tableEntries = count + 2
        val dataStart = 14 + tableEntries * 8
        val offsets = IntArray(tableEntries)
        var cursor = dataStart
        for (i in 0 until count) {
            offsets[i] = cursor
            cursor += compressedFrames[i].size
        }
        offsets[count] = cursor
        offsets[count + 1] = 0

        val out = ByteArrayOutputStream(cursor)
        writeU16(out, count)
        writeU16(out, 0)
        writeU16(out, 0)
        writeU16(out, shp.width)
        writeU16(out, shp.height)
        writeU16(out, 0)
        writeU16(out, 0)

        for (i in 0 until tableEntries) {
            val fmt = if (i < count) 0x80L else 0L
            val offField = (fmt shl 24) or (offsets[i].toLong() and 0xFFFFFFL)
            writeU32(out, offField)
            writeU32(out, 0L)
        }
        for (chunk in compressedFrames) {
            out.write(chunk)
        }
        return out.toByteArray()
    }

    private fun lcwCompress(src: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(src.size + 32)
        var i = 0
        val lit = ByteArray(63)
        var litLen = 0

        fun flushLiterals() {
            if (litLen > 0) {
                out.write(0x80 or litLen)
                out.write(lit, 0, litLen)
                litLen = 0
            }
        }

        while (i < src.size) {
            val b = src[i]
            var run = 1
            while (i + run < src.size && src[i + run] == b && run < 65535) {
                run++
            }
            if (run >= 4) {
                flushLiterals()
                out.write(0xFE)
                out.write(run and 0xFF)
                out.write((run ushr 8) and 0xFF)
                out.write(b.toInt() and 0xFF)
                i += run
            } else {
                lit[litLen++] = b
                i++
                if (litLen == 63) flushLiterals()
            }
        }
        flushLiterals()
        out.write(0x80)
        return out.toByteArray()
    }

    fun encodeTmpRA(shp: ShpFile): ByteArray {
        val count = shp.frames.size.coerceAtLeast(1)
        val tileSize = shp.width * shp.height
        val indexTable = ByteArray(count)
        val nonEmptyBlocks = mutableListOf<ByteArray>()

        for (i in 0 until count) {
            val frame = shp.frames[i]
            val normalized = if (frame.size == tileSize) frame else frame.copyOf(tileSize)
            val isEmpty = count > 1 && normalized.all { it == 0.toByte() }
            if (isEmpty || nonEmptyBlocks.size >= 254) {
                indexTable[i] = 0xFF.toByte()
            } else {
                indexTable[i] = nonEmptyBlocks.size.toByte()
                nonEmptyBlocks.add(normalized)
            }
        }

        val imgStart = 40
        val indexStart = imgStart + nonEmptyBlocks.size * tileSize
        val indexEnd = indexStart + count
        val out = ByteArrayOutputStream(indexEnd)

        writeU16(out, shp.width)
        writeU16(out, shp.height)
        writeU16(out, count)
        writeU16(out, 0)
        writeU16(out, 1)
        writeU16(out, 1)
        writeU32(out, indexEnd.toLong())
        writeU32(out, imgStart.toLong())
        writeU32(out, 0L)
        writeU16(out, 0)
        writeU16(out, 0x2C73)
        writeU32(out, indexEnd.toLong())
        writeU32(out, 0L)
        writeU32(out, indexStart.toLong())

        for (block in nonEmptyBlocks) {
            out.write(block)
        }
        out.write(indexTable)
        return out.toByteArray()
    }

    fun quantizeBitmapToPalette(
        src: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        palette: IntArray,
        isTerrain: Boolean
    ): ByteArray {
        val scaled = if (src.width == targetWidth && src.height == targetHeight) {
            src
        } else {
            Bitmap.createScaledBitmap(src, targetWidth, targetHeight, false)
        }
        val pixels = IntArray(targetWidth * targetHeight)
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        if (scaled !== src) scaled.recycle()

        val palR = IntArray(256) { Color.red(palette[it]) }
        val palG = IntArray(256) { Color.green(palette[it]) }
        val palB = IntArray(256) { Color.blue(palette[it]) }

        return ByteArray(pixels.size) { p ->
            val c = pixels[p]
            val a = Color.alpha(c)
            if (a < 128) {
                0.toByte()
            } else {
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                var bestIdx = 1
                var bestDist = Int.MAX_VALUE
                for (idx in 1 until 256) {
                    if (!isTerrain && idx == 4) continue
                    val dr = r - palR[idx]
                    val dg = g - palG[idx]
                    val db = b - palB[idx]
                    val dist = dr * dr + dg * dg + db * db
                    if (dist < bestDist) {
                        bestDist = dist
                        bestIdx = idx
                        if (dist == 0) break
                    }
                }
                bestIdx.toByte()
            }
        }
    }

    fun replaceColor(
        frames: List<ByteArray>,
        frameIndex: Int,
        fromIdx: Int,
        toIdx: Int,
        allFrames: Boolean
    ): List<ByteArray> {
        val fromB = fromIdx.toByte()
        val toB = toIdx.toByte()
        return frames.mapIndexed { i, f ->
            if (allFrames || i == frameIndex) {
                ByteArray(f.size) { k -> if (f[k] == fromB) toB else f[k] }
            } else {
                f
            }
        }
    }

    fun flipHorizontal(
        frames: List<ByteArray>,
        width: Int,
        height: Int,
        frameIndex: Int,
        allFrames: Boolean
    ): List<ByteArray> {
        return frames.mapIndexed { i, f ->
            if (allFrames || i == frameIndex) {
                val out = ByteArray(f.size)
                for (y in 0 until height) {
                    val row = y * width
                    for (x in 0 until width) {
                        val srcPos = row + (width - 1 - x)
                        val dstPos = row + x
                        if (srcPos < f.size && dstPos < out.size) {
                            out[dstPos] = f[srcPos]
                        }
                    }
                }
                out
            } else {
                f
            }
        }
    }

    fun floodFill(
        frame: ByteArray,
        width: Int,
        height: Int,
        startX: Int,
        startY: Int,
        newColor: Int
    ): ByteArray {
        if (startX !in 0 until width || startY !in 0 until height) return frame
        val startPos = startY * width + startX
        if (startPos >= frame.size) return frame
        val target = frame[startPos]
        val replacement = newColor.toByte()
        if (target == replacement) return frame

        val out = frame.copyOf()
        val queue = ArrayDeque<Int>()
        queue.add(startPos)
        out[startPos] = replacement

        while (queue.isNotEmpty()) {
            val pos = queue.removeFirst()
            val x = pos % width
            val y = pos / width
            val neighbors = intArrayOf(
                if (x > 0) pos - 1 else -1,
                if (x + 1 < width) pos + 1 else -1,
                if (y > 0) pos - width else -1,
                if (y + 1 < height) pos + width else -1
            )
            for (n in neighbors) {
                if (n in out.indices && out[n] == target) {
                    out[n] = replacement
                    queue.add(n)
                }
            }
        }
        return out
    }
}
