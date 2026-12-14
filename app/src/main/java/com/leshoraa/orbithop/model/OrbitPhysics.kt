/*
 * Copyright (C) 2026 FioRed OS - Created by Fioren (Leshoraa)
 */
package com.leshoraa.orbithop.model

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * OrbitPhysics - N-body Velocity Verlet gravity engine with active mid-air
 * phase boost, gyro lateral thrust, unstable planets, star shards, wormhole
 * warps, and particle burst physics.
 */
class OrbitPhysics {

    enum class Phase { READY, GROUNDED, AIRBORNE, GAME_OVER }

    enum class EventType { LAUNCH, BOOST, LANDED, SHARD, SLINGSHOT, WARP, GAME_OVER, RESET }

    data class Event(
        val type: EventType,
        val score: Int,
        val combo: Int,
        val label: String
    )

    companion object {
        const val GRAVITY_CONST = 16.0f
        const val SOFTENING_SQ = 0.35f
        const val PLAYER_RADIUS = 0.24f
        const val MIN_JUMP_SPEED = 8.6f
        const val MAX_JUMP_SPEED = 14.2f
        const val TRAIL_CAPACITY = 48
        const val PREVIEW_STEPS = 30
        const val MAX_PARTICLES = 64
    }

    val bodies = ArrayList<CelestialBody>(20)
    val shards = ArrayList<StarShard>(24)

    var phase: Phase = Phase.READY
        private set

    var playerX: Float = 0f
        private set
    var playerY: Float = 0f
        private set
    var playerVx: Float = 0f
        private set
    var playerVy: Float = 0f
        private set

    var groundedBody: CelestialBody? = null
        private set
    var surfaceAngle: Float = (PI * 0.5).toFloat()
        private set
    var runnerAngularSpeed: Float = 1.65f
        private set

    var isCharging: Boolean = false
        private set
    var chargeLevel: Float = 0f
        private set
    var canMidAirBoost: Boolean = false
        private set
    var warpTimer: Float = 0f
        private set
    /* Smooth relativistic time dilation factor (1.0 normal -> 0.48 near Gargantua). */
    var timeDilation: Float = 1.0f
        private set

    var cameraX: Float = 0f
        private set
    var cameraY: Float = 1.6f
        private set
    var cameraZoom: Float = 1.0f
        private set
    var cameraShake: Float = 0f
        private set

    /* Normalized lateral tilt input [-1, 1] from GyroParallax for mid-air steering. */
    @Volatile
    var steerInputX: Float = 0f

    var score: Int = 0
        private set
    var combo: Int = 0
        private set
    var bestScore: Int = 0
    var elapsedTime: Float = 0f
        private set
    var gameOverReason: String = ""
        private set

    val trailX = FloatArray(TRAIL_CAPACITY)
    val trailY = FloatArray(TRAIL_CAPACITY)
    var trailCount: Int = 0
        private set

    val previewX = FloatArray(PREVIEW_STEPS)
    val previewY = FloatArray(PREVIEW_STEPS)
    var previewCount: Int = 0
        private set

    /* Zero-allocation N-body particle & tidal plasma streak pool. */
    val partX = FloatArray(MAX_PARTICLES)
    val partY = FloatArray(MAX_PARTICLES)
    val partVx = FloatArray(MAX_PARTICLES)
    val partVy = FloatArray(MAX_PARTICLES)
    val partLife = FloatArray(MAX_PARTICLES)
    val partSize = FloatArray(MAX_PARTICLES)
    val partR = FloatArray(MAX_PARTICLES)
    val partG = FloatArray(MAX_PARTICLES)
    val partB = FloatArray(MAX_PARTICLES)
    private var nextParticleIdx = 0

    private val rng = Random()
    private var nextBodyId = 1
    private var highestSpawnY = 0f
    private var airborneTime = 0f
    private var launchBodyId = -1
    private var trailTimer = 0f
    private var tidalTimer = 0f
    private val accelScratch = FloatArray(2)
    private var onEvent: ((Event) -> Unit)? = null

    fun setEventListener(listener: (Event) -> Unit) {
        onEvent = listener
    }

