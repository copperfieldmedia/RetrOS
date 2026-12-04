package org.retros.console.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.*
import org.json.JSONArray
import org.json.JSONObject
import org.retros.console.model.LibraryFolder
import org.retros.console.theme.ThemeSpec
private val Context.store by preferencesDataStore("retros_settings")
data class Settings(val onboarded: Boolean=false, val demo: Boolean=false, val theme: ThemeSpec=ThemeSpec(), val folders: List<LibraryFolder> = emptyList(), val values: Map<String,String> = emptyMap())
class SettingsRepository(context: Context) {
    private val store=context.store
    private val themeKey=stringPreferencesKey("theme")
    private fun savedTheme(p: Preferences) = p[themeKey]?.let { runCatching { ThemeSpec.parse(it) }.getOrNull() } ?: ThemeSpec()
    private fun optionValues(p: Preferences)=p.asMap().filter {it.key.name.startsWith("option_")}
        .mapKeys {it.key.name.removePrefix("option_")}.mapValues {it.value.toString()}
    val settings: Flow<Settings> = store.data.map { p ->
        val array=runCatching { JSONArray(p[stringPreferencesKey("folders")] ?: "[]") }.getOrDefault(JSONArray())
        Settings(p[booleanPreferencesKey("onboarded")] ?: false,p[booleanPreferencesKey("demo")] ?: false,
            savedTheme(p),
            (0 until array.length()).map { array.getJSONObject(it).let { o -> LibraryFolder(o.getString("uri"),o.getString("name"),o.optString("systemId","unknown")) } },
            optionValues(p))
    }
    suspend fun onboard(demo: Boolean) { store.edit { it[booleanPreferencesKey("onboarded")]=true; it[booleanPreferencesKey("demo")]=demo } }
    suspend fun guideStep(step: Int?) {
        store.edit { prefs ->
            prefs[booleanPreferencesKey("onboarded")] = true
            val key = stringPreferencesKey("option_setup_guide_step")
            if (step == null) prefs.remove(key) else prefs[key] = step.toString()
        }
    }
    suspend fun theme(theme: ThemeSpec) { store.edit { it[themeKey]=theme.json() } }
    suspend fun editTheme(change: (ThemeSpec) -> ThemeSpec) {
        store.edit { prefs ->
            prefs[themeKey] = change(savedTheme(prefs)).json()
        }
    }
    suspend fun compareAndSetTheme(revision: String,theme: ThemeSpec) {store.edit {values->
        val key=stringPreferencesKey("theme");val current=ThemeSpec.parse(values[key] ?: ThemeSpec().json()).json()
        require(org.retros.console.transfer.TransferProtocol.digest(current.toByteArray())==revision) {"Theme changed on the console. Reload it before saving."}
        values[key]=theme.json()
    }}
    suspend fun option(key: String,value: String) { store.edit { it[stringPreferencesKey("option_$key")]=value } }
    suspend fun clearOption(key: String): Map<String,String> =
        optionValues(store.edit { it.remove(stringPreferencesKey("option_$key")) })
    suspend fun updateOption(key: String,change: (String?)->String) {
        store.edit { values->val preference=stringPreferencesKey("option_$key");values[preference]=change(values[preference]) }
    }
    suspend fun folders(folders: List<LibraryFolder>) { store.edit { it[stringPreferencesKey("folders")]=JSONArray().apply { folders.forEach { f -> put(JSONObject().put("uri",f.uri).put("name",f.name).put("systemId",f.systemId)) } }.toString() } }
    suspend fun regrantFolder(old: String,new: String) {store.edit {p ->
        val entries=JSONArray(p[stringPreferencesKey("folders")] ?: "[]")
        for(i in 0 until entries.length())entries.getJSONObject(i).let {if(it.getString("uri")==old)it.put("uri",new)}
        p[stringPreferencesKey("folders")]=entries.toString()
        for(name in listOf("rom_library","transfer_folder")) {val key=stringPreferencesKey("option_$name");if(p[key]==old)p[key]=new}
    }}
    suspend fun romLibrary(folder: LibraryFolder,receiving: Boolean) {store.edit {p ->
        val old=JSONArray(p[stringPreferencesKey("folders")] ?: "[]")
        val updated=JSONArray()
        var existing: JSONObject?=null
        if(p[stringPreferencesKey("option_rom_library")]==folder.uri)
            for(index in 0 until old.length())old.getJSONObject(index).takeIf {it.getString("uri")==folder.uri}?.let {existing=it}
        for(index in 0 until old.length())old.getJSONObject(index).takeIf {it.getString("uri")!=folder.uri}?.let(updated::put)
        updated.put(existing ?: JSONObject().put("uri",folder.uri).put("name",folder.name).put("systemId","unknown"))
        p[stringPreferencesKey("folders")]=updated.toString()
        p[stringPreferencesKey("option_rom_library")]=folder.uri
        if(receiving)p[stringPreferencesKey("option_transfer_folder")]=folder.uri
        p[booleanPreferencesKey("onboarded")]=true
    }}
}
