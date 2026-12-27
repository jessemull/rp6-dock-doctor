package com.odininputmirror.data

import android.content.Context
import android.content.SharedPreferences
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.repository.MappingRepository

internal class AndroidMappingRepository(
    private val prefs: SharedPreferences,
) : MappingRepository {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
    )

    override fun get(key: MappingKey): ControllerMapping {
        prefs.getString(keyOf(key), null)?.let { return parseMapping(it) }
        val model = key.model()
        if (model != key) return parseMapping(prefs.getString(keyOf(model), null))
        return parseMapping(null)
    }

    override fun clear(key: MappingKey) {
        // The flag goes with the mapping it describes: a cleared pad re-seeds as if never seen.
        prefs
            .edit()
            .remove(keyOf(key))
            .remove(seededKeyOf(key))
            .apply()
    }

    override fun isSeeded(key: MappingKey): Boolean =
        prefs.getBoolean(seededKeyOf(key), false) ||
            (key.model() != key && prefs.getBoolean(seededKeyOf(key.model()), false))

    // Namespaced so a controller's mapping can never collide with the mirror's own settings, which
    // share this preferences file.
    private fun keyOf(key: MappingKey) = "$KEY_MAPPING_PREFIX${key.value}"

    private fun seededKeyOf(key: MappingKey) = "${KEY_MAPPING_PREFIX}seeded_${key.value}"
}