    fun reset() {
        bodies.clear()
        shards.clear()
        for (i in 0 until MAX_PARTICLES) partLife[i] = 0f
        nextBodyId = 1
        score = 0
        combo = 0
        elapsedTime = 0f
        airborneTime = 0f
        warpTimer = 0f
        timeDilation = 1.0f
        cameraShake = 0f
        isCharging = false
        chargeLevel = 0f
        canMidAirBoost = false
        trailCount = 0
        previewCount = 0
        launchBodyId = -1
        gameOverReason = ""

        val (home1, home2, homeRim) = paletteFor(BodyType.TERRAN)
        val home = CelestialBody(
            id = nextBodyId++,
            type = BodyType.TERRAN,
            anchorX = 0f,
            anchorY = 0f,
            orbitRadius = 0.22f,
            orbitSpeed = 0.35f,
            orbitPhase = 0f,
            baseRadius = 1.24f,
            baseMass = 7.0f,
            spinSpeed = 0.58f,
            primaryColor = home1,
            secondaryColor = home2,
            rimColor = homeRim,
            hasMoon = true
        ).apply { isVisited = true }
        bodies.add(home)

        /* Hand-crafted Interstellar opening vista with realistic scale variety & Roche clearance:
         * Miller's World (medium), Colossal Saturnian Giant (huge), Scorched Tidal Lava World
         * actively inspiraling & disintegrating into Gargantua Black Hole. */
        val (bh1, bh2, bhrim) = paletteFor(BodyType.BLACK_HOLE)
        val garg = CelestialBody(
            id = nextBodyId++,
            type = BodyType.BLACK_HOLE,
            anchorX = -2.65f,
            anchorY = 3.95f,
            orbitRadius = 0f,
            orbitSpeed = 0f,
            orbitPhase = 0f,
            baseRadius = 0.82f,
            baseMass = 15.5f,
            spinSpeed = 1.2f,
            primaryColor = bh1,
            secondaryColor = bh2,
            rimColor = bhrim,
            ringTiltDeg = -14f
        )
        bodies.add(garg)

        val (g1, g2, grim) = paletteFor(BodyType.GAS_GIANT)
        bodies.add(
            CelestialBody(
                id = nextBodyId++,
                type = BodyType.GAS_GIANT,
                anchorX = 2.45f,
                anchorY = 5.65f,
                orbitRadius = 0.42f,
                orbitSpeed = 0.28f,
                orbitPhase = 0.6f,
                baseRadius = 1.54f,
                baseMass = 10.5f,
                spinSpeed = 0.52f,
                primaryColor = g1,
                secondaryColor = g2,
                rimColor = grim,
                ringTiltDeg = 20f,
                hasMoon = true
            )
        )

        /* Scorched tidally-heated molten dwarf world actively losing mass & inspiraling into Gargantua. */
        val (d1, d2, drim) = paletteFor(BodyType.LAVA_WORLD)
        val dwarfA = 3.15f
        val dwarfOmega = sqrt((GRAVITY_CONST * garg.mass) / (dwarfA * dwarfA * dwarfA)) * 0.24f
        bodies.add(
            CelestialBody(
                id = nextBodyId++,
                type = BodyType.LAVA_WORLD,
                anchorX = garg.anchorX,
                anchorY = garg.anchorY,
                orbitRadius = dwarfA,
                orbitSpeed = dwarfOmega,
                orbitPhase = -0.22f,
                baseRadius = 0.60f,
                baseMass = 2.6f,
                spinSpeed = 0.95f,
                primaryColor = d1,
                secondaryColor = d2,
                rimColor = drim,
                isUnstable = true
            )
        )
        spawnShardArc(0.25f, 2.2f, 1.45f, 3.6f, 3)
        highestSpawnY = 5.85f

        for (i in 0 until 7) {
            spawnNextLayer()
        }

        groundedBody = home
        surfaceAngle = (PI * 0.5).toFloat()
        runnerAngularSpeed = 1.58f
        syncPlayerToGroundedBody()
        cameraX = playerX * 0.35f
        cameraY = home.y + 2.4f
        cameraZoom = 1.0f
        phase = Phase.GROUNDED

        computeTrajectoryPreview()
        onEvent?.invoke(Event(EventType.RESET, score, combo, ""))
    }

    fun onTouchDown() {
        when (phase) {
            Phase.GAME_OVER -> reset()
            Phase.GROUNDED -> {
                isCharging = true
                chargeLevel = 0.25f
            }
            Phase.AIRBORNE -> triggerMidAirBoost()
            Phase.READY -> {}
        }
    }

    fun onTouchUp() {
        if (phase != Phase.GROUNDED || !isCharging) return
        isCharging = false
        val body = groundedBody ?: return

        val nx = cos(surfaceAngle.toDouble()).toFloat()
        val ny = sin(surfaceAngle.toDouble()).toFloat()
        val tx = -ny
        val ty = nx
        val jumpSpeed = MIN_JUMP_SPEED + (MAX_JUMP_SPEED - MIN_JUMP_SPEED) * chargeLevel
        val surfTangential = (body.radius + PLAYER_RADIUS) * runnerAngularSpeed * 0.36f

        playerVx = body.vx + nx * jumpSpeed + tx * surfTangential
        playerVy = body.vy + ny * jumpSpeed + ty * surfTangential
        launchBodyId = body.id
        groundedBody = null
        airborneTime = 0f
        chargeLevel = 0f
        canMidAirBoost = true
        previewCount = 0
        phase = Phase.AIRBORNE
        pushTrailPoint(playerX, playerY)
        spawnBurst(playerX, playerY, 14, 0.45f, 0.92f, 1.0f, 3.8f)
        onEvent?.invoke(Event(EventType.LAUNCH, score, combo, ""))
    }

