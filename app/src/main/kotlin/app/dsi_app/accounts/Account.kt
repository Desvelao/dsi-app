package app.dsi_app.accounts

import org.json.JSONArray
import org.json.JSONObject

/** One DSI workspace: its own folder, index database, identity and refresh settings. */
data class Account(
    val id: String,
    val name: String,
    val colorIndex: Int,
    val folderUri: String,
    val refreshHours: Int = 12,
    val wifiOnly: Boolean = false,
    val notify: Boolean = true,
) {
    val letter: String get() = name.trim().firstOrNull()?.uppercase() ?: "?"
    val dbName: String get() = "dsi-$id.db"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("color", colorIndex).put("folder", folderUri)
        .put("refreshHours", refreshHours).put("wifiOnly", wifiOnly).put("notify", notify)

    companion object {
        fun fromJson(o: JSONObject) = Account(
            id = o.getString("id"), name = o.getString("name"), colorIndex = o.optInt("color", 0),
            folderUri = o.getString("folder"), refreshHours = o.optInt("refreshHours", 12),
            wifiOnly = o.optBoolean("wifiOnly", false), notify = o.optBoolean("notify", true),
        )

        fun listToJson(list: List<Account>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(s: String?): List<Account> {
            if (s.isNullOrBlank()) return emptyList()
            val a = JSONArray(s)
            return (0 until a.length()).map { fromJson(a.getJSONObject(it)) }
        }
    }
}
