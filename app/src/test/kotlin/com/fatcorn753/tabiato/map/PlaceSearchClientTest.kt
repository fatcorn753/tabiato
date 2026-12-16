package com.fatcorn753.tabiato.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceSearchClientTest {

    @Test
    fun `Nominatim検索結果JSONから店名・住所・日本語カテゴリ・座標を抽出できる`() {
        val sample = """
            [
              {
                "lat": "35.681236",
                "lon": "139.767125",
                "name": "東京駅",
                "display_name": "東京駅, 丸の内一丁目, 千代田区, 東京都, 日本",
                "category": "railway",
                "type": "station"
              },
              {
                "lat": "35.6595",
                "lon": "139.7004",
                "name": "",
                "display_name": "カフェ・ド・渋谷, 宇田川町, 渋谷区, 東京都",
                "category": "amenity",
                "type": "cafe"
              }
            ]
        """.trimIndent()

        val results = PlaceSearchClient.parseSearchJson(sample)
        assertEquals(2, results.size)
        assertEquals("東京駅", results[0].name)
        assertEquals("駅", results[0].categoryLabel)
        assertEquals(35.681236, results[0].latitude, 1e-6)

        assertEquals("カフェ・ド・渋谷", results[1].name)
        assertEquals("カフェ", results[1].categoryLabel)
    }

    @Test
    fun `逆ジオコーディングJSONと不正JSONを安全に処理できる`() {
        val sample = """
            {
              "lat": "35.710063",
              "lon": "139.810700",
              "name": "東京スカイツリー",
              "display_name": "東京スカイツリー, 押上一丁目, 墨田区, 東京都",
              "category": "tourism",
              "type": "attraction"
            }
        """.trimIndent()

        val place = PlaceSearchClient.parseReverseJson(sample, 35.71, 139.81)
        assertEquals("東京スカイツリー", place.name)
        assertEquals("観光スポット", place.categoryLabel)

        val fallback = PlaceSearchClient.parseReverseJson("not-json", 35.0, 135.0)
        assertEquals("選択した地点", fallback.name)
        assertTrue(PlaceSearchClient.parseSearchJson("not-json").isEmpty())
    }
}
