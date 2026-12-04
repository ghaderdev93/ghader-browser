package com.ghader.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Stable GeckoView storage namespaces for named browser profiles. */
internal object ProfileContexts {
    private const val STORE_KEY = "gecko_profiles_v1"
    private const val ACTIVE_KEY = "gecko_active_profile_v1"
    private const val DEFAULT_ID = "ghader-profile-default"
    internal data class Profile(val id: String, val name: String)

    @Synchronized
    fun load(context: Context): List<Profile> {
        val profiles = runCatching {
            val array = JSONArray(SecureStorage.getString(context, STORE_KEY, "[]"))
            List(array.length()) { i ->
                val item = array.getJSONObject(i)
                Profile(item.getString("id"), item.getString("name"))
            }.filter { it.id.isNotBlank() && it.name.isNotBlank() }
        }.getOrDefault(emptyList()).toMutableList()
        if (profiles.none { it.id == DEFAULT_ID }) {
            profiles.add(0, Profile(DEFAULT_ID, "الافتراضي"))
            persist(context, profiles)
        }
        return profiles
    }

    fun activeId(context: Context): String {
        val profiles = load(context)
        val saved = context.getSharedPreferences("ghader_browser_settings", Context.MODE_PRIVATE)
            .getString(ACTIVE_KEY, DEFAULT_ID)
        return profiles.firstOrNull { it.id == saved }?.id ?: DEFAULT_ID
    }

    fun activeContextId(context: Context): String = activeId(context)

    @Synchronized
    fun create(context: Context, name: String): Profile {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Profile name must not be blank" }
        val profiles = load(context).toMutableList()
        require(profiles.none { it.name.equals(clean, ignoreCase = true) }) {
            "يوجد ملف تصفح بهذا الاسم"
        }
        val profile = Profile("ghader-" + UUID.randomUUID().toString(), clean)
        profiles.add(profile)
        persist(context, profiles)
        return profile
    }

    fun select(context: Context, id: String): Boolean {
        if (load(context).none { it.id == id }) return false
        return context.getSharedPreferences("ghader_browser_settings", Context.MODE_PRIVATE)
            .edit().putString(ACTIVE_KEY, id).commit()
    }

    private fun persist(context: Context, profiles: List<Profile>) {
        val array = JSONArray()
        profiles.forEach { p -> array.put(JSONObject().put("id", p.id).put("name", p.name)) }
        SecureStorage.putString(context, STORE_KEY, array.toString())
    }
}