    private fun triggerMidAirBoost() {
        if (!canMidAirBoost || warpTimer > 0f) return
        canMidAirBoost = false
        val speed = hypot(playerVx.toDouble(), playerVy.toDouble()).toFloat().coerceAtLeast(0.5f)
        val dirX = playerVx / speed
        val dirY = (playerVy / speed + 0.32f)
        val norm = hypot(dirX.toDouble(), dirY.toDouble()).toFloat().coerceAtLeast(0.1f)
        playerVx += (dirX / norm) * 5.2f
        playerVy += (dirY / norm) * 5.2f
        cameraShake = 0.22f
        spawnBurst(playerX, playerY, 20, 0.35f, 0.95f, 1.0f, 5.2f)
        onEvent?.invoke(Event(EventType.BOOST, score, combo, "PHASE BOOST"))
    }

    fun step(rawDt: Float) {
        val realDt = rawDt.coerceIn(0.001f, 0.033f)
        updateTimeDilation(realDt)
        val dt = realDt * timeDilation
        elapsedTime += dt
        if (cameraShake > 0f) cameraShake = (cameraShake - realDt * 1.4f).coerceAtLeast(0f)
        emitTidalStreams(dt)
        stepParticles(dt)

        for (i in 0 until bodies.size) {
            bodies[i].updatePosition(dt)
        }
        for (i in 0 until shards.size) {
            shards[i].phase += dt * 3.0f
        }

        when (phase) {
            Phase.GROUNDED -> stepGrounded(dt)
            Phase.AIRBORNE -> stepAirborne(dt)
            Phase.GAME_OVER, Phase.READY -> {}
        }

        updateCamera(realDt)
    }

    private fun updateTimeDilation(realDt: Float) {
        var target = 1.0f
        if (phase == Phase.AIRBORNE && warpTimer <= 0f) {
            for (i in 0 until bodies.size) {
                val b = bodies[i]
                if (b.type != BodyType.BLACK_HOLE) continue
                val dist = hypot((playerX - b.x).toDouble(), (playerY - b.y).toDouble()).toFloat()
                val zone = b.radius * 3.6f
                if (dist < zone) {
                    /* Schwarzschild gravitational time dilation: d_tau / dt = sqrt(1 - r_s / r). */
                    val rs = b.radius * 0.92f
                    val ratio = (rs / dist.coerceAtLeast(rs * 1.05f)).coerceIn(0f, 0.82f)
                    val grFactor = sqrt(1f - ratio).coerceIn(0.42f, 1.0f)
                    val blend = ((zone - dist) / (zone - b.radius)).coerceIn(0f, 1f)
                    val dilated = 1.0f - (1.0f - grFactor) * blend
                    target = minOf(target, dilated)
                }
            }
        }
        timeDilation += (target - timeDilation) * (realDt * 8.0f).coerceIn(0f, 1f)
    }

    private fun stepGrounded(dt: Float) {
        val body = groundedBody ?: return
        val speedScale = if (isCharging) 0.56f else 1.0f
        surfaceAngle += runnerAngularSpeed * speedScale * dt
        if (isCharging) {
            chargeLevel = (chargeLevel + dt * 1.15f).coerceAtMost(1.0f)
        }
        if (body.isUnstable) {
            body.stabilityTimer += dt
            if (body.instabilityFraction > 0.65f) {
                cameraShake = maxOf(cameraShake, 0.08f * body.instabilityFraction)
            }
            if (body.stabilityTimer >= 3.4f) {
                spawnBurst(body.x, body.y, 32, 1.0f, 0.45f, 0.12f, 6.5f)
                cameraShake = 0.55f
                triggerGameOver("Planet core shattered!")
                return
            }
        }
        syncPlayerToGroundedBody()
        computeTrajectoryPreview()
    }

    private fun stepAirborne(dt: Float) {
        airborneTime += dt
        if (warpTimer > 0f) {
            warpTimer = (warpTimer - dt).coerceAtLeast(0f)
            playerX += playerVx * dt
            playerY += playerVy * dt
            trailTimer += dt
            if (trailTimer >= 0.015f) {
                trailTimer = 0f
                pushTrailPoint(playerX, playerY)
            }
            ensureCosmosAhead()
            return
        }

        val subSteps = 2
        val subDt = dt / subSteps

        for (s in 0 until subSteps) {
            computeGravity(playerX, playerY, accelScratch)
            /* Subtle gyro lateral ion thrust allows active mid-air dodging & aiming. */
            val ax0 = accelScratch[0] + steerInputX * 6.8f
            val ay0 = accelScratch[1]

            playerX += playerVx * subDt + 0.5f * ax0 * subDt * subDt
            playerY += playerVy * subDt + 0.5f * ay0 * subDt * subDt

            computeGravity(playerX, playerY, accelScratch)
            val ax1 = accelScratch[0] + steerInputX * 6.8f
            val ay1 = accelScratch[1]
            playerVx += 0.5f * (ax0 + ax1) * subDt
            playerVy += 0.5f * (ay0 + ay1) * subDt

            collectNearbyShards()
            if (checkBodyInteractions()) return
        }

        trailTimer += dt
        if (trailTimer >= 0.018f) {
            trailTimer = 0f
            pushTrailPoint(playerX, playerY)
        }

        if (abs(playerX - cameraX) > 10.5f || playerY < cameraY - 12f || airborneTime > 8.5f) {
            triggerGameOver("Lost in deep space")
        }
    }

