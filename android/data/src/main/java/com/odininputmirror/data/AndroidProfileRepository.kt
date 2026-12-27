package com.odininputmirror.data

import android.content.Context
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.UserProfile
import com.odininputmirror.domain.repository.ProfileRepository

internal class AndroidProfileRepository(
    context: Context,
) : ProfileRepository {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // Every write is read-modify-write of one record, so concurrent writers (supervisor migrating,
    // the wizard saving) are serialised here rather than trusted to take turns.
    private val lock = Any()

    override fun users(key: MappingKey): List<UserProfile> = read(key).users

    override fun saveUser(
        key: MappingKey,
        profile: UserProfile,
    ) = update(key) { it.withUser(profile) }

    override fun clearUsers(key: MappingKey) = update(key) { it.copy(users = emptyList(), lost = 0) }

    override fun remaps(key: MappingKey): Remaps = read(key).remaps

    override fun saveRemaps(
        key: MappingKey,
        remaps: Remaps,
    ) = update(key) { it.withRemaps(remaps) }

    // A record exists once anything was written, and migration writes one even when nothing moved.
    // A pad also counts as migrated when only the older model-wide record exists.
    override fun isMigrated(key: MappingKey): Boolean =
        prefs.contains(keyOf(key)) || (key.model() != key && prefs.contains(keyOf(key.model())))

    override fun markMigrated(
        key: MappingKey,
        lost: Int,
    ) = update(key) { it.copy(lost = lost) }

    override fun migrationLost(key: MappingKey): Int = read(key).lost

    private fun read(key: MappingKey): ProfileRecord {
        prefs.getString(keyOf(key), null)?.let { return ProfileCodec.decode(it) }
        val model = key.model()
        if (model != key) {
            prefs.getString(keyOf(model), null)?.let { return ProfileCodec.decode(it) }
        }
        return ProfileCodec.decode(null)
    }

    private fun update(
        key: MappingKey,
        change: (ProfileRecord) -> ProfileRecord,
    ) {
        synchronized(lock) {
            prefs.edit().putString(keyOf(key), ProfileCodec.encode(change(read(key)))).commit()
        }
    }

    private fun keyOf(key: MappingKey) = "$KEY_PROFILE_PREFIX${key.value}"
}
