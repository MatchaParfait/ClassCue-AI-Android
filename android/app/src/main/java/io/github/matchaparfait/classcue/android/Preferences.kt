package io.github.matchaparfait.classcue.android

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

private val Context.classcuePreferences by preferencesDataStore("classcue-preferences")
class Preferences(private val context: Context) {
    fun get(): JSONObject = runBlocking {
        val p = context.classcuePreferences.data.first()
        JSONObject().put("onboardingDone", p[booleanPreferencesKey("onboardingDone")] ?: false)
            .put("copyVideos", p[booleanPreferencesKey("copyVideos")] ?: false)
            .put("subtitleSize", p[intPreferencesKey("subtitleSize")] ?: 22)
    }
    fun save(data: JSONObject) = runBlocking {
        context.classcuePreferences.edit { p ->
            for (key in listOf("onboardingDone", "copyVideos")) if (data.has(key)) {
                require(data.get(key) is Boolean) { "设置类型无效" }
                p[booleanPreferencesKey(key)] = data.getBoolean(key)
            }
            if (data.has("subtitleSize")) p[intPreferencesKey("subtitleSize")] = data.getInt("subtitleSize").coerceIn(16, 40)
        }
    }
}