    private fun collectNearbyShards() {
        for (i in 0 until shards.size) {
            val sh = shards[i]
            if (sh.isCollected) continue
            val dx = playerX - sh.x
            val dy = playerY - sh.y
            if (dx * dx + dy * dy <= 0.42f) {
                sh.isCollected = true
                score += 2
                if (score > bestScore) bestScore = score
                spawnBurst(sh.x, sh.y, 12, 1.0f, 0.85f, 0.30f, 3.6f)
                onEvent?.invoke(Event(EventType.SHARD, score, combo, "+2 SHARD"))
            }
        }
    }

    private fun checkBodyInteractions(): Boolean {
        for (i in 0 until bodies.size) {
            val b = bodies[i]
            val dx = playerX - b.x
            val dy = playerY - b.y
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()

            if (b.type.isHazard && !b.isSlingshotAwarded &&
                dist < b.radius * 2.75f && dist > b.radius + PLAYER_RADIUS
            ) {
                b.isSlingshotAwarded = true
                combo++
                val bonus = 3 * combo.coerceAtLeast(1)
                score += bonus
                if (score > bestScore) bestScore = score
                cameraShake = 0.25f
                spawnBurst(playerX, playerY, 18, 1.0f, 0.72f, 0.24f, 4.8f)
                val label = if (b.type == BodyType.BLACK_HOLE) "TIME DILATION +$bonus" else "SOLAR GRAZE +$bonus"
                onEvent?.invoke(Event(EventType.SLINGSHOT, score, combo, label))
            }

            if (dist <= b.radius + PLAYER_RADIUS) {
                if (b.id == launchBodyId && airborneTime < 0.34f) {
                    continue
                }
                /* Prevent glitch re-landing if player is moving radially away from the body. */
                val relVx = playerVx - b.vx
                val relVy = playerVy - b.vy
                if (!b.type.isHazard && b.type != BodyType.WORMHOLE && (dx * relVx + dy * relVy) > 0.35f) {
                    continue
                }
                if (b.type == BodyType.WORMHOLE) {
                    triggerWormholeWarp(b)
                    return true
                }
                if (b.type.isHazard) {
                    if (b.type == BodyType.BLACK_HOLE) {
                        /* Spaghettified inward accretion swirl into event horizon (not an outward bounce!). */
                        spawnInwardSwirl(playerX, playerY, b.x, b.y, 26, 0.72f, 0.92f, 1.0f)
                        cameraShake = 0.28f
                        triggerGameOver("Pulled past event horizon")
                    } else {
                        spawnBurst(playerX, playerY, 24, 1.0f, 0.55f, 0.18f, 5.2f)
                        cameraShake = 0.35f
                        triggerGameOver("Vaporized by star corona")
                    }
                    return true
                }
                landOnBody(b, dx, dy)
                return true
            }
        }
        return false
    }

    private fun triggerWormholeWarp(portal: CelestialBody) {
        portal.isVisited = true
        combo += 2
        score += 8
        if (score > bestScore) bestScore = score
        warpTimer = 0.72f
        canMidAirBoost = true
        playerVx = -portal.x * 0.45f
        playerVy = 18.5f
        cameraShake = 0.38f
        spawnBurst(portal.x, portal.y, 28, 0.62f, 0.45f, 1.0f, 6.2f)
        ensureCosmosAhead()
        onEvent?.invoke(Event(EventType.WARP, score, combo, "WORMHOLE WARP +8"))
    }

    private fun landOnBody(body: CelestialBody, dx: Float, dy: Float) {
        groundedBody = body
        surfaceAngle = atan2(dy.toDouble(), dx.toDouble()).toFloat()
        val nx = cos(surfaceAngle.toDouble()).toFloat()
        val ny = sin(surfaceAngle.toDouble()).toFloat()
        val cross = nx * (playerVy - body.vy) - ny * (playerVx - body.vx)
        val dir = if (cross >= 0f) 1f else -1f
        runnerAngularSpeed = dir * (1.48f + (score * 0.012f).coerceAtMost(0.95f))

        syncPlayerToGroundedBody()
        phase = Phase.GROUNDED
        canMidAirBoost = false
        trailCount = 0
        spawnBurst(
            playerX, playerY, 14,
            body.rimColor[0], body.rimColor[1], body.rimColor[2],
            3.2f
        )

        if (!body.isVisited) {
            body.isVisited = true
            combo++
            score += combo.coerceAtMost(6)
            if (score > bestScore) bestScore = score
            ensureCosmosAhead()
            onEvent?.invoke(Event(EventType.LANDED, score, combo, if (combo > 1) "ORBIT x$combo" else ""))
        } else {
            combo = 0
            onEvent?.invoke(Event(EventType.LANDED, score, combo, ""))
        }
        computeTrajectoryPreview()
    }

    private fun triggerGameOver(reason: String) {
        phase = Phase.GAME_OVER
        isCharging = false
        previewCount = 0
        gameOverReason = reason
        onEvent?.invoke(Event(EventType.GAME_OVER, score, combo, reason))
    }

