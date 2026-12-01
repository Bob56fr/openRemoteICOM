// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 RF-DIY.COM
package com.rfdiy.openremotetrxlan.logic.cluster

import com.rfdiy.openremotetrxlan.logic.ClusterStatus

/** Âge court des écrans du cluster (« 12 s », « 3 min », « 2 h »). */
internal object ClusterStatusAge {
    fun court(secondes: Double): String = ClusterStatus.shortAge(secondes) ?: "?"
}
