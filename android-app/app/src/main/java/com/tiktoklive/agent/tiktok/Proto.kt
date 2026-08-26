package com.tiktoklive.agent.tiktok

import java.io.ByteArrayOutputStream

/**
 * قارئ protobuf الحد الأدنى (صيغة السلك القياسية) — يكفي لفك رسائل تيك توك
 * دون الحاجة لمولّد أكواد أو مكتبات ثقيلة.
 */
class ProtoReader(private val data: ByteArray) {

    var pos: Int = 0
        private set

    fun isAtEnd(): Boolean = pos >= data.size

    /** يقرأ وسم الحقل؛ يرجع 0 عند النهاية */
    fun readTag(): Int {
        if (pos >= data.size) return 0
        return readVarint().toInt()
    }

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (pos >= data.size) throw IllegalStateException("varint: نهاية غير متوقعة")
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
            if (shift >= 64) throw IllegalStateException("varint أطول من 64 بت")
        }
    }

    fun readLengthDelimited(): ByteArray {
        val len = readVarint().toInt()
        if (len < 0 || pos + len > data.size) throw IllegalStateException("طول رسالة غير صالح")
        val out = data.copyOfRange(pos, pos + len)
        pos += len
        return out
    }

    fun readString(): String = String(readLengthDelimited(), Charsets.UTF_8)

    fun readBool(): Boolean = readVarint() != 0L

    fun readInt32(): Int = readVarint().toInt()

    fun readInt64(): Long = readVarint()

    /** تجاوز حقل غير مطلوب حسب نوع السلك */
    fun skip(wireType: Int) {
        when (wireType) {
            0 -> readVarint()
            1 -> pos += 8
            2 -> readLengthDelimited()
            5 -> pos += 4
            3 -> {
                // مجموعة (بداية/نهاية) — نستهلكها حتى نهايتها
                while (true) {
                    val tag = readTag()
                    if (tag == 0) break
                    val wt = tag and 7
                    if (wt == 4) break
                    skip(wt)
                }
            }
            else -> throw IllegalStateException("نوع سلك غير معروف: $wireType")
        }
    }
}

/**
 * كاتب protobuf الحد الأدنى — يكفي لبناء إطارات:
 * الإقرار (ack)، النبض (hb)، ودخول الغرفة (im_enter_room).
 */
class ProtoWriter {

    private val out = ByteArrayOutputStream()

    private fun writeRawVarint(value: Long) {
        var v = value
        while (true) {
            if (v and 0x7FL.inv() == 0L) {
                out.write(v.toInt())
                return
            }
            out.write((v.toInt() and 0x7F) or 0x80)
            v = v ushr 7
        }
    }

    private fun writeTag(field: Int, wireType: Int) {
        writeRawVarint(((field shl 3) or wireType).toLong())
    }

    fun varint(field: Int, value: Long): ProtoWriter {
        writeTag(field, 0)
        writeRawVarint(value)
        return this
    }

    fun string(field: Int, value: String): ProtoWriter {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeTag(field, 2)
        writeRawVarint(bytes.size.toLong())
        out.write(bytes)
        return this
    }

    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        writeTag(field, 2)
        writeRawVarint(value.size.toLong())
        out.write(value)
        return this
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}