    private fun syncPlayerToGroundedBody() {
        val b = groundedBody ?: return
        val r = b.radius + PLAYER_RADIUS
        playerX = b.x + cos(surfaceAngle.toDouble()).toFloat() * r
        playerY = b.y + sin(surfaceAngle.toDouble()).toFloat() * r
    }

    private fun computeGravity(x: Float, y: Float, out: FloatArray) {
        var ax = 0f
        var ay = 0f
        for (i in 0 until bodies.size) {
            val b = bodies[i]
            if (b.type == BodyType.WORMHOLE) continue
            val dx = b.x - x
            val dy = b.y - y
            val distSq = dx * dx + dy * dy
            if (distSq > 144f) continue
            val invDist = 1f / sqrt(distSq + SOFTENING_SQ)
            val invDist3 = invDist * invDist * invDist
            var force = GRAVITY_CONST * b.mass * invDist3
            if (b.type == BodyType.BLACK_HOLE) {
                /* Schwarzschild post-Newtonian correction + Kerr ergosphere frame-dragging. */
                val rs = b.radius * 0.85f
                val grBoost = 1f + (1.45f * rs * rs) / (distSq + 0.45f)
                force *= grBoost
                val drag = 3.2f * rs * invDist3
                ax += -dy * drag
                ay += dx * drag
            }
            ax += dx * force
            ay += dy * force
        }
        out[0] = ax
        out[1] = ay
    }

    private fun computeTrajectoryPreview() {
        val body = groundedBody ?: run {
            previewCount = 0
            return
        }
        val nx = cos(surfaceAngle.toDouble()).toFloat()
        val ny = sin(surfaceAngle.toDouble()).toFloat()
        val tx = -ny
        val ty = nx
        val simCharge = if (isCharging) chargeLevel else 0.55f
        val jumpSpeed = MIN_JUMP_SPEED + (MAX_JUMP_SPEED - MIN_JUMP_SPEED) * simCharge
        val surfTangential = (body.radius + PLAYER_RADIUS) * runnerAngularSpeed * 0.36f

        var sx = playerX
        var sy = playerY
        var svx = body.vx + nx * jumpSpeed + tx * surfTangential
        var svy = body.vy + ny * jumpSpeed + ty * surfTangential
        val dt = 0.044f

        var count = 0
        for (i in 0 until PREVIEW_STEPS) {
            computeGravity(sx, sy, accelScratch)
            val ax0 = accelScratch[0]
            val ay0 = accelScratch[1]
            sx += svx * dt + 0.5f * ax0 * dt * dt
            sy += svy * dt + 0.5f * ay0 * dt * dt
            computeGravity(sx, sy, accelScratch)
            svx += 0.5f * (ax0 + accelScratch[0]) * dt
            svy += 0.5f * (ay0 + accelScratch[1]) * dt

            previewX[count] = sx
            previewY[count] = sy
            count++

            var hit = false
            for (j in 0 until bodies.size) {
                val b = bodies[j]
                if (b.id == body.id && i < 4) continue
                val ddx = sx - b.x
                val ddy = sy - b.y
                if (ddx * ddx + ddy * ddy <= (b.radius + PLAYER_RADIUS) * (b.radius + PLAYER_RADIUS)) {
                    hit = true
                    break
                }
            }
            if (hit) break
        }
        previewCount = count
    }

    private fun updateCamera(dt: Float) {
        val targetX = (playerX * 0.42f).coerceIn(-3.6f, 3.6f)
        val anchorY = groundedBody?.y ?: playerY
        val targetY = if (phase == Phase.GROUNDED) {
            anchorY * 0.72f + playerY * 0.28f + 2.3f
        } else {
            playerY + 2.0f
        }
        val targetZoom = when {
            warpTimer > 0f -> 1.32f
            phase == Phase.AIRBORNE -> 1.14f
            else -> 1.0f
        }
        val smooth = (dt * 4.4f).coerceIn(0f, 1f)
        cameraX += (targetX - cameraX) * smooth
        cameraY += (targetY - cameraY) * smooth
        cameraZoom += (targetZoom - cameraZoom) * (dt * 3.0f).coerceIn(0f, 1f)
    }

    private fun ensureCosmosAhead() {
        while (highestSpawnY < playerY + 28f) {
            spawnNextLayer()
        }
        val pruneBelow = cameraY - 14f
        var idx = 0
        while (idx < bodies.size) {
            val b = bodies[idx]
            if (b != groundedBody && b.anchorY < pruneBelow) {
                bodies.removeAt(idx)
            } else {
                idx++
            }
        }
        var sIdx = 0
        while (sIdx < shards.size) {
            if (shards[sIdx].isCollected || shards[sIdx].y < pruneBelow) {
                shards.removeAt(sIdx)
            } else {
                sIdx++
            }
        }
    }

