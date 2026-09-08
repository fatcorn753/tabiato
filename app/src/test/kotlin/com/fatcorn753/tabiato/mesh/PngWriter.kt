package com.fatcorn753.tabiato.mesh

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * 最小限の PNG 書き出し。
 *
 * Android のユニットテストは android.jar に対してコンパイルされるので java.awt / ImageIO が使えない。
 * PNG 自体は「zlib で固めた走査線」だけの単純な形式なので、java.util.zip だけで書ける。
 * これなら同じコードが端末上でも動く（書き出し機能を後でアプリに入れるときそのまま使える）。
 */
object PngWriter {

    fun write(file: File, width: Int, height: Int, argb: IntArray) {
        require(argb.size >= width * height) { "ピクセル数が足りない" }

        // 各行の先頭にフィルタ種別のバイト(0=フィルタなし)を置き、RGBA を並べる。
        val raw = ByteArray(height * (1 + width * 4))
        var i = 0
        for (y in 0 until height) {
            raw[i++] = 0
            for (x in 0 until width) {
                val c = argb[y * width + x]
                raw[i++] = ((c shr 16) and 0xFF).toByte() // R
                raw[i++] = ((c shr 8) and 0xFF).toByte()  // G
                raw[i++] = (c and 0xFF).toByte()          // B
                raw[i++] = ((c ushr 24) and 0xFF).toByte() // A
            }
        }

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        val ihdr = ByteArrayOutputStream().apply {
            writeInt(width)
            writeInt(height)
            write(8)  // ビット深度
            write(6)  // カラータイプ 6 = RGBA
            write(0)  // 圧縮方式
            write(0)  // フィルタ方式
            write(0)  // インターレースなし
        }.toByteArray()
        out.writeChunk("IHDR", ihdr)
        out.writeChunk("IDAT", deflate(raw))
        out.writeChunk("IEND", ByteArray(0))

        file.writeBytes(out.toByteArray())
    }

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream(data.size / 2)
        val buf = ByteArray(64 * 1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeInt(v: Int) {
        write((v ushr 24) and 0xFF)
        write((v ushr 16) and 0xFF)
        write((v ushr 8) and 0xFF)
        write(v and 0xFF)
    }

    private fun ByteArrayOutputStream.writeChunk(type: String, data: ByteArray) {
        writeInt(data.size)
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        write(typeBytes)
        write(data)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }
        writeInt(crc.value.toInt())
    }
}
