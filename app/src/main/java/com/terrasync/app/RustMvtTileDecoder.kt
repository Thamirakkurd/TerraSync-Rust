package com.terrasync.app

import org.oscim.core.MapElement
import org.oscim.core.Tag
import org.oscim.core.Tile
import org.oscim.tiling.ITileDataSink
import org.oscim.tiling.source.ITileDecoder
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Online-map tile reader that does the protobuf work in Rust (rust-core/src/mvt_decode.rs)
 * and only builds VTM map elements here. Same output as [MvtTileDecoder], which stays as the
 * fallback when the native library is missing or a tile cannot be read.
 *
 * Each distinct key/value pair becomes one shared [Tag] per tile (tags are immutable), so the
 * string interning VTM's theme matching needs happens once per pair instead of once per feature.
 */
class RustMvtTileDecoder(private val locale: String?) : ITileDecoder {

    private val fallback = MvtTileDecoder(locale)
    private val element = MapElement()

    override fun decode(tile: Tile, sink: ITileDataSink, input: InputStream): Boolean {
        val bytes = try {
            input.readBytes()
        } catch (_: Throwable) {
            return false
        }
        val payload = RustCoreBridge.decodeMvt(bytes, locale, Tile.SIZE)
            ?: return fallback.decode(tile, sink, ByteArrayInputStream(bytes))
        return try {
            emit(payload, sink)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun emit(payload: ByteArray, sink: ITileDataSink) {
        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        if (bb.int != MAGIC) throw IllegalStateException("bad tile payload")
        val nStrings = bb.int
        val stringBytes = bb.int
        val nInts = bb.int
        val nFloats = bb.int
        val nFeatures = bb.int

        val lengths = IntArray(nStrings)
        bb.asIntBuffer().get(lengths)
        var off = HEADER_BYTES + nStrings * 4
        val strings = arrayOfNulls<String>(nStrings)
        for (i in 0 until nStrings) {
            strings[i] = String(payload, off, lengths[i], Charsets.UTF_8)
            off += lengths[i]
        }
        var pos = HEADER_BYTES + nStrings * 4 + ((stringBytes + 3) and 3.inv())
        val ints = IntArray(nInts)
        bb.position(pos)
        bb.asIntBuffer().get(ints)
        pos += nInts * 4
        val floats = FloatArray(nFloats)
        bb.position(pos)
        bb.asFloatBuffer().get(floats)

        val tagCache = HashMap<Long, Tag>(512)
        val e = element
        var ii = 0
        var fi = 0
        repeat(nFeatures) {
            ii++ // geometry type: the parts below carry it
            val nTags = ints[ii++]
            e.clear()
            e.tags.clear()
            repeat(nTags) {
                val k = ints[ii++]
                val v = ints[ii++]
                val cacheKey = (k.toLong() shl 32) or (v.toLong() and 0xFFFFFFFFL)
                val tag = tagCache.getOrPut(cacheKey) {
                    val key = strings[k]!!
                    // Names are nearly all different: keep them out of the intern table, as before.
                    if (key == Tag.KEY_NAME) Tag(Tag.KEY_NAME, strings[v], false) else Tag(key, strings[v])
                }
                e.tags.add(tag)
            }
            val nParts = ints[ii++]
            repeat(nParts) {
                val kind = ints[ii++]
                val n = ints[ii++]
                when (kind) {
                    PART_POINTS -> e.startPoints()
                    PART_LINE -> e.startLine()
                    PART_POLYGON -> e.startPolygon()
                    else -> e.startHole()
                }
                repeat(n) {
                    e.addPoint(floats[fi], floats[fi + 1])
                    fi += 2
                }
            }
            sink.process(e)
        }
    }

    private companion object {
        const val MAGIC = 0x3154564D // "MVT1"
        const val HEADER_BYTES = 24
        const val PART_POINTS = 0
        const val PART_LINE = 1
        const val PART_POLYGON = 2
    }
}
