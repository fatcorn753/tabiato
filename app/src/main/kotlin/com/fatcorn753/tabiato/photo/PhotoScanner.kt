package com.fatcorn753.tabiato.photo

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.fatcorn753.tabiato.data.FootprintRepository
import com.fatcorn753.tabiato.data.PhotoPinEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 写真スキャンの進行状況と最終結果。 */
data class PhotoScanResult(
    val scannedCount: Int,
    val totalCount: Int,
    val matchedWithGps: Int,
    val newCellsAdded: Int,
)

/**
 * 端末内の写真を MediaStore 経由でスキャンし、EXIF 位置情報から
 * 写真ピンと訪問済みメッシュを一括登録する。
 */
object PhotoScanner {

    /** 写真の EXIF 位置情報を読むために必要な権限一覧。 */
    fun requiredPermissions(): Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }
    }.toTypedArray()

    fun hasPhotoPermissions(context: Context): Boolean {
        val readPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val hasRead = ContextCompat.checkSelfPermission(context, readPerm) == PackageManager.PERMISSION_GRANTED
        val hasMediaLoc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return hasRead && hasMediaLoc
    }

    suspend fun scanAndImport(
        context: Context,
        repository: FootprintRepository,
        onProgress: (PhotoScanResult) -> Unit = {},
    ): PhotoScanResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED,
        )
        val sortOrder = "${MediaStore.Images.Media.DATE_TAKEN} DESC"
        val pins = ArrayList<PhotoPinEntity>()

        var scanned = 0
        var total = 0
        var matched = 0

        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            sortOrder,
        )?.use { cursor ->
            total = cursor.count
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val takenCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)

            while (cursor.moveToNext()) {
                scanned++
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: ""
                val dateTaken = cursor.getLong(takenCol)
                val dateAddedSec = cursor.getLong(addedCol)
                val timestamp = if (dateTaken > 0L) dateTaken else dateAddedSec * 1000L

                val baseUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                val readUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.setRequireOriginal(baseUri)
                } else {
                    baseUri
                }

                val latLon = runCatching {
                    resolver.openInputStream(readUri)?.use { stream ->
                        PhotoMeshResolver.readLatLon(stream)
                    }
                }.getOrNull()

                if (latLon != null && latLon.size == 2) {
                    val lat = latLon[0]
                    val lon = latLon[1]
                    if (lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)) {
                        matched++
                        pins += PhotoPinEntity(
                            contentUri = baseUri.toString(),
                            latitude = lat,
                            longitude = lon,
                            cellKey = repository.grid.cellOf(lat, lon),
                            takenAt = timestamp,
                            displayName = name,
                        )
                    }
                }

                if (scanned % 25 == 0 || scanned == total) {
                    onProgress(PhotoScanResult(scanned, total, matched, 0))
                }
            }
        }

        val addedCells = if (pins.isNotEmpty()) repository.importPhotoPins(pins) else 0
        val finalResult = PhotoScanResult(scanned, total, matched, addedCells)
        onProgress(finalResult)
        finalResult
    }
}
