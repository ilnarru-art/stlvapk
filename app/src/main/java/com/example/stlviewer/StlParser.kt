package com.example.stlviewer

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** Треугольная сетка: по 9 float на треугольник (3 вершины) и по 9 float нормалей. */
class Mesh(val positions: FloatArray, val normals: FloatArray) {
    val triangleCount: Int get() = positions.size / 9
    val min = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
    val max = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)

    init {
        var i = 0
        while (i < positions.size) {
            for (k in 0..2) {
                val v = positions[i + k]
                if (v < min[k]) min[k] = v
                if (v > max[k]) max[k] = v
            }
            i += 3
        }
    }
}

object StlParser {

    fun parse(data: ByteArray): Mesh =
        if (isBinary(data)) parseBinary(data) else parseAscii(data)

    // Бинарный STL: 80 байт заголовок + 4 байта число треугольников + 50 байт на треугольник.
    private fun isBinary(d: ByteArray): Boolean {
        if (d.size < 84) return false
        val n = ByteBuffer.wrap(d, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
        val expected = 84L + n * 50L
        // Размер совпадает (или есть лишние байты в конце) — бинарный файл,
        // даже если заголовок начинается со "solid".
        if (n > 0 && expected <= d.size) return true
        val head = String(d, 0, minOf(5, d.size), Charsets.US_ASCII).lowercase()
        return head != "solid"
    }

    private fun parseBinary(d: ByteArray): Mesh {
        if (d.size < 84) throw IOException("Файл слишком короткий для STL")
        val bb = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
        val n = (bb.getInt(80).toLong() and 0xFFFFFFFFL)
        if (n == 0L) throw IOException("В файле нет треугольников")
        if (84L + n * 50L > d.size) throw IOException("Файл повреждён: данных меньше, чем указано в заголовке")
        val count = n.toInt()
        val pos = FloatArray(count * 9)
        val nor = FloatArray(count * 9)
        for (i in 0 until count) {
            val base = 84 + i * 50 + 12 // пропускаем 12 байт сохранённой нормали
            for (k in 0 until 9) pos[i * 9 + k] = bb.getFloat(base + k * 4)
            fillNormal(pos, nor, i * 9)
        }
        return Mesh(pos, nor)
    }

    private fun parseAscii(d: ByteArray): Mesh {
        val list = FloatList()
        ByteArrayInputStream(d).bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (!line.startsWith("vertex")) continue
                val parts = line.split(Regex("\\s+"))
                if (parts.size < 4) continue
                val x = parts[1].toFloatOrNull() ?: continue
                val y = parts[2].toFloatOrNull() ?: continue
                val z = parts[3].toFloatOrNull() ?: continue
                list.add(x); list.add(y); list.add(z)
            }
        }
        val usable = list.size - list.size % 9
        if (usable < 9) throw IOException("В файле нет треугольников")
        val pos = list.toArray(usable)
        val nor = FloatArray(usable)
        var i = 0
        while (i < usable) {
            fillNormal(pos, nor, i)
            i += 9
        }
        return Mesh(pos, nor)
    }

    private fun fillNormal(pos: FloatArray, nor: FloatArray, o: Int) {
        val ux = pos[o + 3] - pos[o];     val uy = pos[o + 4] - pos[o + 1]; val uz = pos[o + 5] - pos[o + 2]
        val vx = pos[o + 6] - pos[o];     val vy = pos[o + 7] - pos[o + 1]; val vz = pos[o + 8] - pos[o + 2]
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len > 0f) { nx /= len; ny /= len; nz /= len } else { nx = 0f; ny = 0f; nz = 1f }
        for (k in 0..2) {
            nor[o + k * 3] = nx
            nor[o + k * 3 + 1] = ny
            nor[o + k * 3 + 2] = nz
        }
    }

    /** Простой растущий массив float без упаковки в объекты. */
    private class FloatList {
        private var data = FloatArray(1024)
        var size = 0
            private set

        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }

        fun toArray(length: Int): FloatArray = data.copyOf(length)
    }
}
