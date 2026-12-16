package com.fatcorn753.tabiato.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.util.LruCache
import com.fatcorn753.tabiato.mesh.MeshGrid
import com.fatcorn753.tabiato.mesh.MeshRasterizer
import com.fatcorn753.tabiato.mesh.MeshStyle
import com.fatcorn753.tabiato.mesh.VisitedCellIndex
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh

/**
 * osmdroid の地図上に [MeshRasterizer] のタイルを直接描くオーバーレイ。
 *
 * 画面に見えている範囲のタイルだけをオンデマンドで描画して [LruCache] に保持するため、
 * マスが数十万個あってもスクロール・ズームが滑らかで、スタイル変更時も即座に切り替わる。
 */
class MeshMapOverlay(
    private val grid: MeshGrid,
) : Overlay() {

    private var index: VisitedCellIndex = VisitedCellIndex.EMPTY
    private var style: MeshStyle = MeshStyle()
    private var rasterizer: MeshRasterizer = MeshRasterizer(grid, style)

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val topLeftPx = Point()
    private val bottomRightPx = Point()
    private val dstRect = Rect()

    // 256x256 ARGB_8888 は 1 枚あたり 256KB。64 枚 = 約 16MB で画面全体を余裕でカバーできる。
    private val cache = object : LruCache<Long, TileCacheEntry>(64) {}

    fun update(newIndex: VisitedCellIndex, newStyle: MeshStyle): Boolean {
        if (newIndex === index && newStyle == style) return false
        index = newIndex
        style = newStyle
        rasterizer = MeshRasterizer(grid, newStyle)
        cache.evictAll()
        return true
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val box = mapView.boundingBox ?: return
        val tileZoom = mapView.zoomLevelDouble.roundToInt().coerceIn(2, 19)
        val n = 1 shl tileZoom

        val minTx = lonToTileX(box.lonWest, tileZoom).coerceIn(0, n - 1)
        val maxTx = lonToTileX(box.lonEast, tileZoom).coerceIn(0, n - 1)
        val minTy = latToTileY(box.latNorth, tileZoom).coerceIn(0, n - 1)
        val maxTy = latToTileY(box.latSouth, tileZoom).coerceIn(0, n - 1)

        // 異常に広い範囲（世界地図を極端に引いたとき等）で描画が重くならないよう上限を設ける。
        if ((maxTx - minTx + 1).toLong() * (maxTy - minTy + 1).toLong() > 144L) return

        val projection = mapView.projection
        for (tx in minTx..maxTx) {
            val west = tileXToLon(tx, tileZoom)
            val east = tileXToLon(tx + 1, tileZoom)
            for (ty in minTy..maxTy) {
                val entry = getOrRenderTile(tx, ty, tileZoom)
                val bmp = entry.bitmap ?: continue

                val north = tileYToLat(ty, tileZoom)
                val south = tileYToLat(ty + 1, tileZoom)
                projection.toPixels(GeoPoint(north, west), topLeftPx)
                projection.toPixels(GeoPoint(south, east), bottomRightPx)

                dstRect.set(topLeftPx.x, topLeftPx.y, bottomRightPx.x, bottomRightPx.y)
                if (dstRect.width() > 0 && dstRect.height() > 0) {
                    canvas.drawBitmap(bmp, null, dstRect, paint)
                }
            }
        }
    }

    private fun getOrRenderTile(tx: Int, ty: Int, zoom: Int): TileCacheEntry {
        val key = packTileKey(zoom, tx, ty)
        cache.get(key)?.let { return it }

        val pixels = rasterizer.rasterize(index, tx, ty, zoom, TILE_SIZE)
        val entry = if (pixels == null) {
            TileCacheEntry.EMPTY
        } else {
            TileCacheEntry(Bitmap.createBitmap(pixels, TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888))
        }
        cache.put(key, entry)
        return entry
    }

    private fun packTileKey(zoom: Int, x: Int, y: Int): Long =
        (zoom.toLong() shl 48) or ((x.toLong() and 0xFFFFFFL) shl 24) or (y.toLong() and 0xFFFFFFL)

    private fun lonToTileX(lon: Double, zoom: Int): Int =
        floor((lon + 180.0) / 360.0 * (1 shl zoom)).toInt()

    private fun latToTileY(lat: Double, zoom: Int): Int {
        val clamped = lat.coerceIn(-MeshGrid.MAX_LATITUDE, MeshGrid.MAX_LATITUDE)
        val s = sin(clamped * PI / 180.0)
        return floor((0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * (1 shl zoom)).toInt()
    }

    private fun tileXToLon(x: Int, zoom: Int): Double =
        x.toDouble() / (1 shl zoom) * 360.0 - 180.0

    private fun tileYToLat(y: Int, zoom: Int): Double {
        val n = PI - 2.0 * PI * y.toDouble() / (1 shl zoom)
        return 180.0 / PI * atan(sinh(n))
    }

    private class TileCacheEntry(val bitmap: Bitmap?) {
        companion object {
            val EMPTY = TileCacheEntry(null)
        }
    }

    companion object {
        const val TILE_SIZE = 256
    }
}
