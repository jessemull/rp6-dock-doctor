package com.odininputmirror.data

import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.protocol.BindingRow

/** A binding table as the daemon's config wants it, each control's kind as its wire number. */
internal fun ControllerMapping.configBindingRows(): List<BindingRow> =
    bindings.map { b ->
        BindingRow(
            b.source.kind.wire,
            b.source.code,
            b.source.direction,
            b.target.kind.wire,
            b.target.code,
            b.target.direction,
        )
    }
