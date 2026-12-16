package com.fatcorn753.tabiato.photo

import androidx.exifinterface.media.ExifInterface
import com.fatcorn753.tabiato.mesh.MeshGrid
import java.io.File
import java.io.InputStream

/**
 * 写真ファイルと、そこから求めたメッシュのマス番号の組。
 * GPS情報が無い写真では [cell] が null になる。
 */
data class PhotoMeshLocation(val file: File, val cell: Long?)

/**
 * 位置情報つき写真を地図上にピン表示する機能のためのデータ層。
 *
 * 写真ファイルのEXIFから緯度経度を読み取り、[MeshGrid] のマス番号に変換する。
 */
object PhotoMeshResolver {

    /**
     * 写真ファイルのEXIFから緯度経度を読み取る。
     * 戻り値は [緯度, 経度] の順。GPS情報が無い写真では null を返す。
     */
    fun readLatLon(file: File): DoubleArray? = ExifInterface(file.absolutePath).latLong

    /**
     * [InputStream]（MediaStore の ContentResolver など）から EXIF の緯度経度を読み取る。
     * GPS情報が無い写真では null を返す。
     */
    fun readLatLon(inputStream: InputStream): DoubleArray? = ExifInterface(inputStream).latLong

    /**
     * 写真ファイルが属するメッシュのマス番号。
     * GPS情報が無ければ null を返す。
     */
    fun cellOf(file: File, meshGrid: MeshGrid = MeshGrid()): Long? {
        val latLong = readLatLon(file) ?: return null
        return meshGrid.cellOf(latLong[0], latLong[1])
    }

    /** [InputStream] から直接メッシュのマス番号を求める。 */
    fun cellOf(inputStream: InputStream, meshGrid: MeshGrid = MeshGrid()): Long? {
        val latLong = readLatLon(inputStream) ?: return null
        return meshGrid.cellOf(latLong[0], latLong[1])
    }

    /** 写真ファイル → マス番号 をまとめて求める。 */
    fun resolve(file: File, meshGrid: MeshGrid = MeshGrid()): PhotoMeshLocation =
        PhotoMeshLocation(file, cellOf(file, meshGrid))
}
