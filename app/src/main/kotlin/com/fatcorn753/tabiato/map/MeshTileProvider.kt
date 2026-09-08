package com.fatcorn753.tabiato.map

import android.graphics.Bitmap
import com.google.android.gms.maps.model.Tile
import com.google.android.gms.maps.model.TileProvider
import com.fatcorn753.tabiato.mesh.MeshRasterizer
import com.fatcorn753.tabiato.mesh.VisitedCellIndex
import java.io.ByteArrayOutputStream

/**
 * 地図SDKと自作の描画をつなぐ薄い層。
 *
 * ピクセルを塗る計算は [MeshRasterizer] が全部やっていて、そちらは Android にも
 * 地図SDKにも一切依存していない。ここがやるのは
 * 「int の配列を地図が受け取れる PNG に詰め替える」ことだけ。
 * だから地図を Google Maps から別のものへ差し替えても、書き直すのはこのファイルだけで済む。
 */
class MeshTileProvider(
    private val rasterizer: MeshRasterizer,
    private val currentIndex: () -> VisitedCellIndex,
) : TileProvider {

    override fun getTile(x: Int, y: Int, zoom: Int): Tile {
        val pixels = rasterizer.rasterize(currentIndex(), x, y, zoom, TILE_SIZE)
        // 塗るものが無いタイルは画像を作らない。まだ行っていない地域を大量に映しても負荷が増えない。
            ?: return TileProvider.NO_TILE

        val bitmap = Bitmap.createBitmap(pixels, TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream(TILE_SIZE * 8).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        bitmap.recycle()
        return Tile(TILE_SIZE, TILE_SIZE, bytes)
    }

    companion object {
        const val TILE_SIZE = 256
    }
}
