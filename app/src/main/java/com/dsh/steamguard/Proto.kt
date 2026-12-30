package com.dsh.steamguard

import java.io.ByteArrayOutputStream

/** Minimal protobuf wire-format writer used by Steam's auth WebAPI. */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun writeRawVarint(value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
    }

    private fun tag(field: Int, wireType: Int) {
        writeRawVarint(((field shl 3) or wireType).toLong())
    }

    fun writeVarint(field: Int, value: Long): ProtoWriter {
        tag(field, 0)
        writeRawVarint(value)
        return this
    }

    fun writeBool(field: Int, value: Boolean): ProtoWriter = writeVarint(field, if (value) 1 else 0)

    fun writeUint64(field: Int, value: Long): ProtoWriter = writeVarint(field, value)

    fun writeString(field: Int, value: String): ProtoWriter =
        writeBytes(field, value.toByteArray(Charsets.UTF_8))

    fun writeBytes(field: Int, value: ByteArray): ProtoWriter {
        tag(field, 2)
        writeRawVarint(value.size.toLong())
        out.write(value)
        return this
    }

    fun writeFixed64(field: Int, value: Long): ProtoWriter {
        tag(field, 1)
        var v = value
        repeat(8) {
            out.write((v and 0xFF).toInt())
            v = v ushr 8
        }
        return this
    }

    fun writeFloat(field: Int, value: Float): ProtoWriter {
        tag(field, 5)
        val bits = java.lang.Float.floatToRawIntBits(value)
        repeat(4) { i -> out.write((bits ushr (8 * i)) and 0xFF) }
        return this
    }

    fun writeMessage(field: Int, block: ProtoWriter.() -> Unit): ProtoWriter {
        val w = ProtoWriter().apply(block)
        return writeBytes(field, w.toByteArray())
    }
}

class ProtoField(
    val number: Int,
    val wireType: Int,
    val varint: Long?,
    val bytes: ByteArray?
) {
    fun asString(): String = String(bytes ?: ByteArray(0), Charsets.UTF_8)
    fun asInt(): Long = varint ?: 0L
    fun asBool(): Boolean = (varint ?: 0L) != 0L

    fun asFixed64(): Long {
        val b = bytes ?: return 0L
        var v = 0L
        for (i in 7 downTo 0) {
            v = (v shl 8) or ((b.getOrNull(i) ?: 0).toLong() and 0xFF)
        }
        return v
    }

    fun asFloat(): Float {
        val b = bytes ?: return 0f
        var bits = 0
        for (i in 3 downTo 0) {
            bits = (bits shl 8) or ((b.getOrNull(i)?.toInt() ?: 0) and 0xFF)
        }
        return java.lang.Float.intBitsToFloat(bits)
    }
}

class ProtoReader(private val data: ByteArray) {
    private var pos = 0

    private fun readByte(): Int {
        if (pos >= data.size) throw IllegalArgumentException("protobuf truncated")
        return data[pos++].toInt() and 0xFF
    }

    private fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            val b = readByte()
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
            if (shift > 63) throw IllegalArgumentException("protobuf varint too long")
        }
    }

    private fun readFixed(n: Int): ByteArray {
        if (n > data.size - pos) throw IllegalArgumentException("protobuf fixed truncated")
        val b = data.copyOfRange(pos, pos + n)
        pos += n
        return b
    }

    fun readRemainingVarints(): List<Long> {
        val out = ArrayList<Long>()
        while (pos < data.size) out.add(readVarint())
        return out
    }

    fun readAll(): List<ProtoField> {
        val out = ArrayList<ProtoField>()
        while (pos < data.size) {
            val key = readVarint()
            val field = (key ushr 3).toInt()
            val wire = (key and 7L).toInt()
            when (wire) {
                0 -> out.add(ProtoField(field, wire, readVarint(), null))
                1 -> out.add(ProtoField(field, wire, null, readFixed(8)))
                2 -> {
                    val len = readVarint().toInt()
                    if (len < 0 || len > data.size - pos) throw IllegalArgumentException("protobuf length")
                    out.add(ProtoField(field, wire, null, readFixed(len)))
                }
                5 -> out.add(ProtoField(field, wire, null, readFixed(4)))
                else -> throw IllegalArgumentException("protobuf wire type $wire")
            }
        }
        return out
    }

    fun readMap(): Map<Int, ProtoField> = readAll().associateBy { it.number }
}
