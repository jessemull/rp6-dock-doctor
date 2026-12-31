package com.odininputmirror.data

import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.Layout
import com.odininputmirror.domain.profile.ResolvedProfile

/** Everything the setup screens need to know about one controller, from one read of it. */
class PadReading(
    val faceLink: FaceLink,
    /** How it plays with no remaps, or null when it could not be read. */
    val meaning: ControllerMeaning?,
    /** The capability sets of the node it is read through. */
    val layout: Layout?,
    /** The profile a push would use for it now. */
    val profile: ResolvedProfile?,
)
