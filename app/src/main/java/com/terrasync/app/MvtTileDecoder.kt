package com.terrasync.app

import org.oscim.core.MapElement
import org.oscim.core.Tag
import org.oscim.core.Tile
import org.oscim.tiling.ITileDataSink
import org.oscim.tiling.source.ITileDecoder
import java.io.InputStream

/**
 * Small Mapbox Vector Tile (v2) reader that feeds VTM directly.
 *
 * VTM's own vtm-mvt module needs full protobuf-java, which clashes with Firebase's
 * protobuf-javalite, so the tiles are parsed here by hand. The output matches vtm-mvt's
 * TileDecoder: every feature gets a `layer=<layer name>` tag plus its properties, `name`
 * is taken from `name:<locale>` when present, and coordinates are scaled to [Tile.SIZE].
 */
class MvtTileDecoder(private val locale: String?) : ITileDecoder {

    private val element = MapElement()
    private var ringPts = FloatArray(256)
    private var ringLen = 0

    override fun decode(tile: Tile, sink: ITileDataSink, input: InputStream): Boolean {
        return try {
            val bytes = input.readBytes()
            val r = PbReader(bytes, 0, bytes.size)
            while (r.hasMore()) {
                val key = r.readVarint().toInt()
                if (key ushr 3 == TILE_LAYERS && key and 7 == WIRE_LEN) {
                    val len = r.readVarint().toInt()
                    decodeLayer(bytes, r.pos, r.pos + len, sink)
                    r.pos += len
                } else {
                    r.skip(key and 7)
                }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun decodeLayer(buf: ByteArray, start: Int, end: Int, sink: ITileDataSink) {
        var name = ""
        var extent = 4096
        val keys = ArrayList<String>(32)
        val values = ArrayList<String>(64)
        val featureStarts = ArrayList<Int>(64)
        val featureEnds = ArrayList<Int>(64)
        val r = PbReader(buf, start, end)
        while (r.hasMore()) {
            val key = r.readVarint().toInt()
            val field = key ushr 3
            val wire = key and 7
            when {
                field == 1 && wire == WIRE_LEN -> name = r.readString()
                field == 2 && wire == WIRE_LEN -> {
                    val len = r.readVarint().toInt()
                    featureStarts.add(r.pos)
                    featureEnds.add(r.pos + len)
                    r.pos += len
                }
                field == 3 && wire == WIRE_LEN -> keys.add(r.readString())
                field == 4 && wire == WIRE_LEN -> {
                    val len = r.readVarint().toInt()
                    values.add(decodeValue(buf, r.pos, r.pos + len))
                    r.pos += len
                }
                field == 5 && wire == WIRE_VARINT -> extent = r.readVarint().toInt()
                else -> r.skip(wire)
            }
        }
        if (name.isEmpty()) return
        if (extent <= 0) extent = 4096
        val scale = Tile.SIZE.toFloat() / extent
        val layerTag = Tag("layer", name)
        for (i in featureStarts.indices) {
            decodeFeature(buf, featureStarts[i], featureEnds[i], keys, values, layerTag, scale, sink)
        }
    }

    private fun decodeValue(buf: ByteArray, start: Int, end: Int): String {
        val r = PbReader(buf, start, end)
        var out = ""
        while (r.hasMore()) {
            val key = r.readVarint().toInt()
            val field = key ushr 3
            val wire = key and 7
            out = when {
                field == 1 && wire == WIRE_LEN -> r.readString()
                field == 2 && wire == WIRE_32 -> formatNumber(java.lang.Float.intBitsToFloat(r.readFixed32()).toDouble())
                field == 3 && wire == WIRE_64 -> formatNumber(java.lang.Double.longBitsToDouble(r.readFixed64()))
                field == 4 && wire == WIRE_VARINT -> r.readVarint().toString()
                field == 5 && wire == WIRE_VARINT -> r.readVarint().toString()
                field == 6 && wire == WIRE_VARINT -> {
                    val v = r.readVarint()
                    ((v ushr 1) xor -(v and 1L)).toString()
                }
                field == 7 && wire == WIRE_VARINT -> (r.readVarint() != 0L).toString()
                else -> {
                    r.skip(wire)
                    out
                }
            }
        }
        return out
    }

    /** Whole numbers print without ".0" so theme rules like admin_level="2" match. */
    private fun formatNumber(d: Double): String =
        if (d.isFinite() && d == Math.floor(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString() else d.toString()

    private fun decodeFeature(
        buf: ByteArray,
        start: Int,
        end: Int,
        keys: List<String>,
        values: List<String>,
        layerTag: Tag,
        scale: Float,
        sink: ITileDataSink
    ) {
        var type = 0
        var tagsStart = -1
        var tagsEnd = -1
        var geomStart = -1
        var geomEnd = -1
        val r = PbReader(buf, start, end)
        while (r.hasMore()) {
            val key = r.readVarint().toInt()
            val field = key ushr 3
            val wire = key and 7
            when {
                field == 2 && wire == WIRE_LEN -> {
                    val len = r.readVarint().toInt()
                    tagsStart = r.pos
                    tagsEnd = r.pos + len
                    r.pos += len
                }
                field == 3 && wire == WIRE_VARINT -> type = r.readVarint().toInt()
                field == 4 && wire == WIRE_LEN -> {
                    val len = r.readVarint().toInt()
                    geomStart = r.pos
                    geomEnd = r.pos + len
                    r.pos += len
                }
                else -> r.skip(wire)
            }
        }
        if (type < GEOM_POINT || type > GEOM_POLYGON || geomStart < 0) return

        val e = element
        e.clear()
        e.tags.clear()
        e.tags.add(layerTag)
        var fallbackName: String? = null
        var hasLocalName = false
        if (tagsStart >= 0) {
            val tr = PbReader(buf, tagsStart, tagsEnd)
            while (tr.hasMore()) {
                val ki = tr.readVarint().toInt()
                if (!tr.hasMore()) break
                val vi = tr.readVarint().toInt()
                val k = keys.getOrNull(ki) ?: continue
                val v = values.getOrNull(vi) ?: continue
                if (k.startsWith(Tag.KEY_NAME)) {
                    if (k.length == 4) {
                        fallbackName = v
                    } else if (k.length >= 7 && locale != null && !hasLocalName && k.substring(5) == locale) {
                        hasLocalName = true
                        e.tags.add(Tag(Tag.KEY_NAME, v, false))
                    }
                } else {
                    e.tags.add(Tag(k, v))
                }
            }
        }
        if (!hasLocalName && fallbackName != null) e.tags.add(Tag(Tag.KEY_NAME, fallbackName, false))

        if (decodeGeometry(buf, geomStart, geomEnd, type, scale, e)) sink.process(e)
    }

    /**
     * Geometry commands: MoveTo(1), LineTo(2), ClosePath(7), parameters zig-zag deltas.
     * Polygon rings with positive area (surveyor's formula, y down) are exteriors; negative
     * area rings are holes of the preceding exterior (MVT spec v2, section 4.3.4).
     */
    private fun decodeGeometry(buf: ByteArray, start: Int, end: Int, type: Int, scale: Float, e: MapElement): Boolean {
        val r = PbReader(buf, start, end)
        var x = 0
        var y = 0
        var cmd = 0
        var count = 0
        var any = false
        var hasExterior = false
        ringLen = 0
        while (r.hasMore()) {
            if (count == 0) {
                val ci = r.readVarint().toInt()
                cmd = ci and 7
                count = ci ushr 3
                if (cmd == CMD_CLOSE) {
                    if (type == GEOM_POLYGON && ringLen >= 6) {
                        val area = ringArea()
                        if (area > 0f) {
                            e.startPolygon()
                            emitRing(e)
                            hasExterior = true
                            any = true
                        } else if (area < 0f && hasExterior) {
                            e.startHole()
                            emitRing(e)
                        }
                    }
                    ringLen = 0
                    count = 0
                    continue
                }
                if (count == 0) continue
            }
            x += zigZag(r.readVarint())
            y += zigZag(r.readVarint())
            count--
            val px = x * scale
            val py = y * scale
            when (type) {
                GEOM_POINT -> {
                    e.startPoints()
                    e.addPoint(px, py)
                    any = true
                }
                GEOM_LINE -> {
                    if (cmd == CMD_MOVE) e.startLine()
                    e.addPoint(px, py)
                    any = true
                }
                else -> {
                    if (cmd == CMD_MOVE) ringLen = 0
                    appendRingPoint(px, py)
                }
            }
        }
        return any
    }

    private fun appendRingPoint(px: Float, py: Float) {
        if (ringLen + 2 > ringPts.size) ringPts = ringPts.copyOf(ringPts.size * 2)
        ringPts[ringLen++] = px
        ringPts[ringLen++] = py
    }

    private fun ringArea(): Float {
        var sum = 0.0
        val n = ringLen / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            sum += ringPts[i * 2].toDouble() * ringPts[j * 2 + 1] - ringPts[j * 2].toDouble() * ringPts[i * 2 + 1]
        }
        return sum.toFloat()
    }

    private fun emitRing(e: MapElement) {
        var i = 0
        while (i < ringLen) {
            e.addPoint(ringPts[i], ringPts[i + 1])
            i += 2
        }
    }

    private fun zigZag(v: Long): Int = ((v ushr 1) xor -(v and 1L)).toInt()

    private class PbReader(private val buf: ByteArray, var pos: Int, private val end: Int) {
        fun hasMore(): Boolean = pos < end

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (pos < end && shift < 64) {
                val b = buf[pos++].toInt()
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return result
        }

        fun readFixed32(): Int {
            var v = 0
            for (i in 0 until 4) v = v or ((buf[pos + i].toInt() and 0xFF) shl (8 * i))
            pos += 4
            return v
        }

        fun readFixed64(): Long {
            var v = 0L
            for (i in 0 until 8) v = v or ((buf[pos + i].toLong() and 0xFFL) shl (8 * i))
            pos += 8
            return v
        }

        fun readString(): String {
            val len = readVarint().toInt()
            val s = String(buf, pos, len, Charsets.UTF_8)
            pos += len
            return s
        }

        fun skip(wire: Int) {
            when (wire) {
                WIRE_VARINT -> readVarint()
                WIRE_64 -> pos += 8
                WIRE_LEN -> pos += readVarint().toInt()
                WIRE_32 -> pos += 4
                else -> pos = end
            }
        }
    }

    private companion object {
        const val TILE_LAYERS = 3
        const val WIRE_VARINT = 0
        const val WIRE_64 = 1
        const val WIRE_LEN = 2
        const val WIRE_32 = 5
        const val GEOM_POINT = 1
        const val GEOM_LINE = 2
        const val GEOM_POLYGON = 3
        const val CMD_MOVE = 1
        const val CMD_CLOSE = 7
    }
}
