package com.fatcorn753.tabiato.photo

import com.fatcorn753.tabiato.mesh.MeshGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.abs
import kotlin.math.floor

class PhotoMeshResolverTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /**
     * ExifInterfaceが読み書きできる最小構成の1x1ピクセルJPEGファイルを作る。
     * GPS情報が無いプレーンな写真を表す。
     *
     * 注意: androidx.exifinterface の書き込みAPI(setAttribute/saveAttributes)は内部で
     * android.util.Pair を new しているが、Robolectric無しのJVM単体テストでは
     * "mockable android.jar"(testOptions.unitTests.isReturnDefaultValues=true) 上で
     * そのコンストラクタが no-op スタブになり、フィールドが初期化されず NullPointerException になる
     * (実際に確認済み: `guessDataFormat` 内の `new Pair<>(...)` で first が null になる)。
     * そのため、このテストではEXIFのGPS IFDバイト列を自前で組み立てて写真ファイルに埋め込み、
     * 読み取り側(ExifInterface#getLatLong = PhotoMeshResolver.readLatLon)だけをExifInterface経由で検証する。
     */
    private fun createJpegFile(name: String): java.io.File {
        val file = tempFolder.newFile(name)
        file.writeBytes(MINIMAL_JPEG_BYTES)
        return file
    }

    /** GPS位置情報(EXIF APP1セグメント)を埋め込んだ最小JPEGファイルを作る。 */
    private fun createJpegFileWithGps(name: String, lat: Double, lon: Double): java.io.File {
        val file = tempFolder.newFile(name)
        val exifApp1Segment = buildGpsExifApp1Segment(lat, lon)
        // SOI(先頭2バイト)の直後に自前のExif APP1セグメントを挿入する。
        val bytes = MINIMAL_JPEG_BYTES.copyOfRange(0, 2) +
            exifApp1Segment +
            MINIMAL_JPEG_BYTES.copyOfRange(2, MINIMAL_JPEG_BYTES.size)
        file.writeBytes(bytes)
        return file
    }

    @Test
    fun `GPS情報つきの写真から緯度経度を往復で読み取れる`() {
        val file = createJpegFileWithGps("with_gps.jpg", 35.681236, 139.767125)

        val latLong = PhotoMeshResolver.readLatLon(file)

        assertEquals(35.681236, latLong!![0], 1e-4)
        assertEquals(139.767125, latLong[1], 1e-4)
    }

    @Test
    fun `南半球・西経の写真でも緯度経度を正しく読み取れる`() {
        val file = createJpegFileWithGps("sydney.jpg", -33.868820, 151.209290)

        val latLong = PhotoMeshResolver.readLatLon(file)

        assertEquals(-33.868820, latLong!![0], 1e-4)
        assertEquals(151.209290, latLong[1], 1e-4)
    }

    @Test
    fun `GPS情報が無い写真では緯度経度がnullになる`() {
        val file = createJpegFile("no_gps.jpg")

        assertNull(PhotoMeshResolver.readLatLon(file))
    }

    @Test
    fun `写真のマス番号がMeshGridの計算結果と一致する`() {
        val file = createJpegFileWithGps("tokyo.jpg", 35.681236, 139.767125)

        val meshGrid = MeshGrid()
        val expected = meshGrid.cellOf(35.681236, 139.767125)

        assertEquals(expected, PhotoMeshResolver.cellOf(file, meshGrid))
    }

    @Test
    fun `GPS情報が無い写真ではマス番号もnullになる`() {
        val file = createJpegFile("no_gps_cell.jpg")

        assertNull(PhotoMeshResolver.cellOf(file))
    }

    @Test
    fun `resolveで写真ファイルとマス番号がまとめて得られる`() {
        val file = createJpegFileWithGps("resolve.jpg", 43.068564, 141.350857)

        val result = PhotoMeshResolver.resolve(file)

        assertEquals(file, result.file)
        assertEquals(MeshGrid().cellOf(43.068564, 141.350857), result.cell)
    }

    @Test
    fun `resolveでGPS情報が無い写真はcellがnullになる`() {
        val file = createJpegFile("resolve_no_gps.jpg")

        val result = PhotoMeshResolver.resolve(file)

        assertEquals(file, result.file)
        assertNull(result.cell)
    }

    private companion object {
        /**
         * ExifInterfaceが読み書きできる最小構成の1x1ピクセルJPEG(SOI, APP0, DQT, SOF0, DHT x4, SOS, EOI)。
         * 実際にこのテストクラスの各テストを実行して読み書きできることを確認済み。
         */
        private const val MINIMAL_JPEG_HEX = "FFD8FFE000104A46494600010101004800480000FFDB004300FFDB0043010" +
            "FFC0001108000100010301220002110103110111" +
            "FFC4001F0000010501010101010100000000000000000102030405060708090A0BFFC400B5100002010303020403050504" +
            "040000017D01020300041105122131410613516107227114328191A1082342B1C11552D1F02433627282090A16171819" +
            "1A25262728292A3435363738393A434445464748494A535455565758595A636465666768696A737475767778797A8384" +
            "85868788898A92939495969798999AA2A3A4A5A6A7A8A9AAB2B3B4B5B6B7B8B9BAC2C3C4C5C6C7C8C9CAD2D3D4D5D6D7D8" +
            "D9DAE1E2E3E4E5E6E7E8E9EAF1F2F3F4F5F6F7F8F9FA" +
            "FFC4001F0100030101010101010101010000000000000102030405060708090A0BFFC400B51100020102040403040705" +
            "040400010277000102031104052131061241510761711322328108144291A1B1C109233352F0156272D10A162434E125" +
            "F11718191A262728292A35363738393A434445464748494A535455565758595A636465666768696A737475767778797A8" +
            "2838485868788898A92939495969798999AA2A3A4A5A6A7A8A9AAB2B3B4B5B6B7B8B9BAC2C3C4C5C6C7C8C9CAD2D3D4D5" +
            "D6D7D8D9DAE2E3E4E5E6E7E8E9EAF2F3F4F5F6F7F8F9FA" +
            "FFDA000C03010002110311003F00F7FA28A2802FFFD9"

        val MINIMAL_JPEG_BYTES: ByteArray = MINIMAL_JPEG_HEX
            .chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

        /** 度の絶対値を「度・分・秒」の有理数(分子, 分母)3組に変換する。EXIF GPS座標の表現形式。 */
        private fun degreeMinuteSecondRationals(value: Double): List<Pair<Long, Long>> {
            val absValue = abs(value)
            val degrees = floor(absValue).toLong()
            val minutesFull = (absValue - degrees) * 60.0
            val minutes = floor(minutesFull).toLong()
            val secondsFull = (minutesFull - minutes) * 60.0
            val secondsNumerator = Math.round(secondsFull * 1_000_000.0)
            return listOf(degrees to 1L, minutes to 1L, secondsNumerator to 1_000_000L)
        }

        /**
         * 緯度経度を持つEXIF(TIFF)バイナリを組み立て、JPEGのAPP1(Exif)セグメントとして返す。
         * IFD0 → GPS IFD という最小限のTIFF構造を、リトルエンディアンで手組みする。
         */
        private fun buildGpsExifApp1Segment(lat: Double, lon: Double): ByteArray {
            val buffer = ArrayList<Byte>()

            fun u16(v: Int) {
                buffer.add((v and 0xFF).toByte())
                buffer.add(((v shr 8) and 0xFF).toByte())
            }
            fun u32(v: Long) {
                buffer.add((v and 0xFF).toByte())
                buffer.add(((v shr 8) and 0xFF).toByte())
                buffer.add(((v shr 16) and 0xFF).toByte())
                buffer.add(((v shr 24) and 0xFF).toByte())
            }
            fun patchU32(pos: Int, v: Long) {
                buffer[pos] = (v and 0xFF).toByte()
                buffer[pos + 1] = ((v shr 8) and 0xFF).toByte()
                buffer[pos + 2] = ((v shr 16) and 0xFF).toByte()
                buffer[pos + 3] = ((v shr 24) and 0xFF).toByte()
            }

            // TIFFヘッダ(リトルエンディアン)
            buffer.add('I'.code.toByte())
            buffer.add('I'.code.toByte())
            u16(42)
            u32(8) // IFD0の開始オフセット

            // IFD0: GPS IFDへのポインタのみを持つ1エントリ
            u16(1)
            u16(0x8825) // GPSInfoIFDPointer
            u16(4) // LONG
            u32(1)
            val gpsIfdOffsetPos = buffer.size
            u32(0) // 後で実際のオフセットに書き換える
            u32(0) // 次のIFDなし

            patchU32(gpsIfdOffsetPos, buffer.size.toLong())

            val latRef = if (lat >= 0) "N" else "S"
            val lonRef = if (lon >= 0) "E" else "W"
            val latRationals = degreeMinuteSecondRationals(lat)
            val lonRationals = degreeMinuteSecondRationals(lon)

            // GPS IFD: Ref(緯度/経度) + 値(緯度/経度) の4エントリ
            u16(4)

            u16(0x0001); u16(2); u32(2) // GPSLatitudeRef (ASCII, 'N'/'S' + NUL)
            buffer.add(latRef[0].code.toByte()); buffer.add(0); buffer.add(0); buffer.add(0)

            u16(0x0002); u16(5); u32(3) // GPSLatitude (RATIONAL x3)
            val latDataOffsetPos = buffer.size
            u32(0)

            u16(0x0003); u16(2); u32(2) // GPSLongitudeRef (ASCII, 'E'/'W' + NUL)
            buffer.add(lonRef[0].code.toByte()); buffer.add(0); buffer.add(0); buffer.add(0)

            u16(0x0004); u16(5); u32(3) // GPSLongitude (RATIONAL x3)
            val lonDataOffsetPos = buffer.size
            u32(0)

            u32(0) // 次のIFDなし

            patchU32(latDataOffsetPos, buffer.size.toLong())
            for ((numerator, denominator) in latRationals) {
                u32(numerator)
                u32(denominator)
            }

            patchU32(lonDataOffsetPos, buffer.size.toLong())
            for ((numerator, denominator) in lonRationals) {
                u32(numerator)
                u32(denominator)
            }

            val tiffBytes = buffer.toByteArray()
            val exifHeader = byteArrayOf(
                'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0,
            )
            val app1Payload = exifHeader + tiffBytes
            val app1Length = app1Payload.size + 2 // 長さフィールド自身も含む

            val segment = ArrayList<Byte>()
            segment.add(0xFF.toByte())
            segment.add(0xE1.toByte())
            segment.add(((app1Length shr 8) and 0xFF).toByte())
            segment.add((app1Length and 0xFF).toByte())
            segment.addAll(app1Payload.toList())
            return segment.toByteArray()
        }
    }
}
