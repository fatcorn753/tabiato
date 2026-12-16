package com.fatcorn753.tabiato.map

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** お店・場所の検索結果（または長押し調査の結果）。 */
data class PlaceResult(
    val name: String,
    val address: String,
    val categoryLabel: String?,
    val latitude: Double,
    val longitude: Double,
)

/**
 * OpenStreetMap 公式の Nominatim API を使った、API キー不要のお店・場所検索クライアント。
 */
object PlaceSearchClient {

    private const val USER_AGENT = "tabiato/0.2.0 (Android; https://github.com/fatcorn753/tabiato)"
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * キーワードで場所・お店を検索する。
     * @param viewbox 地図の表示範囲 `[west, south, east, north]`。指定するとその周辺を優先する。
     */
    suspend fun search(
        query: String,
        viewbox: DoubleArray? = null,
        limit: Int = 8,
    ): List<PlaceResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val urlStr = buildString {
            append("https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=$limit&q=$encoded")
            if (viewbox != null && viewbox.size == 4) {
                // viewbox=left,top,right,bottom (west,north,east,south)
                append("&viewbox=${viewbox[0]},${viewbox[3]},${viewbox[2]},${viewbox[1]}&bounded=0")
            }
        }
        val body = fetchText(urlStr) ?: return@withContext emptyList()
        parseSearchJson(body)
    }

    /** 緯度経度から住所・施設名を逆引きする（地図の長押し調査用）。 */
    suspend fun reverse(latitude: Double, longitude: Double): PlaceResult = withContext(Dispatchers.IO) {
        val urlStr =
            "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$latitude&lon=$longitude&zoom=18&addressdetails=1"
        val body = runCatching { fetchText(urlStr) }.getOrNull()
        if (body != null) {
            parseReverseJson(body, latitude, longitude)
        } else {
            PlaceResult(
                name = "選択した地点",
                address = "%.5f, %.5f".format(latitude, longitude),
                categoryLabel = null,
                latitude = latitude,
                longitude = longitude,
            )
        }
    }

    private fun fetchText(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept-Language", "ja,en;q=0.5")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseSearchJson(text: String): List<PlaceResult> {
        val arr = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull()
            ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            parsePlaceObject(obj, fallbackLat = null, fallbackLon = null)
        }
    }

    internal fun parseReverseJson(text: String, lat: Double, lon: Double): PlaceResult {
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        return obj?.let { parsePlaceObject(it, fallbackLat = lat, fallbackLon = lon) }
            ?: PlaceResult(
                name = "選択した地点",
                address = "%.5f, %.5f".format(lat, lon),
                categoryLabel = null,
                latitude = lat,
                longitude = lon,
            )
    }

    private fun parsePlaceObject(
        obj: JsonObject,
        fallbackLat: Double?,
        fallbackLon: Double?,
    ): PlaceResult? {
        val lat = obj["lat"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: fallbackLat ?: return null
        val lon = obj["lon"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: fallbackLon ?: return null

        val displayName = obj["display_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val rawName = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val name = when {
            rawName.isNotEmpty() -> rawName
            displayName.isNotEmpty() -> displayName.substringBefore(",").trim()
            else -> "選択した地点"
        }

        val type = obj["type"]?.jsonPrimitive?.contentOrNull
        val category = obj["category"]?.jsonPrimitive?.contentOrNull

        return PlaceResult(
            name = name,
            address = displayName.ifEmpty { "%.5f, %.5f".format(lat, lon) },
            categoryLabel = japaneseCategoryLabel(category, type),
            latitude = lat,
            longitude = lon,
        )
    }

    private fun japaneseCategoryLabel(category: String?, type: String?): String? = when (type) {
        "restaurant" -> "レストラン"
        "cafe" -> "カフェ"
        "fast_food" -> "ファストフード"
        "bar", "pub", "izakaya" -> "居酒屋・バー"
        "convenience" -> "コンビニ"
        "supermarket" -> "スーパー"
        "station", "halt" -> "駅"
        "bus_stop" -> "バス停"
        "park", "garden" -> "公園"
        "hotel", "hostel", "guest_house" -> "宿泊施設"
        "hospital", "clinic" -> "病院・クリニック"
        "pharmacy" -> "薬局"
        "school", "university", "college" -> "学校"
        "library" -> "図書館"
        "museum" -> "博物館・美術館"
        "attraction", "viewpoint" -> "観光スポット"
        "shrine", "temple", "place_of_worship" -> "神社・寺院"
        "parking" -> "駐車場"
        "fuel" -> "ガソリンスタンド"
        "bakery" -> "ベーカリー"
        "books" -> "書店"
        "mall", "department_store" -> "商業施設"
        else -> when (category) {
            "amenity" -> "施設"
            "shop" -> "お店"
            "tourism" -> "観光"
            "railway", "public_transport" -> "交通"
            "leisure" -> "レジャー"
            else -> null
        }
    }
}
