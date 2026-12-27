package com.odininputmirror.domain.repository

import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.UserProfile

/**
 * What the user made for each controller: their profiles, at most one per layout (the same pad over
 * USB and Bluetooth can show two), and their remaps. Nothing derived is stored here.
 */
interface ProfileRepository {
    fun users(key: MappingKey): List<UserProfile>

    /**
     * Save [profile], replacing any profile of this controller for the same layout. The writes return
     * false when the stored record is from a newer version of the app and was left as it is.
     */
    fun saveUser(
        key: MappingKey,
        profile: UserProfile,
    ): Boolean

    /** Forget every user profile of this controller; the database or the firmware takes over. */
    fun clearUsers(key: MappingKey): Boolean

    fun remaps(key: MappingKey): Remaps

    fun saveRemaps(
        key: MappingKey,
        remaps: Remaps,
    ): Boolean
}
