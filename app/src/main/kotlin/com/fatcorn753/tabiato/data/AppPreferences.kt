package com.fatcorn753.tabiato.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.fatcorn753.tabiato.mesh.RenderMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "tabiato_prefs")

/** 位置情報の取得モード。普段使いの省電力と、散歩・旅行時の高精度を切り替えられる。 */
enum class TrackingMode(val label: String, val description: String) {
    BALANCED("省電力", "約30秒・30mごと（普段の常時記録向け）"),
    HIGH_ACCURACY("高精度", "約5秒・10mごと（散歩や旅行で細かく記録）"),
}

/** 地図の背景タイプ（すべて API キー不要）。 */
enum class MapStyleType(val label: String) {
    OSM("標準"),
    GSI_PALE("淡色"),
    GSI_PHOTO("航空写真"),
}

/** メッシュの塗り色プリセット（RGB、不透明度は固定 0x80）。 */
enum class MeshColorPreset(val label: String, val argb: Int, val previewArgb: Int) {
    MINT("ミント", 0x804FC3A1.toInt(), 0xFF4FC3A1.toInt()),
    OCEAN("オーシャン", 0x803B82F6.toInt(), 0xFF3B82F6.toInt()),
    AMBER("アンバー", 0x80F59E0B.toInt(), 0xFFF59E0B.toInt()),
    CORAL("コーラル", 0x80F43F5E.toInt(), 0xFFF43F5E.toInt()),
    VIOLET("バイオレット", 0x808B5CF6.toInt(), 0xFF8B5CF6.toInt()),
}

/** アプリ全体の設定スナップショット。 */
data class UserSettings(
    val trackingEnabled: Boolean = false,
    val trackingMode: TrackingMode = TrackingMode.BALANCED,
    val renderMode: RenderMode = RenderMode.FILL,
    val mapStyle: MapStyleType = MapStyleType.OSM,
    val meshColor: MeshColorPreset = MeshColorPreset.MINT,
    val fogOpacity: Float = 0.7f,
    val showPhotoPins: Boolean = true,
)

class AppPreferences(private val context: Context) {

    val settings: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            trackingEnabled = prefs[KEY_TRACKING_ENABLED] ?: false,
            trackingMode = enumOrDefault(prefs[KEY_TRACKING_MODE], TrackingMode.BALANCED),
            renderMode = enumOrDefault(prefs[KEY_RENDER_MODE], RenderMode.FILL),
            mapStyle = enumOrDefault(prefs[KEY_MAP_STYLE], MapStyleType.OSM),
            meshColor = enumOrDefault(prefs[KEY_MESH_COLOR], MeshColorPreset.MINT),
            fogOpacity = (prefs[KEY_FOG_OPACITY] ?: 0.7f).coerceIn(0.35f, 0.92f),
            showPhotoPins = prefs[KEY_SHOW_PHOTO_PINS] ?: true,
        )
    }

    suspend fun currentSettings(): UserSettings = settings.first()

    suspend fun setTrackingEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_TRACKING_ENABLED] = enabled }
    }

    suspend fun setTrackingMode(mode: TrackingMode) {
        context.dataStore.edit { it[KEY_TRACKING_MODE] = mode.name }
    }

    suspend fun setRenderMode(mode: RenderMode) {
        context.dataStore.edit { it[KEY_RENDER_MODE] = mode.name }
    }

    suspend fun setMapStyle(style: MapStyleType) {
        context.dataStore.edit { it[KEY_MAP_STYLE] = style.name }
    }

    suspend fun setMeshColor(preset: MeshColorPreset) {
        context.dataStore.edit { it[KEY_MESH_COLOR] = preset.name }
    }

    suspend fun setFogOpacity(opacity: Float) {
        context.dataStore.edit { it[KEY_FOG_OPACITY] = opacity.coerceIn(0.35f, 0.92f) }
    }

    suspend fun setShowPhotoPins(show: Boolean) {
        context.dataStore.edit { it[KEY_SHOW_PHOTO_PINS] = show }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
        if (name == null) default else runCatching { enumValueOf<T>(name) }.getOrDefault(default)

    companion object {
        private val KEY_TRACKING_ENABLED = booleanPreferencesKey("tracking_enabled")
        private val KEY_TRACKING_MODE = stringPreferencesKey("tracking_mode")
        private val KEY_RENDER_MODE = stringPreferencesKey("render_mode")
        private val KEY_MAP_STYLE = stringPreferencesKey("map_style")
        private val KEY_MESH_COLOR = stringPreferencesKey("mesh_color")
        private val KEY_FOG_OPACITY = floatPreferencesKey("fog_opacity")
        private val KEY_SHOW_PHOTO_PINS = booleanPreferencesKey("show_photo_pins")
    }
}