    private fun spawnNextLayer() {
        val gapY = 5.4f + rng.nextFloat() * 1.8f
        val nextY = highestSpawnY + gapY
        val prevY = highestSpawnY
        highestSpawnY = nextY

        val xPos = (rng.nextFloat() * 5.6f - 2.8f)
        val roll = rng.nextFloat()
        val type = when {
            roll < 0.28f -> BodyType.GAS_GIANT
            roll < 0.56f -> BodyType.ICE_WORLD
            roll < 0.80f -> BodyType.TERRAN
            else -> BodyType.LAVA_WORLD
        }

        /* Realistic wide scale variety: tiny dwarf worlds (0.56) up to colossal gas giants (1.72). */
        val isDwarf = (type == BodyType.ICE_WORLD || type == BodyType.LAVA_WORLD) && rng.nextFloat() < 0.45f
        val radius = when {
            isDwarf -> 0.54f + rng.nextFloat() * 0.18f
            type == BodyType.GAS_GIANT -> 1.42f + rng.nextFloat() * 0.32f
            type == BodyType.TERRAN -> 0.96f + rng.nextFloat() * 0.28f
            type == BodyType.ICE_WORLD -> 0.84f + rng.nextFloat() * 0.24f
            else -> 0.82f + rng.nextFloat() * 0.24f
        }
        val mass = radius * radius * 5.2f
        val canOrbit = nextY > 10f && rng.nextFloat() < 0.52f
        val orbitR = if (canOrbit) 0.70f + rng.nextFloat() * 0.75f else 0f
        val orbitSpd = if (canOrbit) {
            val kepler = sqrt((GRAVITY_CONST * mass) / ((orbitR + 1.2f) * (orbitR + 1.2f) * (orbitR + 1.2f)))
            (if (rng.nextBoolean()) 1f else -1f) * (kepler * 0.14f).coerceIn(0.32f, 0.95f)
        } else 0f
        val unstable = (type == BodyType.LAVA_WORLD) || (nextY > 20f && rng.nextFloat() < 0.25f)

        val (c1, c2, rim) = paletteFor(type)
        bodies.add(
            CelestialBody(
                id = nextBodyId++,
                type = type,
                anchorX = xPos,
                anchorY = nextY,
                orbitRadius = if (canOrbit) orbitR else 0.25f + rng.nextFloat() * 0.25f,
                orbitSpeed = if (canOrbit) orbitSpd else (if (rng.nextBoolean()) 1f else -1f) * (0.22f + rng.nextFloat() * 0.18f),
                orbitPhase = rng.nextFloat() * (2f * PI).toFloat(),
                baseRadius = radius,
                baseMass = mass,
                spinSpeed = (if (rng.nextBoolean()) 1f else -1f) * (0.48f + rng.nextFloat() * 0.55f),
                primaryColor = c1,
                secondaryColor = c2,
                rimColor = rim,
                ringTiltDeg = 18f + rng.nextFloat() * 20f,
                hasMoon = (type == BodyType.GAS_GIANT || (!isDwarf && rng.nextFloat() < 0.24f)),
                isUnstable = unstable
            )
        )

        if (rng.nextFloat() < 0.72f) {
            spawnShardArc(xPos * 0.4f, prevY + gapY * 0.35f, xPos * 0.9f, nextY - radius - 0.6f, 3)
        }

        /* Spawn Black Hole, Radiant Star, or Spherical Wormhole with realistic Roche-limit clearance. */
        if (nextY >= 10f && rng.nextFloat() < 0.56f) {
            val sideRoll = rng.nextFloat()
            val hType = when {
                sideRoll < 0.54f -> BodyType.BLACK_HOLE
                sideRoll < 0.82f -> BodyType.STAR
                else -> BodyType.WORMHOLE
            }
            val hRadius = when (hType) {
                BodyType.BLACK_HOLE -> 0.72f + rng.nextFloat() * 0.32f
                BodyType.WORMHOLE -> 0.62f + rng.nextFloat() * 0.16f
                else -> 0.82f + rng.nextFloat() * 0.34f
            }
            val hMass = when (hType) {
                BodyType.BLACK_HOLE -> 14.5f + hRadius * 6.0f
                BodyType.WORMHOLE -> 0f
                else -> 10.0f + hRadius * 4.5f
            }
            /* Enforce Roche-limit spacing so massive bodies never crowd or overlap planets. */
            val minClear = radius + hRadius + 2.4f
            val sideX = if (xPos >= 0f) {
                (xPos - minClear).coerceAtMost(-2.5f)
            } else {
                (xPos + minClear).coerceAtLeast(2.5f)
            }
            val (hc1, hc2, hrim) = paletteFor(hType)
            bodies.add(
                CelestialBody(
                    id = nextBodyId++,
                    type = hType,
                    anchorX = sideX,
                    anchorY = nextY - gapY * 0.46f,
                    orbitRadius = 0f,
                    orbitSpeed = 0f,
                    orbitPhase = 0f,
                    baseRadius = hRadius,
                    baseMass = hMass,
                    spinSpeed = if (hType == BodyType.BLACK_HOLE) 1.4f else 0.55f,
                    primaryColor = hc1,
                    secondaryColor = hc2,
                    rimColor = hrim,
                    ringTiltDeg = if (sideX < 0f) -15f else 15f
                )
            )
        }
    }

