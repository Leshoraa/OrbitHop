/*
 * Copyright (C) 2026 FioRed OS - Created by Fioren (Leshoraa)
 */
package com.leshoraa.orbithop.model

import kotlin.math.cos
import kotlin.math.sin

enum class BodyType(val isHazard: Boolean, val hasRing: Boolean) {
    TERRAN(isHazard = false, hasRing = false),
    ICE_WORLD(isHazard = false, hasRing = false),
    GAS_GIANT(isHazard = false, hasRing = true),
    LAVA_WORLD(isHazard = false, hasRing = false),
    STAR(isHazard = true, hasRing = false),
    BLACK_HOLE(isHazard = true, hasRing = true),
    WORMHOLE(isHazard = false, hasRing = true)
}

/**
 * CelestialBody - Physical and visual state of a single 3D cosmic body.
 *
 * Includes optional orbital motion, mini-moon satellite, and thermal
 * instability countdown so planets fracture if the runner lingers too long.
 */
class CelestialBody(
    val id: Int,
    val type: BodyType,
    val anchorX: Float,
    val anchorY: Float,
    var orbitRadius: Float,
    var orbitSpeed: Float,
    var orbitPhase: Float,
    val baseRadius: Float,
    val baseMass: Float,
    val spinSpeed: Float,
    val primaryColor: FloatArray,
    val secondaryColor: FloatArray,
    val rimColor: FloatArray,
    val ringTiltDeg: Float = 24f,
    val hasMoon: Boolean = false,
    val isUnstable: Boolean = false
) {
    var x: Float = anchorX
    var y: Float = anchorY
    var vx: Float = 0f
    var vy: Float = 0f
    var spinAngle: Float = 0f
    var moonAngle: Float = orbitPhase
    var isVisited: Boolean = false
    var isSlingshotAwarded: Boolean = false
    var stabilityTimer: Float = 0f
    /* Remaining planetary integrity [1.0 -> 0.0] under Roche tidal stripping. */
    var massFraction: Float = 1.0f

    val radius: Float
        get() = baseRadius * (0.08f + 0.92f * massFraction)

    val mass: Float
        get() = baseMass * massFraction

    val instabilityFraction: Float
        get() = if (isUnstable) (stabilityTimer / 3.4f).coerceIn(0f, 1f) else 0f

    init {
        updatePosition(0f)
    }

    fun updatePosition(dt: Float) {
        val prevX = x
        val prevY = y
        orbitPhase += orbitSpeed * dt
        spinAngle += spinSpeed * dt
        moonAngle += 1.45f * dt
        if (orbitRadius > 0.001f) {
            x = anchorX + cos(orbitPhase.toDouble()).toFloat() * orbitRadius
            y = anchorY + sin(orbitPhase.toDouble()).toFloat() * orbitRadius * 0.42f
        } else {
            x = anchorX
            y = anchorY
        }
        if (dt > 0.0001f) {
            vx = (x - prevX) / dt
            vy = (y - prevY) / dt
        }
    }
}

class StarShard(
    var x: Float,
    var y: Float,
    var phase: Float,
    var isCollected: Boolean = false
)
