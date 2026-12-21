package org.sgss.videoplayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class PlaybackPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("sgss_video_prefs", Context.MODE_PRIVATE)

    fun savePosition(key: String, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0L) return
        val editor = prefs.edit()
        if (positionMs < 3000L || positionMs >= (durationMs * 0.96).toLong()) {
            editor.remove("pos_$key")
        } else {
            editor.putLong("pos_$key", positionMs)
        }
        editor.apply()
    }

    fun getPosition(key: String): Long = prefs.getLong("pos_$key", 0L)

    fun getSortOrder(): SortOrder {
        val name = prefs.getString("sort_order", SortOrder.DATE_DESC.name) ?: SortOrder.DATE_DESC.name
        return SortOrder.entries.firstOrNull { it.name == name } ?: SortOrder.DATE_DESC
    }

    fun setSortOrder(order: SortOrder) {
        prefs.edit().putString("sort_order", order.name).apply()
    }

    fun getScaleOrdinal(defaultOrdinal: Int): Int = prefs.getInt("scale_mode", defaultOrdinal)

    fun setScaleOrdinal(ordinal: Int) {
        prefs.edit().putInt("scale_mode", ordinal).apply()
    }

    fun getSavedDrives(): List<SavedDrive> {
        val raw = prefs.getString("saved_saf_drives", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val u = obj.optString("uri")
                    val l = obj.optString("label")
                    if (u.isNotBlank()) add(SavedDrive(u, l.ifBlank { "External Drive" }))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addSavedDrive(uriString: String, label: String) {
        val list = getSavedDrives().filterNot { it.uriString == uriString }.toMutableList()
        list.add(SavedDrive(uriString, label.ifBlank { "External Drive" }))
        persistDrives(list)
    }

    fun removeSavedDrive(uriString: String) {
        val list = getSavedDrives().filterNot { it.uriString == uriString }
        persistDrives(list)
    }

    private fun persistDrives(list: List<SavedDrive>) {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(JSONObject().apply {
                put("uri", d.uriString)
                put("label", d.label)
            })
        }
        prefs.edit().putString("saved_saf_drives", arr.toString()).apply()
    }
}