    private fun spawnShardArc(x0: Float, y0: Float, x1: Float, y1: Float, count: Int) {
        for (i in 0 until count) {
            val t = (i + 1f) / (count + 1f)
            val curve = sin(PI * t).toFloat() * 0.45f
            shards.add(StarShard(x0 + (x1 - x0) * t + curve, y0 + (y1 - y0) * t, i * 0.9f))
        }
    }

    private fun spawnBurst(x: Float, y: Float, count: Int, r: Float, g: Float, b: Float, speed: Float) {
        for (i in 0 until count) {
            val idx = nextParticleIdx
            nextParticleIdx = (nextParticleIdx + 1) % MAX_PARTICLES
            val a = rng.nextFloat() * (2f * PI).toFloat()
            val spd = speed * (0.35f + rng.nextFloat() * 0.85f)
            partX[idx] = x
            partY[idx] = y
            partVx[idx] = cos(a.toDouble()).toFloat() * spd
            partVy[idx] = sin(a.toDouble()).toFloat() * spd
            partLife[idx] = 0.45f + rng.nextFloat() * 0.45f
            partSize[idx] = 3.0f + rng.nextFloat() * 8.5f
            partR[idx] = r
            partG[idx] = g
            partB[idx] = b
        }
    }

    private fun spawnInwardSwirl(
        fromX: Float,
        fromY: Float,
        bhX: Float,
        bhY: Float,
        count: Int,
        r: Float,
        g: Float,
        b: Float
    ) {
        val dx = bhX - fromX
        val dy = bhY - fromY
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(0.1f)
        val nx = dx / dist
        val ny = dy / dist
        for (i in 0 until count) {
            val idx = nextParticleIdx
            nextParticleIdx = (nextParticleIdx + 1) % MAX_PARTICLES
            val jitter = (rng.nextFloat() - 0.5f) * 0.45f
            partX[idx] = fromX - ny * jitter + nx * (rng.nextFloat() * 0.25f)
            partY[idx] = fromY + nx * jitter + ny * (rng.nextFloat() * 0.25f)
            val inward = 3.2f + rng.nextFloat() * 3.8f
            val tang = 2.0f + rng.nextFloat() * 2.4f
            partVx[idx] = nx * inward - ny * tang
            partVy[idx] = ny * inward + nx * tang
            partLife[idx] = 0.55f + rng.nextFloat() * 0.55f
            partSize[idx] = 2.4f + rng.nextFloat() * 5.0f
            partR[idx] = r
            partG[idx] = g
            partB[idx] = b
        }
    }

    /**
     * emitTidalStreams - Simulates real Roche-limit mass loss, orbital inspiral,
     * and smooth spaghettified consumption into a Black Hole's event horizon.
     */
    private fun emitTidalStreams(dt: Float) {
        tidalTimer += dt
        val emitNow = tidalTimer >= 0.055f
        if (emitNow) tidalTimer = 0f

        var i = 0
        while (i < bodies.size) {
            val p = bodies[i]
            if (p.type.isHazard || p.type == BodyType.WORMHOLE) {
                i++
                continue
            }
            var consumed = false
            for (j in 0 until bodies.size) {
                val bh = bodies[j]
                if (bh.type != BodyType.BLACK_HOLE) continue
                if (abs(bh.y - cameraY) > 13f) continue
                val dx = bh.x - p.x
                val dy = bh.y - p.y
                val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()

                /* Real Roche tidal stripping & continuous orbital inspiral all the way inside event horizon. */
                val rocheZone = bh.radius * 4.2f
                if (dist < rocheZone && dist > 0.1f && p != groundedBody && p.id != 1) {
                    val severity = ((rocheZone - dist) / (rocheZone - bh.radius * 0.5f)).coerceIn(0f, 1f)
                    /* Smoothly dissolve mass & shrink all the way down to zero (no abrupt pop!). */
                    p.massFraction = (p.massFraction - dt * (0.07f + 0.24f * severity)).coerceAtLeast(0f)
                    if (p.orbitRadius > 0.1f) {
                        p.orbitRadius = (p.orbitRadius - dt * (0.14f + 0.42f * severity)).coerceAtLeast(0f)
                        p.orbitSpeed *= (1f + dt * 0.14f)
                    }
                    if (p.massFraction <= 0.02f || dist < bh.radius * 0.65f) {
                        /* Final inward plasma ribbon swallowed smoothly inside event horizon. */
                        spawnInwardSwirl(p.x, p.y, bh.x, bh.y, 20, 1.0f, 0.62f, 0.20f)
                        consumed = true
                        break
                    }

                    if (emitNow && dist > bh.radius * 0.55f) {
                        val nx = dx / dist
                        val ny = dy / dist
                        for (k in 0 until 3) {
                            val idx = nextParticleIdx
                            nextParticleIdx = (nextParticleIdx + 1) % MAX_PARTICLES
                            val spread = (rng.nextFloat() - 0.5f) * p.radius * 1.15f
                            partX[idx] = p.x + nx * (p.radius * 0.85f) - ny * spread
                            partY[idx] = p.y + ny * (p.radius * 0.85f) + nx * spread
                            val spd = 2.4f + rng.nextFloat() * 2.8f
                            val swirl = 1.6f + rng.nextFloat() * 1.6f
                            partVx[idx] = nx * spd - ny * swirl
                            partVy[idx] = ny * spd + nx * swirl
                            partLife[idx] = 0.65f + rng.nextFloat() * 0.70f
                            partSize[idx] = 2.2f + rng.nextFloat() * 5.0f
                            val hot = rng.nextFloat()
                            partR[idx] = 0.96f + hot * 0.04f
                            partG[idx] = 0.44f + hot * 0.44f
                            partB[idx] = 0.14f + hot * 0.34f
                        }
                    }
                }
            }
            if (consumed) {
                bodies.removeAt(i)
            } else {
                i++
            }
        }
    }

