package com.x4r.nexcode.core.storage

import android.content.Context
import android.content.SharedPreferences
import com.x4r.nexcode.core.providers.ProviderConfig
import com.x4r.nexcode.core.providers.ProviderKind
import org.json.JSONArray
import org.json.JSONObject

/**
 * SharedPreferences persistence for provider configs (org.json, no new dep).
 * Only metadata is stored here (kind, base URL, model, key reference) —
 * the API key itself lives in the Keystore vault ([KeystoreProviderKeyVault]).
 */
class ProviderConfigStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConfigs(): List<ProviderConfig> {
        val raw = prefs.getString(CONFIGS_KEY, null) ?: return emptyList()
        return parseProviderConfigsJson(raw)
    }

    fun loadActiveId(): String? = prefs.getString(ACTIVE_ID_KEY, null)

    fun saveConfigs(configs: List<ProviderConfig>, activeId: String?) {
        val array = JSONArray()
        configs.forEach { config ->
            array.put(JSONObject().apply {
                put("id", config.id)
                put("kind", config.kind.name)
                put("displayName", config.displayName)
                put("baseUrl", config.baseUrl)
                put("model", config.model)
                if (config.keyRef != null) put("keyRef", config.keyRef)
            })
        }
        prefs.edit().putString(CONFIGS_KEY, array.toString()).putString(ACTIVE_ID_KEY, activeId).apply()
    }

    companion object {
        const val PREFS_NAME = "nexcode_provider_configs"
        const val CONFIGS_KEY = "configs"
        const val ACTIVE_ID_KEY = "active_id"
    }
}

/**
 * Pure JSON parsing for provider configs (0.9.9, L-06): each item is parsed
 * with its own [runCatching], so ONE corrupted entry is discarded instead of
 * wiping every provider. A malformed document as a whole still yields an
 * empty list (nothing salvageable to parse item by item).
 */
fun parseProviderConfigsJson(raw: String): List<ProviderConfig> {
    val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    return (0 until array.length()).mapNotNull { i ->
        runCatching {
            val obj = array.getJSONObject(i)
            providerConfigFromFields(
                mapOf(
                    "id" to obj.optString("id"),
                    "kind" to obj.optString("kind", ProviderKind.OPENAI_COMPATIBLE.name),
                    "displayName" to obj.optString("displayName"),
                    "baseUrl" to obj.optString("baseUrl"),
                    "model" to obj.optString("model"),
                    "keyRef" to if (obj.isNull("keyRef")) null else obj.optString("keyRef")
                )
            )
        }.getOrNull()
    }
}

/**
 * Pure per-item mapping (0.9.9, L-06): returns null for an unusable entry
 * (blank id, unknown kind) so the caller drops just that item. Kept free of
 * `org.json` so the discard rule is unit-testable on the JVM, where the
 * framework `org.json` classes are stubs.
 */
fun providerConfigFromFields(fields: Map<String, String?>): ProviderConfig? {
    val id = fields["id"].orEmpty()
    if (id.isBlank()) return null
    val kind = runCatching {
        ProviderKind.valueOf(fields["kind"] ?: ProviderKind.OPENAI_COMPATIBLE.name)
    }.getOrNull() ?: return null
    return ProviderConfig(
        id = id,
        kind = kind,
        displayName = fields["displayName"].orEmpty(),
        baseUrl = fields["baseUrl"].orEmpty(),
        model = fields["model"].orEmpty(),
        keyRef = fields["keyRef"]
    )
}
