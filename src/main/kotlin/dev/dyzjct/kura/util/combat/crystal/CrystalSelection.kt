package dev.dyzjct.kura.util.combat.crystal

import dev.dyzjct.kura.util.combat.crystal.CrystalData.BreakCandidate
import dev.dyzjct.kura.util.combat.crystal.CrystalData.PlaceCandidate

object CrystalSelection {
    @JvmStatic
    fun pickTieredPlace(
        places: MutableList<PlaceCandidate>,
        lethalOn: Boolean,
        lethalBalance: Float,
        lethalMaxSelf: Float,
        safeRange: Float,
        safeThreshold: Float
    ) {
        if (places.isEmpty()) return

        val max = places[0]
        var chosen: PlaceCandidate? = null

        if (lethalOn) {
            for (c in places) {
                val d = c.damage()
                if (d.target() - (c.target()?.total() ?: Float.MAX_VALUE) <= lethalBalance) continue
                if (d.self() > lethalMaxSelf) continue
                if (chosen == null || d.self() < chosen.damage().self()) chosen = c
            }
        }

        if (chosen == null && safeRange > 0.0f) {
            for (c in places) {
                val d = c.damage()
                if (max.damage().target() - d.target() > safeRange) continue
                if (max.damage().self() - d.self() < safeThreshold) continue
                if (chosen == null || d.self() < chosen.damage().self()) chosen = c
            }
        }

        if (chosen != null) {
            val idx = places.indexOf(chosen)
            if (idx > 0) {
                places.removeAt(idx)
                places.add(0, chosen)
            }
        }
    }

    @JvmStatic
    fun pickTieredBreak(
        breaks: MutableList<BreakCandidate>,
        lethalOn: Boolean,
        lethalBalance: Float,
        lethalMaxSelf: Float,
        safeRange: Float,
        safeThreshold: Float
    ) {
        if (breaks.isEmpty()) return

        val max = breaks[0]
        var chosen: BreakCandidate? = null

        if (lethalOn) {
            for (c in breaks) {
                val d = c.damage()
                if (d.target() - (c.target()?.total() ?: Float.MAX_VALUE) <= lethalBalance) continue
                if (d.self() > lethalMaxSelf) continue
                if (chosen == null || d.self() < chosen.damage().self()) chosen = c
            }
        }

        if (chosen == null && safeRange > 0.0f) {
            for (c in breaks) {
                val d = c.damage()
                if (max.damage().target() - d.target() > safeRange) continue
                if (max.damage().self() - d.self() < safeThreshold) continue
                if (chosen == null || d.self() < chosen.damage().self()) chosen = c
            }
        }

        if (chosen != null) {
            val idx = breaks.indexOf(chosen)
            if (idx > 0) {
                breaks.removeAt(idx)
                breaks.add(0, chosen)
            }
        }
    }
}