    private fun stepParticles(dt: Float) {
        for (i in 0 until MAX_PARTICLES) {
            if (partLife[i] <= 0f) continue
            partLife[i] -= dt
            /* Real N-body gravity on all particles so tidal plasma spirals into black holes. */
            computeGravity(partX[i], partY[i], accelScratch)
            partVx[i] = (partVx[i] + accelScratch[0] * 0.55f * dt) * 0.992f
            partVy[i] = (partVy[i] + accelScratch[1] * 0.55f * dt) * 0.992f
            partX[i] += partVx[i] * dt
            partY[i] += partVy[i] * dt

            for (j in 0 until bodies.size) {
                val b = bodies[j]
                if (b.type != BodyType.BLACK_HOLE) continue
                val dx = partX[i] - b.x
                val dy = partY[i] - b.y
                if (dx * dx + dy * dy < b.radius * b.radius) {
                    partLife[i] = 0f
                    break
                }
            }
        }
    }

    private fun paletteFor(type: BodyType): Triple<FloatArray, FloatArray, FloatArray> = when (type) {
        /* Miller's Ocean World: deep slate-sapphire sea, silver cloud shelves, pale Rayleigh limb. */
        BodyType.TERRAN -> Triple(
            floatArrayOf(0.06f, 0.16f, 0.30f),
            floatArrayOf(0.42f, 0.52f, 0.62f),
            floatArrayOf(0.54f, 0.78f, 0.98f)
        )
        /* Mann's Ice World: stark frozen glacier slate & alabaster ice clouds. */
        BodyType.ICE_WORLD -> Triple(
            floatArrayOf(0.46f, 0.56f, 0.68f),
            floatArrayOf(0.88f, 0.92f, 0.96f),
            floatArrayOf(0.76f, 0.88f, 1.00f)
        )
        /* Saturnian Gas Giant: pale champagne, muted bronze & titanium sand bands. */
        BodyType.GAS_GIANT -> Triple(
            floatArrayOf(0.82f, 0.72f, 0.56f),
            floatArrayOf(0.46f, 0.38f, 0.30f),
            floatArrayOf(0.95f, 0.84f, 0.66f)
        )
        /* Edmunds / Tidal Ember World: charred basalt crust & glowing deep-amber fissures. */
        BodyType.LAVA_WORLD -> Triple(
            floatArrayOf(0.16f, 0.12f, 0.11f),
            floatArrayOf(0.98f, 0.46f, 0.14f),
            floatArrayOf(0.96f, 0.62f, 0.32f)
        )
        /* Distant Main-Sequence Star: warm blinding solar white-gold. */
        BodyType.STAR -> Triple(
            floatArrayOf(1.00f, 0.97f, 0.86f),
            floatArrayOf(1.00f, 0.68f, 0.28f),
            floatArrayOf(1.00f, 0.88f, 0.56f)
        )
        /* Gargantua Black Hole: pure obsidian shadow & incandescent white-amber accretion. */
        BodyType.BLACK_HOLE -> Triple(
            floatArrayOf(0.00f, 0.00f, 0.00f),
            floatArrayOf(0.00f, 0.00f, 0.00f),
            floatArrayOf(1.00f, 0.82f, 0.46f)
        )
        /* Relativistic Spherical Wormhole: crystal-lensing galaxy sphere & silver-blue Einstein ring. */
        BodyType.WORMHOLE -> Triple(
            floatArrayOf(0.05f, 0.07f, 0.14f),
            floatArrayOf(0.82f, 0.88f, 0.98f),
            floatArrayOf(0.72f, 0.88f, 1.00f)
        )
    }

    private fun pushTrailPoint(x: Float, y: Float) {
        if (trailCount < TRAIL_CAPACITY) {
            trailX[trailCount] = x
            trailY[trailCount] = y
            trailCount++
        } else {
            System.arraycopy(trailX, 1, trailX, 0, TRAIL_CAPACITY - 1)
            System.arraycopy(trailY, 1, trailY, 0, TRAIL_CAPACITY - 1)
            trailX[TRAIL_CAPACITY - 1] = x
            trailY[TRAIL_CAPACITY - 1] = y
        }
    }
}
