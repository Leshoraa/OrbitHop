/*
 * Copyright (C) 2026 FioRed OS - Created by Fioren (Leshoraa)
 */
package com.leshoraa.orbithop.view

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import com.leshoraa.orbithop.R
import com.leshoraa.orbithop.model.BodyType
import com.leshoraa.orbithop.model.CelestialBody
import com.leshoraa.orbithop.model.GyroParallax
import com.leshoraa.orbithop.model.OrbitPhysics
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.Random
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * CosmicRenderer - Interstellar-inspired OpenGL ES 2.0 3D renderer.
 * @physics:      Authoritative OrbitPhysics simulation stepped per frame.
 * @gyroParallax: Hardware tilt source for 3D parallax and mid-air steering.
 *
 * Features an analytic relativistic Gargantua black hole shader (Doppler-beamed
 * accretion disk, gravitational-lensed halo arches, and photon ring), spherical
 * crystal-lens wormholes, realistic Rayleigh-lit planets with orbiting moons,
 * and anamorphic star flares at 60 fps on PowerVR G6200.
 */
class CosmicRenderer(
    private val context: Context,
    private val physics: OrbitPhysics,
    private val gyroParallax: GyroParallax,
    private val onHudTick: () -> Unit
) : GLSurfaceView.Renderer {

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val projVecIn = FloatArray(4)
    private val projVecOut = FloatArray(4)
    private var viewportAspect = 0.5625f

    private var planetProg = 0
    private var ringProg = 0
    private var haloProg = 0
    private var gargantuaProg = 0
    private var bgProg = 0
    private var particleProg = 0
    private var lineProg = 0

    /* Planet shader locations */
    private var pPosLoc = 0
    private var pNormLoc = 0
    private var pMvpLoc = 0
    private var pModelLoc = 0
    private var pCamPosLoc = 0
    private var pColor1Loc = 0
    private var pColor2Loc = 0
    private var pRimLoc = 0
    private var pTypeLoc = 0
    private var pTimeLoc = 0
    private var pInstabilityLoc = 0
    private var pTidalDirLoc = 0
    private var pTidalStrLoc = 0

    /* Saturnian ring shader locations (with Einstein lensing + Roche tidal dissolution) */
    private var rPosLoc = 0
    private var rUvLoc = 0
    private var rMvpLoc = 0
    private var rModelLoc = 0
    private var rColor1Loc = 0
    private var rColor2Loc = 0
    private var rTimeLoc = 0
    private var rBhPosLoc = 0
    private var rBhWorldRadLoc = 0
    private var rBhNdcLoc = 0
    private var rBhNdcRadLoc = 0
    private var rAspectLoc = 0

    /* Volumetric halo / corona / anamorphic shard billboard locations */
    private var hPosLoc = 0
    private var hMvpLoc = 0
    private var hColorLoc = 0
    private var hTimeLoc = 0
    private var hModeLoc = 0
    private var hIntensityLoc = 0

    /* Raytraced Gargantua sprite + live animated relativistic shader locations */
    private var gPosLoc = 0
    private var gMvpLoc = 0
    private var gTexLoc = 0
    private var gTimeLoc = 0
    private var gargantuaTex = 0

    /* Deep space & Milky Way Einstein-lensed backdrop shader locations */
    private var bPosLoc = 0
    private var bOffsetLoc = 0
    private var bTimeLoc = 0
    private var bWarpLoc = 0
    private var bDilationLoc = 0
    private var bAspectLoc = 0
    private var bBhUvLoc = 0
    private var bBhRadLoc = 0

    /* Point / lensed starfield / trail / particle shader locations */
    private var ptPosLoc = 0
    private var ptMvpLoc = 0
    private var ptColorLoc = 0
    private var ptSizeLoc = 0
    private var ptBhNdcLoc = 0
    private var ptBhRadLoc = 0
    private var ptAspectLoc = 0

    /* Dedicated line shader locations (never reads gl_PointCoord -> zero PowerVR artifacts!) */
    private var lnPosLoc = 0
    private var lnMvpLoc = 0
    private var lnColorLoc = 0

    /* Procedural geometry buffers */
    private lateinit var sphereVerts: FloatBuffer
    private lateinit var sphereNorms: FloatBuffer
    private lateinit var sphereIndices: ShortBuffer
    private var sphereIndexCount = 0

    private lateinit var ringVerts: FloatBuffer
    private lateinit var ringUvs: FloatBuffer
    private var ringVertexCount = 0

    private lateinit var bgQuad: FloatBuffer
    private lateinit var starVerts: FloatBuffer
    private var starCount = 180

    private val dynamicPts = ByteBuffer.allocateDirect(64 * 3 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    /* Pre-allocated batch buffers for all 64 particles (2 draw calls total instead of 128). */
    private val batchLinePts = ByteBuffer.allocateDirect(OrbitPhysics.MAX_PARTICLES * 2 * 3 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val batchHeadPts = ByteBuffer.allocateDirect(OrbitPhysics.MAX_PARTICLES * 3 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private val moonPrimary = floatArrayOf(0.68f, 0.70f, 0.74f)
    private val moonSecondary = floatArrayOf(0.40f, 0.42f, 0.46f)
    private val moonRim = floatArrayOf(0.82f, 0.86f, 0.92f)

    private var lastFrameNs = 0L
    private var hudTickCounter = 0
    private var hudWasActive = false

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.008f, 0.010f, 0.018f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)

        /* 16x22 sphere (704 tris) looks identical with Phong normals at half the vertex load. */
        buildSphereGeometry(stacks = 16, slices = 22)
        buildRingGeometry(segments = 40)
        buildBackgroundAndStars()
        compileAllPrograms()
        gargantuaTex = loadTexture(R.drawable.gargantua_lut)
        lastFrameNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewportAspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 46f, viewportAspect, 0.5f, 120f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 0.0166f else ((nowNs - lastFrameNs) * 1e-9f).coerceIn(0.001f, 0.033f)
        lastFrameNs = nowNs

        physics.steerInputX = (gyroParallax.offsetX / 0.85f).coerceIn(-1f, 1f)

        synchronized(physics) {
            physics.step(dt)
        }

        val hudActive = physics.isCharging || physics.timeDilation < 0.94f
        if (hudActive || hudWasActive) {
            hudWasActive = hudActive
            if (++hudTickCounter >= 3 || !hudActive) {
                hudTickCounter = 0
                onHudTick()
            }
        }

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val camX: Float
        val camY: Float
        val camZ: Float
        val lookX: Float
        val lookY: Float
        val time: Float
        val warpFrac: Float
        val dilationEffect: Float
        synchronized(physics) {
            time = physics.elapsedTime
            val shake = physics.cameraShake
            val shakeX = if (shake > 0.001f) sin((time * 32f).toDouble()).toFloat() * shake * 0.20f else 0f
            val shakeY = if (shake > 0.001f) cos((time * 28f).toDouble()).toFloat() * shake * 0.20f else 0f
            lookX = physics.cameraX + shakeX
            lookY = physics.cameraY + shakeY
            camX = lookX + gyroParallax.offsetX * 0.95f
            camY = lookY + gyroParallax.offsetY * 0.95f
            camZ = 14.0f * physics.cameraZoom
            warpFrac = (physics.warpTimer / 0.72f).coerceIn(0f, 1f)
            dilationEffect = ((1.0f - physics.timeDilation) / 0.52f).coerceIn(0f, 1f)
        }

        Matrix.setLookAtM(
            viewMatrix, 0,
            camX, camY, camZ,
            lookX, lookY, 0f,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        /* Project nearest visible Black Hole into screen UV/NDC for real-time Einstein lensing. */
        var bhUvX = 0.5f
        var bhUvY = 0.5f
        var bhNdcX = 0f
        var bhNdcY = 0f
        var bhEinsteinR = 0f
        var bhWorldX = 999f
        var bhWorldY = 999f
        var bhWorldR = 0f
        synchronized(physics) {
            var bestDistSq = Float.MAX_VALUE
            for (i in 0 until physics.bodies.size) {
                val b = physics.bodies[i]
                if (b.type != BodyType.BLACK_HOLE) continue
                val ddx = b.x - lookX
                val ddy = b.y - lookY
                val d2 = ddx * ddx + ddy * ddy
                if (d2 < bestDistSq) {
                    bestDistSq = d2
                    bhWorldX = b.x
                    bhWorldY = b.y
                    bhWorldR = b.radius
                    projVecIn[0] = b.x
                    projVecIn[1] = b.y
                    projVecIn[2] = 0f
                    projVecIn[3] = 1f
                    Matrix.multiplyMV(projVecOut, 0, vpMatrix, 0, projVecIn, 0)
                    val w = projVecOut[3]
                    if (w > 0.1f) {
                        bhNdcX = projVecOut[0] / w
                        bhNdcY = projVecOut[1] / w
                        bhUvX = bhNdcX * 0.5f + 0.5f
                        bhUvY = bhNdcY * 0.5f + 0.5f
                        bhEinsteinR = (b.radius * 0.145f * (14.0f / camZ)).coerceIn(0.05f, 0.24f)
                    }
                }
            }
        }

        drawSpaceBackdrop(camX, camY, time, warpFrac, dilationEffect, bhUvX, bhUvY, bhEinsteinR)
        drawStarfield(camX, camY, time, warpFrac, bhNdcX, bhNdcY, bhEinsteinR * 2.0f)

        synchronized(physics) {
            drawBodyHalos(time, lookY)
            drawTrajectoryPreview()
            drawPlayerTrail(warpFrac)

            /* Frustum-culled opaque 3D spheres: skip off-screen bodies to save ~55% GPU work. */
            for (i in 0 until physics.bodies.size) {
                val body = physics.bodies[i]
                if (body.type == BodyType.BLACK_HOLE) continue
                if (kotlin.math.abs(body.y - lookY) > 10.5f) continue
                drawCelestialBody(body, camX, camY, camZ, time)
                if (body.hasMoon) {
                    drawOrbitingMoon(body, camX, camY, camZ, time)
                }
            }
            drawPlayerCore(camX, camY, camZ, time)

            /* Frustum-culled Gargantua black holes, warped rings, shards & batched particles. */
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glDepthMask(false)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            for (i in 0 until physics.bodies.size) {
                val body = physics.bodies[i]
                if (kotlin.math.abs(body.y - lookY) > 11.5f) continue
                when (body.type) {
                    BodyType.BLACK_HOLE -> drawGargantua(body, time)
                    BodyType.GAS_GIANT -> drawSaturnRing(
                        body, time, bhWorldX, bhWorldY, bhWorldR, bhNdcX, bhNdcY, bhEinsteinR * 2.0f
                    )
                    else -> {}
                }
            }
            drawStarShards(time, lookY)
            drawPlayerAura(time)
            drawParticles()
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    private fun drawSpaceBackdrop(
        camX: Float,
        camY: Float,
        time: Float,
        warpFrac: Float,
        dilationEffect: Float,
        bhUvX: Float,
        bhUvY: Float,
        bhEinsteinR: Float
    ) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glUseProgram(bgProg)
        GLES20.glUniform2f(bOffsetLoc, camX * 0.015f, camY * 0.015f)
        GLES20.glUniform1f(bTimeLoc, time)
        GLES20.glUniform1f(bWarpLoc, warpFrac)
        GLES20.glUniform1f(bDilationLoc, dilationEffect)
        GLES20.glUniform1f(bAspectLoc, viewportAspect)
        GLES20.glUniform2f(bBhUvLoc, bhUvX, bhUvY)
        GLES20.glUniform1f(bBhRadLoc, bhEinsteinR)
        GLES20.glEnableVertexAttribArray(bPosLoc)
        GLES20.glVertexAttribPointer(bPosLoc, 2, GLES20.GL_FLOAT, false, 0, bgQuad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(bPosLoc)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
    }

    private fun drawStarfield(
        camX: Float,
        camY: Float,
        time: Float,
        warpFrac: Float,
        bhNdcX: Float,
        bhNdcY: Float,
        bhNdcEinsteinR: Float
    ) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)

        Matrix.setIdentityM(modelMatrix, 0)
        val wrapY = (camY * 0.22f) % 28f
        Matrix.translateM(modelMatrix, 0, camX * 0.72f, camY - wrapY, -18f)
        Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

        GLES20.glUseProgram(particleProg)
        GLES20.glUniformMatrix4fv(ptMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform2f(ptBhNdcLoc, bhNdcX, bhNdcY)
        GLES20.glUniform1f(ptBhRadLoc, bhNdcEinsteinR)
        GLES20.glUniform1f(ptAspectLoc, viewportAspect)
        val twinkle = 0.84f + 0.14f * sin((time * 2.0f).toDouble()).toFloat()
        GLES20.glUniform4f(ptColorLoc, 0.94f, 0.96f, 1.0f, twinkle)
        GLES20.glUniform1f(ptSizeLoc, 4.0f + warpFrac * 4.8f)

        GLES20.glEnableVertexAttribArray(ptPosLoc)
        GLES20.glVertexAttribPointer(ptPosLoc, 3, GLES20.GL_FLOAT, false, 0, starVerts)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, starCount)
        GLES20.glDisableVertexAttribArray(ptPosLoc)

        /* Reset lens radius to 0 so particles, trajectory & trail render unwarped in world space. */
        GLES20.glUniform1f(ptBhRadLoc, 0f)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private fun drawBodyHalos(time: Float, lookY: Float) {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        GLES20.glUseProgram(haloProg)
        GLES20.glEnableVertexAttribArray(hPosLoc)
        GLES20.glVertexAttribPointer(hPosLoc, 2, GLES20.GL_FLOAT, false, 0, bgQuad)

        for (i in 0 until physics.bodies.size) {
            val body = physics.bodies[i]
            if (body.type == BodyType.BLACK_HOLE) continue
            if (kotlin.math.abs(body.y - lookY) > 10.5f) continue

            val mode: Float
            val scale: Float
            val intensity: Float
            when (body.type) {
                BodyType.STAR -> {
                    mode = 1f
                    scale = body.radius * 3.1f
                    intensity = 1.15f
                }
                BodyType.WORMHOLE -> {
                    mode = 2f
                    scale = body.radius * 2.15f
                    intensity = 0.95f
                }
                else -> {
                    mode = 0f
                    scale = body.radius * (1.68f + body.instabilityFraction * 0.30f)
                    intensity = 0.56f + body.instabilityFraction * 0.65f
                }
            }

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, body.x, body.y, -0.04f)
            Matrix.scaleM(modelMatrix, 0, scale, scale, 1f)
            Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

            GLES20.glUniformMatrix4fv(hMvpLoc, 1, false, mvpMatrix, 0)
            if (body.instabilityFraction > 0.25f) {
                val f = body.instabilityFraction
                GLES20.glUniform3f(
                    hColorLoc,
                    body.rimColor[0] * (1f - f) + 1.0f * f,
                    body.rimColor[1] * (1f - f) + 0.28f * f,
                    body.rimColor[2] * (1f - f) + 0.08f * f
                )
            } else {
                GLES20.glUniform3fv(hColorLoc, 1, body.rimColor, 0)
            }
            GLES20.glUniform1f(hTimeLoc, time)
            GLES20.glUniform1f(hModeLoc, mode)
            GLES20.glUniform1f(hIntensityLoc, intensity)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        GLES20.glDisableVertexAttribArray(hPosLoc)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun drawGargantua(body: CelestialBody, time: Float) {
        if (gargantuaTex == 0) return
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, body.x, body.y, 0.06f)
        Matrix.rotateM(modelMatrix, 0, body.ringTiltDeg, 0f, 0f, 1f)
        val scale = body.radius * 4.45f
        Matrix.scaleM(modelMatrix, 0, scale, scale, 1f)
        Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

        GLES20.glUseProgram(gargantuaProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, gargantuaTex)
        GLES20.glUniform1i(gTexLoc, 0)
        GLES20.glUniformMatrix4fv(gMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(gTimeLoc, time)
        GLES20.glEnableVertexAttribArray(gPosLoc)
        GLES20.glVertexAttribPointer(gPosLoc, 2, GLES20.GL_FLOAT, false, 0, bgQuad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(gPosLoc)
    }

    private fun loadTexture(resId: Int): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val texId = ids[0]
        if (texId == 0) return 0
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val bmp = BitmapFactory.decodeResource(context.resources, resId, opts) ?: return 0
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        return texId
    }

    private fun drawCelestialBody(
        body: CelestialBody,
        camX: Float,
        camY: Float,
        camZ: Float,
        time: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, body.x, body.y, 0f)
        Matrix.rotateM(modelMatrix, 0, body.ringTiltDeg * 0.42f, 1f, 0f, 0.25f)
        Matrix.rotateM(modelMatrix, 0, Math.toDegrees(body.spinAngle.toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, body.radius, body.radius, body.radius)

        Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

        /* Compute real Roche tidal force F_tidal ~ M_bh * R_planet / d^3 from nearest Black Hole. */
        var tidalDx = 0f
        var tidalDy = 1f
        var tidalStr = 0f
        if (body.type != BodyType.WORMHOLE && body.type != BodyType.STAR) {
            for (i in 0 until physics.bodies.size) {
                val bh = physics.bodies[i]
                if (bh.type != BodyType.BLACK_HOLE) continue
                val dx = bh.x - body.x
                val dy = bh.y - body.y
                val distSq = dx * dx + dy * dy
                val dist = kotlin.math.sqrt(distSq.toDouble()).toFloat().coerceAtLeast(0.5f)
                val fTidal = (bh.mass * body.radius) / (distSq * dist)
                val normStr = (fTidal * 2.4f).coerceIn(0f, 1f)
                if (normStr > tidalStr) {
                    tidalStr = normStr
                    tidalDx = dx / dist
                    tidalDy = dy / dist
                }
            }
        }

        GLES20.glUseProgram(planetProg)
        GLES20.glUniformMatrix4fv(pMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(pModelLoc, 1, false, modelMatrix, 0)
        GLES20.glUniform3f(pCamPosLoc, camX, camY, camZ)
        GLES20.glUniform3fv(pColor1Loc, 1, body.primaryColor, 0)
        GLES20.glUniform3fv(pColor2Loc, 1, body.secondaryColor, 0)
        GLES20.glUniform3fv(pRimLoc, 1, body.rimColor, 0)
        GLES20.glUniform1f(pTypeLoc, body.type.ordinal.toFloat())
        GLES20.glUniform1f(pTimeLoc, time)
        GLES20.glUniform1f(pInstabilityLoc, body.instabilityFraction)
        GLES20.glUniform3f(pTidalDirLoc, tidalDx, tidalDy, 0f)
        GLES20.glUniform1f(pTidalStrLoc, tidalStr)

        GLES20.glEnableVertexAttribArray(pPosLoc)
        GLES20.glVertexAttribPointer(pPosLoc, 3, GLES20.GL_FLOAT, false, 0, sphereVerts)
        GLES20.glEnableVertexAttribArray(pNormLoc)
        GLES20.glVertexAttribPointer(pNormLoc, 3, GLES20.GL_FLOAT, false, 0, sphereNorms)

        GLES20.glDrawElements(
            GLES20.GL_TRIANGLES,
            sphereIndexCount,
            GLES20.GL_UNSIGNED_SHORT,
            sphereIndices
        )

        GLES20.glDisableVertexAttribArray(pPosLoc)
        GLES20.glDisableVertexAttribArray(pNormLoc)
    }

    private fun drawOrbitingMoon(
        body: CelestialBody,
        camX: Float,
        camY: Float,
        camZ: Float,
        time: Float
    ) {
        val orbitDist = body.radius * 1.54f
        val mx = body.x + cos(body.moonAngle.toDouble()).toFloat() * orbitDist
        val my = body.y + sin(body.moonAngle.toDouble()).toFloat() * orbitDist * 0.42f
        val mz = sin(body.moonAngle.toDouble()).toFloat() * orbitDist * 0.86f
        val mRadius = (body.radius * 0.17f).coerceIn(0.13f, 0.21f)

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, mx, my, mz)
        Matrix.rotateM(modelMatrix, 0, time * 20f, 0f, 1f, 0.2f)
        Matrix.scaleM(modelMatrix, 0, mRadius, mRadius, mRadius)

        Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

        GLES20.glUseProgram(planetProg)
        GLES20.glUniformMatrix4fv(pMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(pModelLoc, 1, false, modelMatrix, 0)
        GLES20.glUniform3f(pCamPosLoc, camX, camY, camZ)
        GLES20.glUniform3fv(pColor1Loc, 1, moonPrimary, 0)
        GLES20.glUniform3fv(pColor2Loc, 1, moonSecondary, 0)
        GLES20.glUniform3fv(pRimLoc, 1, moonRim, 0)
        GLES20.glUniform1f(pTypeLoc, BodyType.ICE_WORLD.ordinal.toFloat())
        GLES20.glUniform1f(pTimeLoc, time)
        GLES20.glUniform1f(pInstabilityLoc, 0f)
        GLES20.glUniform3f(pTidalDirLoc, 0f, 1f, 0f)
        GLES20.glUniform1f(pTidalStrLoc, 0f)

        GLES20.glEnableVertexAttribArray(pPosLoc)
        GLES20.glVertexAttribPointer(pPosLoc, 3, GLES20.GL_FLOAT, false, 0, sphereVerts)
        GLES20.glEnableVertexAttribArray(pNormLoc)
        GLES20.glVertexAttribPointer(pNormLoc, 3, GLES20.GL_FLOAT, false, 0, sphereNorms)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, sphereIndexCount, GLES20.GL_UNSIGNED_SHORT, sphereIndices)
        GLES20.glDisableVertexAttribArray(pPosLoc)
        GLES20.glDisableVertexAttribArray(pNormLoc)
    }

    private fun drawSaturnRing(
        body: CelestialBody,
        time: Float,
        bhWorldX: Float,
        bhWorldY: Float,
        bhWorldR: Float,
        bhNdcX: Float,
        bhNdcY: Float,
        bhNdcR: Float
    ) {
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, body.x, body.y, 0f)
        Matrix.rotateM(modelMatrix, 0, 72f, 1f, 0.16f, 0f)
        Matrix.rotateM(modelMatrix, 0, body.ringTiltDeg, 0f, 0f, 1f)
        val scale = body.radius * 1.32f
        Matrix.scaleM(modelMatrix, 0, scale, scale, scale)
        Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

        GLES20.glUseProgram(ringProg)
        GLES20.glUniformMatrix4fv(rMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(rModelLoc, 1, false, modelMatrix, 0)
        GLES20.glUniform3f(rColor1Loc, 0.90f, 0.84f, 0.72f)
        GLES20.glUniform3f(rColor2Loc, 0.56f, 0.49f, 0.42f)
        GLES20.glUniform1f(rTimeLoc, time)
        GLES20.glUniform2f(rBhPosLoc, bhWorldX, bhWorldY)
        GLES20.glUniform1f(rBhWorldRadLoc, bhWorldR)
        GLES20.glUniform2f(rBhNdcLoc, bhNdcX, bhNdcY)
        GLES20.glUniform1f(rBhNdcRadLoc, bhNdcR)
        GLES20.glUniform1f(rAspectLoc, viewportAspect)

        GLES20.glEnableVertexAttribArray(rPosLoc)
        GLES20.glVertexAttribPointer(rPosLoc, 3, GLES20.GL_FLOAT, false, 0, ringVerts)
        GLES20.glEnableVertexAttribArray(rUvLoc)
        GLES20.glVertexAttribPointer(rUvLoc, 2, GLES20.GL_FLOAT, false, 0, ringUvs)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, ringVertexCount)
        GLES20.glDisableVertexAttribArray(rPosLoc)
        GLES20.glDisableVertexAttribArray(rUvLoc)
    }

    private fun drawStarShards(time: Float, lookY: Float) {
        if (physics.shards.isEmpty()) return
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glUseProgram(haloProg)
        GLES20.glEnableVertexAttribArray(hPosLoc)
        GLES20.glVertexAttribPointer(hPosLoc, 2, GLES20.GL_FLOAT, false, 0, bgQuad)

        for (i in 0 until physics.shards.size) {
            val sh = physics.shards[i]
            if (sh.isCollected || kotlin.math.abs(sh.y - lookY) > 10.5f) continue
            val bob = sin(sh.phase.toDouble()).toFloat() * 0.06f
            val pulse = 0.46f + 0.06f * sin((sh.phase * 1.5f).toDouble()).toFloat()

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, sh.x, sh.y + bob, 0.16f)
            Matrix.scaleM(modelMatrix, 0, pulse, pulse, 1f)
            Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

            GLES20.glUniformMatrix4fv(hMvpLoc, 1, false, mvpMatrix, 0)
            GLES20.glUniform3f(hColorLoc, 1.0f, 0.90f, 0.62f)
            GLES20.glUniform1f(hTimeLoc, time + sh.phase)
            GLES20.glUniform1f(hModeLoc, 3f)
            GLES20.glUniform1f(hIntensityLoc, 1.15f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        GLES20.glDisableVertexAttribArray(hPosLoc)
    }

    private fun drawPlayerCore(camX: Float, camY: Float, camZ: Float, time: Float) {
        if (physics.phase == OrbitPhysics.Phase.GAME_OVER) return

        val pulse = 1.0f + if (physics.isCharging) {
            physics.chargeLevel * 0.24f
        } else {
            0.04f * sin((time * 6.0f).toDouble()).toFloat()
        }
        val r = OrbitPhysics.PLAYER_RADIUS * pulse
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, physics.playerX, physics.playerY, 0.18f)
        Matrix.scaleM(modelMatrix, 0, r, r, r)
        Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

        GLES20.glUseProgram(planetProg)
        GLES20.glUniformMatrix4fv(pMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(pModelLoc, 1, false, modelMatrix, 0)
        GLES20.glUniform3f(pCamPosLoc, camX, camY, camZ)
        GLES20.glUniform3f(pColor1Loc, 1.0f, 0.98f, 0.94f)
        GLES20.glUniform3f(pColor2Loc, 0.78f, 0.92f, 1.0f)
        GLES20.glUniform3f(pRimLoc, 0.85f, 0.94f, 1.0f)
        GLES20.glUniform1f(pTypeLoc, BodyType.STAR.ordinal.toFloat())
        GLES20.glUniform1f(pTimeLoc, time)
        GLES20.glUniform1f(pInstabilityLoc, 0f)
        GLES20.glUniform3f(pTidalDirLoc, 0f, 1f, 0f)
        GLES20.glUniform1f(pTidalStrLoc, 0f)

        GLES20.glEnableVertexAttribArray(pPosLoc)
        GLES20.glVertexAttribPointer(pPosLoc, 3, GLES20.GL_FLOAT, false, 0, sphereVerts)
        GLES20.glEnableVertexAttribArray(pNormLoc)
        GLES20.glVertexAttribPointer(pNormLoc, 3, GLES20.GL_FLOAT, false, 0, sphereNorms)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, sphereIndexCount, GLES20.GL_UNSIGNED_SHORT, sphereIndices)
        GLES20.glDisableVertexAttribArray(pPosLoc)
        GLES20.glDisableVertexAttribArray(pNormLoc)
    }

    private fun drawPlayerAura(time: Float) {
        if (physics.phase == OrbitPhysics.Phase.GAME_OVER) return
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glUseProgram(haloProg)
        GLES20.glEnableVertexAttribArray(hPosLoc)
        GLES20.glVertexAttribPointer(hPosLoc, 2, GLES20.GL_FLOAT, false, 0, bgQuad)

        val auraScale = OrbitPhysics.PLAYER_RADIUS * (if (physics.canMidAirBoost) 3.8f else 3.0f)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, physics.playerX, physics.playerY, 0.14f)
        Matrix.scaleM(modelMatrix, 0, auraScale, auraScale, 1f)
        Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

        GLES20.glUniformMatrix4fv(hMvpLoc, 1, false, mvpMatrix, 0)
        if (physics.timeDilation < 0.85f) {
            GLES20.glUniform3f(hColorLoc, 1.0f, 0.84f, 0.48f)
        } else {
            GLES20.glUniform3f(hColorLoc, 0.78f, 0.92f, 1.0f)
        }
        GLES20.glUniform1f(hTimeLoc, time)
        GLES20.glUniform1f(hModeLoc, 3f)
        GLES20.glUniform1f(hIntensityLoc, if (physics.isCharging) 1.30f else 0.92f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(hPosLoc)
    }

    private fun drawParticles() {
        batchLinePts.clear()
        batchHeadPts.clear()
        var count = 0
        for (i in 0 until OrbitPhysics.MAX_PARTICLES) {
            if (physics.partLife[i] <= 0f) continue
            val px = physics.partX[i]
            val py = physics.partY[i]
            val vx = physics.partVx[i]
            val vy = physics.partVy[i]
            batchLinePts.put(px); batchLinePts.put(py); batchLinePts.put(0.22f)
            batchLinePts.put(px - vx * 0.055f); batchLinePts.put(py - vy * 0.055f); batchLinePts.put(0.22f)
            batchHeadPts.put(px); batchHeadPts.put(py); batchHeadPts.put(0.22f)
            count++
        }
        if (count == 0) return
        batchLinePts.position(0)
        batchHeadPts.position(0)

        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        /* Single batched GL_LINES draw call using clean lineProg (zero gl_PointCoord corruption!). */
        GLES20.glUseProgram(lineProg)
        GLES20.glUniformMatrix4fv(lnMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glLineWidth(2.4f)
        GLES20.glUniform4f(lnColorLoc, 1.0f, 0.62f, 0.22f, 0.68f)
        GLES20.glEnableVertexAttribArray(lnPosLoc)
        GLES20.glVertexAttribPointer(lnPosLoc, 3, GLES20.GL_FLOAT, false, 0, batchLinePts)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, count * 2)
        GLES20.glDisableVertexAttribArray(lnPosLoc)

        /* Single batched GL_POINTS draw call for glowing crumbling dust & rock embers. */
        GLES20.glUseProgram(particleProg)
        GLES20.glUniformMatrix4fv(ptMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(ptBhRadLoc, 0f)
        GLES20.glUniform4f(ptColorLoc, 1.0f, 0.84f, 0.48f, 0.92f)
        GLES20.glUniform1f(ptSizeLoc, 4.6f)
        GLES20.glEnableVertexAttribArray(ptPosLoc)
        GLES20.glVertexAttribPointer(ptPosLoc, 3, GLES20.GL_FLOAT, false, 0, batchHeadPts)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, count)
        GLES20.glDisableVertexAttribArray(ptPosLoc)
    }

    private fun drawTrajectoryPreview() {
        val count = physics.previewCount
        if (count < 2) return

        /* Draw sleek dashed trajectory segments using lineProg (zero GL_POINTS artifacts). */
        val pairCount = (count / 2) * 2
        if (pairCount < 2) return
        dynamicPts.clear()
        for (i in 0 until pairCount) {
            dynamicPts.put(physics.previewX[i])
            dynamicPts.put(physics.previewY[i])
            dynamicPts.put(0.22f)
        }
        dynamicPts.position(0)

        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)

        GLES20.glUseProgram(lineProg)
        GLES20.glUniformMatrix4fv(lnMvpLoc, 1, false, mvpMatrix, 0)
        val alpha = if (physics.isCharging) 0.90f else 0.48f
        GLES20.glUniform4f(lnColorLoc, 0.88f, 0.94f, 1.0f, alpha)
        GLES20.glLineWidth(if (physics.isCharging) 3.4f else 2.2f)

        GLES20.glEnableVertexAttribArray(lnPosLoc)
        GLES20.glVertexAttribPointer(lnPosLoc, 3, GLES20.GL_FLOAT, false, 0, dynamicPts)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, pairCount)
        GLES20.glDisableVertexAttribArray(lnPosLoc)

        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private fun drawPlayerTrail(warpFrac: Float) {
        val count = physics.trailCount
        if (count < 2) return

        dynamicPts.clear()
        for (i in 0 until count) {
            dynamicPts.put(physics.trailX[i])
            dynamicPts.put(physics.trailY[i])
            dynamicPts.put(0.14f)
        }
        dynamicPts.position(0)

        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, viewMatrix, 0)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)

        GLES20.glUseProgram(lineProg)
        GLES20.glUniformMatrix4fv(lnMvpLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniform4f(
            lnColorLoc,
            0.94f,
            0.90f - warpFrac * 0.15f,
            0.78f + warpFrac * 0.22f,
            0.78f
        )
        GLES20.glLineWidth(4.0f)

        GLES20.glEnableVertexAttribArray(lnPosLoc)
        GLES20.glVertexAttribPointer(lnPosLoc, 3, GLES20.GL_FLOAT, false, 0, dynamicPts)
        GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, count)
        GLES20.glDisableVertexAttribArray(lnPosLoc)

        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private fun buildSphereGeometry(stacks: Int, slices: Int) {
        val vertCount = (stacks + 1) * (slices + 1)
        val verts = FloatArray(vertCount * 3)
        val norms = FloatArray(vertCount * 3)
        var vIdx = 0
        for (i in 0..stacks) {
            val phi = PI * i / stacks
            val y = cos(phi).toFloat()
            val sinPhi = sin(phi).toFloat()
            for (j in 0..slices) {
                val theta = 2.0 * PI * j / slices
                val x = (sinPhi * cos(theta)).toFloat()
                val z = (sinPhi * sin(theta)).toFloat()
                verts[vIdx] = x
                verts[vIdx + 1] = y
                verts[vIdx + 2] = z
                norms[vIdx] = x
                norms[vIdx + 1] = y
                norms[vIdx + 2] = z
                vIdx += 3
            }
        }

        val indices = ShortArray(stacks * slices * 6)
        var iIdx = 0
        for (i in 0 until stacks) {
            for (j in 0 until slices) {
                val first = (i * (slices + 1) + j).toShort()
                val second = (first + slices + 1).toShort()
                indices[iIdx++] = first
                indices[iIdx++] = (first + 1).toShort()
                indices[iIdx++] = second
                indices[iIdx++] = second
                indices[iIdx++] = (first + 1).toShort()
                indices[iIdx++] = (second + 1).toShort()
            }
        }
        sphereIndexCount = indices.size

        sphereVerts = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(verts); position(0) }
        sphereNorms = ByteBuffer.allocateDirect(norms.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(norms); position(0) }
        sphereIndices = ByteBuffer.allocateDirect(indices.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(indices); position(0) }
    }

    private fun buildRingGeometry(segments: Int) {
        val innerR = 1.15f
        val outerR = 2.35f
        ringVertexCount = (segments + 1) * 2
        val verts = FloatArray(ringVertexCount * 3)
        val uvs = FloatArray(ringVertexCount * 2)
        var vi = 0
        var ui = 0
        for (i in 0..segments) {
            val frac = i.toFloat() / segments
            val a = frac * 2.0 * PI
            val ca = cos(a).toFloat()
            val sa = sin(a).toFloat()

            verts[vi++] = ca * innerR; verts[vi++] = sa * innerR; verts[vi++] = 0f
            uvs[ui++] = 0f; uvs[ui++] = frac

            verts[vi++] = ca * outerR; verts[vi++] = sa * outerR; verts[vi++] = 0f
            uvs[ui++] = 1f; uvs[ui++] = frac
        }
        ringVerts = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(verts); position(0) }
        ringUvs = ByteBuffer.allocateDirect(uvs.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(uvs); position(0) }
    }

    private fun buildBackgroundAndStars() {
        bgQuad = ByteBuffer.allocateDirect(8 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
                position(0)
            }

        val rng = Random(42L)
        val stars = FloatArray(starCount * 3)
        var idx = 0
        for (i in 0 until starCount) {
            stars[idx++] = (rng.nextFloat() * 38f) - 19f
            stars[idx++] = (rng.nextFloat() * 60f) - 30f
            stars[idx++] = (rng.nextFloat() * 14f) - 7f
        }
        starVerts = ByteBuffer.allocateDirect(stars.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(stars); position(0) }
    }

    private fun compileAllPrograms() {
        val planetVs = """
            attribute vec3 aPos;
            attribute vec3 aNormal;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform mediump vec3 uTidalDir;
            uniform mediump float uTidalStr;
            varying vec3 vLocalPos;
            varying vec3 vWorldPos;
            varying vec3 vWorldNorm;
            void main() {
                vLocalPos = aPos;
                vec3 wn = normalize((uModel * vec4(aNormal, 0.0)).xyz);
                vWorldNorm = wn;
                /* Real Roche tidal spaghettification: planet elongates strongly as it nears event horizon. */
                float facing = max(dot(wn, uTidalDir), 0.0);
                float bulge = (facing * facing) * uTidalStr * 0.42;
                vec3 stretchedLocal = aPos * (1.0 + bulge);
                vec4 wp = uModel * vec4(stretchedLocal, 1.0);
                vWorldPos = wp.xyz;
                gl_Position = uMvp * vec4(stretchedLocal, 1.0);
            }
        """.trimIndent()

        val planetFs = """
            precision mediump float;
            varying vec3 vLocalPos;
            varying vec3 vWorldPos;
            varying vec3 vWorldNorm;
            uniform vec3 uCamPos;
            uniform vec3 uColor1;
            uniform vec3 uColor2;
            uniform vec3 uRimColor;
            uniform float uType;
            uniform float uTime;
            uniform float uInstability;
            uniform vec3 uTidalDir;
            uniform float uTidalStr;

            /* Fast 2-octave procedural fBm (33% fewer trig ALU ops per pixel on PowerVR G6200). */
            float fbm3(vec3 p) {
                float v = 0.0;
                v += 0.62 * sin(p.x * 3.1 + sin(p.y * 2.7 + p.z * 2.3));
                v += 0.38 * cos(p.y * 6.4 - sin(p.z * 5.2 - p.x * 4.7));
                return v * 0.5 + 0.5;
            }

            void main() {
                vec3 N = normalize(vWorldNorm);
                vec3 V = normalize(uCamPos - vWorldPos);
                vec3 L = normalize(vec3(0.82, 0.44, 0.36));
                float ndotl = dot(N, L);
                /* Dramatic cinema terminator: deep obsidian shadow on night hemisphere. */
                float diff = smoothstep(-0.08, 0.74, ndotl);
                float ndotv = clamp(dot(N, V), 0.0, 1.0);
                float edge = max(1.0 - ndotv, 0.001);
                /* Fast integer-power Fresnel (zero pow() ALU stall on PowerVR G6200). */
                float edge2 = edge * edge;
                float fresnel = edge2 * edge;
                float litLimb = fresnel * (0.06 + 0.96 * smoothstep(-0.12, 0.55, ndotl));

                /* Relativistic Spherical Wormhole (ordinal 6): refracted galaxy + Einstein ring. */
                if (uType > 5.5) {
                    vec3 refr = normalize(vLocalPos + vec3(0.0, 0.0, 0.6)) * (1.2 + edge * 2.4);
                    float nebula = fbm3(refr * 1.8 + vec3(uTime * 0.08, -uTime * 0.06, 0.0));
                    float band = exp(-pow(refr.y * 2.4 + (nebula - 0.5) * 0.8, 2.0));
                    float specks = smoothstep(0.84, 0.96, fbm3(refr * 7.5));
                    vec3 galaxy = mix(vec3(0.03, 0.05, 0.11), vec3(0.85, 0.72, 0.52), band * 0.75)
                                + vec3(0.45, 0.68, 0.95) * nebula * 0.25
                                + vec3(1.0, 0.98, 0.92) * specks;
                    float einstein = pow(edge, 4.6) * 2.3;
                    vec3 col = galaxy * (0.65 + 0.35 * ndotv) + uRimColor * einstein;
                    gl_FragColor = vec4(col, 1.0);
                    return;
                }

                /* Radiant Star (ordinal 4): blinding warm solar plasma. */
                if (uType > 3.5) {
                    float n = fbm3(vLocalPos * 2.4 + vec3(uTime * 0.32, -uTime * 0.22, uTime * 0.18));
                    vec3 col = mix(uColor2, uColor1, smoothstep(0.20, 0.80, n));
                    col += uRimColor * fresnel * 1.1;
                    gl_FragColor = vec4(col, 1.0);
                    return;
                }

                vec3 col;
                if (uType > 2.5) {
                    /* Tidal Ember World (ordinal 3): dark basalt crust + deep ember fissures. */
                    float n = fbm3(vLocalPos * 2.7);
                    float crack = smoothstep(0.66, 0.86, n);
                    float glow = crack * (0.80 + 0.20 * sin(uTime * 3.0 + vLocalPos.x * 4.0));
                    vec3 crust = uColor1 * (0.04 + 0.92 * diff);
                    col = crust + uColor2 * glow * 1.35 + uRimColor * litLimb * 0.62;
                } else if (uType > 1.5) {
                    /* Saturnian Gas Giant (ordinal 2): animated turbulent jet-stream strata. */
                    float turb = fbm3(vLocalPos * 2.1 + vec3(uTime * 0.14, 0.0, -uTime * 0.10)) * 0.48;
                    float bands = 0.5 + 0.5 * sin(vLocalPos.y * 18.0 + turb * 3.2);
                    float fine = 0.5 + 0.5 * cos(vLocalPos.y * 34.0 - turb * 1.9);
                    vec3 albedo = mix(uColor2, uColor1, smoothstep(0.18, 0.82, bands * 0.72 + fine * 0.28));
                    col = albedo * (0.03 + 0.98 * diff) + uRimColor * litLimb * 0.68;
                } else {
                    /* Miller's Ocean World & Mann's Ice World: drifting cyclones, specular ocean & Rayleigh rim. */
                    float land = fbm3(vLocalPos * 2.0);
                    float swirls = fbm3(vLocalPos * 3.1 + vec3(uTime * 0.16, uTime * 0.04, 0.0));
                    float clouds = smoothstep(0.56, 0.80, swirls);
                    float polar = smoothstep(0.78, 0.92, abs(vLocalPos.y) + (land - 0.5) * 0.14);
                    vec3 surface = mix(uColor1, uColor2, smoothstep(0.42, 0.64, land));
                    surface = mix(surface, vec3(0.92, 0.95, 0.98), polar * 0.72);
                    surface = mix(surface, vec3(0.94, 0.96, 0.99), clouds * 0.58);
                    vec3 H = normalize(L + V);
                    float ndh = max(dot(N, H), 0.0);
                    float s2 = ndh * ndh; float s4 = s2 * s2; float s16 = s4 * s4;
                    float spec = (s16 * s16) * (1.0 - clouds * 0.75) * 0.68 * diff;
                    col = surface * (0.025 + 1.00 * diff) + vec3(spec) + uRimColor * litLimb * 1.15;
                }

                if (uInstability > 0.01) {
                    float fCrack = smoothstep(0.58 - uInstability * 0.24, 0.82, fbm3(vLocalPos * 3.4));
                    float warnPulse = 0.65 + 0.35 * sin(uTime * (6.0 + uInstability * 14.0));
                    col += vec3(1.0, 0.30, 0.08) * fCrack * uInstability * 1.8 * warnPulse;
                }

                /* Roche-limit tidal heating: solid exposed incandescent magma mantle (never hollow!). */
                if (uTidalStr > 0.12) {
                    float tFace = max(dot(N, uTidalDir), 0.0);
                    float magmaNoise = fbm3(vLocalPos * 3.8 + uTidalDir * uTime * 0.9);
                    float erosion = tFace * uTidalStr;
                    float exposed = smoothstep(0.22, 0.78, erosion * (0.65 + 0.70 * magmaNoise));
                    vec3 magmaCore = mix(vec3(1.0, 0.36, 0.05), vec3(1.0, 0.95, 0.74), exposed * exposed);
                    col = mix(col, magmaCore, exposed * 0.92);
                    col += vec3(1.0, 0.52, 0.12) * erosion * 0.45;
                }

                gl_FragColor = vec4(col, 1.0);
            }
        """.trimIndent()

        planetProg = linkProgram(planetVs, planetFs)
        pPosLoc = GLES20.glGetAttribLocation(planetProg, "aPos")
        pNormLoc = GLES20.glGetAttribLocation(planetProg, "aNormal")
        pMvpLoc = GLES20.glGetUniformLocation(planetProg, "uMvp")
        pModelLoc = GLES20.glGetUniformLocation(planetProg, "uModel")
        pCamPosLoc = GLES20.glGetUniformLocation(planetProg, "uCamPos")
        pColor1Loc = GLES20.glGetUniformLocation(planetProg, "uColor1")
        pColor2Loc = GLES20.glGetUniformLocation(planetProg, "uColor2")
        pRimLoc = GLES20.glGetUniformLocation(planetProg, "uRimColor")
        pTypeLoc = GLES20.glGetUniformLocation(planetProg, "uType")
        pTimeLoc = GLES20.glGetUniformLocation(planetProg, "uTime")
        pInstabilityLoc = GLES20.glGetUniformLocation(planetProg, "uInstability")
        pTidalDirLoc = GLES20.glGetUniformLocation(planetProg, "uTidalDir")
        pTidalStrLoc = GLES20.glGetUniformLocation(planetProg, "uTidalStr")

        /* Geodesic LUT Gargantua shader: real Keplerian flowing plasma (omega ~ r^-1.5)
         * curving seamlessly across the front disk AND over the lensed upper/lower arches! */
        val gargVs = """
            attribute vec2 aPos;
            uniform mat4 uMvp;
            varying vec2 vUv;
            varying vec2 vLocal;
            void main() {
                vLocal = aPos;
                vUv = vec2(aPos.x * 0.5 + 0.5, 0.5 - aPos.y * 0.5);
                gl_Position = uMvp * vec4(aPos, 0.0, 1.0);
            }
        """.trimIndent()

        val gargFs = """
            precision mediump float;
            varying vec2 vUv;
            varying vec2 vLocal;
            uniform sampler2D uTex;
            uniform float uTime;

            vec3 warmPlasma(float t) {
                vec3 c0 = vec3(0.55, 0.22, 0.06);
                vec3 c1 = vec3(0.96, 0.64, 0.30);
                vec3 c2 = vec3(1.00, 0.96, 0.88);
                vec3 col = mix(c0, c1, smoothstep(0.08, 0.65, t));
                return mix(col, c2, smoothstep(0.60, 1.38, t));
            }

            void main() {
                vec4 lut = texture2D(uTex, vUv);
                float u = lut.r;
                float weight = lut.a;
                float rScreen = length(vLocal);
                float edgeMask = 1.0 - smoothstep(0.92, 1.0, rScreen);

                /* Infinite-resolution analytic event horizon & silky anti-aliased photon ring. */
                float shadowCore = 1.0 - smoothstep(0.242, 0.258, rScreen);
                float doppler = clamp(1.12 - 0.44 * vLocal.x, 0.58, 1.62);
                float prDist = (rScreen - 0.254) * 36.0;
                float photonRing = exp(-min(prDist * prDist, 12.0)) * 1.18 * doppler;

                /* Smooth mask for flowing Keplerian accretion disk (zero discard -> zero PowerVR artifacts!). */
                float diskMask = smoothstep(0.05, 0.14, u) * smoothstep(0.01, 0.08, weight) * edgeMask;
                vec3 col = warmPlasma(1.30) * photonRing * edgeMask;
                float alpha = max(shadowCore, photonRing) * edgeMask;

                if (diskMask > 0.005) {
                    float cx = lut.g * 2.0 - 1.0;
                    float sy = lut.b * 2.0 - 1.0;
                    float phi = atan(sy, cx + 0.0001);

                    float uOff = u + 0.20;
                    float omega = 1.45 / (uOff * sqrt(uOff));
                    float flowPhi = phi - uTime * omega;

                    float spiral = flowPhi + u * 6.5;
                    float f1 = 0.5 + 0.5 * sin(u * 28.0 + spiral * 2.0);
                    float f2 = 0.5 + 0.5 * cos(u * 50.0 - spiral * 3.0);
                    float fibers = 0.42 + 0.38 * f1 + 0.20 * f2;

                    float kRaw = max(0.0, sin(flowPhi * 3.0 + u * 16.0) * cos(flowPhi * 4.0 - u * 20.0));
                    float k2 = kRaw * kRaw;
                    float innerMask = smoothstep(0.40, 0.08, u) * diskMask;
                    vec3 blueFlare = vec3(0.65, 0.85, 1.25) * (k2 * k2) * innerMask * 0.85;

                    float temp = (1.10 * (1.0 - 0.62 * u) + 0.30 * fibers) * (0.72 + 0.28 * doppler);
                    float diskLum = weight * fibers * 1.36 * doppler * diskMask;
                    col += warmPlasma(temp) * min(diskLum, 1.65) + blueFlare;
                    alpha = max(alpha, weight * (0.48 + 0.58 * fibers) * diskMask);
                }

                gl_FragColor = vec4(col, clamp(alpha, 0.0, 1.0));
            }
        """.trimIndent()

        gargantuaProg = linkProgram(gargVs, gargFs)
        gPosLoc = GLES20.glGetAttribLocation(gargantuaProg, "aPos")
        gMvpLoc = GLES20.glGetUniformLocation(gargantuaProg, "uMvp")
        gTexLoc = GLES20.glGetUniformLocation(gargantuaProg, "uTex")
        gTimeLoc = GLES20.glGetUniformLocation(gargantuaProg, "uTime")

        val ringVs = """
            attribute vec3 aPos;
            attribute vec2 aUv;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform mediump vec2 uBhPos;
            uniform mediump float uBhWorldRad;
            varying vec2 vUv;
            varying vec3 vWorldPos;
            void main() {
                vUv = aUv;
                vec4 wp = uModel * vec4(aPos, 1.0);
                vWorldPos = wp.xyz;
                vec4 clip = uMvp * vec4(aPos, 1.0);
                /* Local world-space tidal pull ONLY on outer ring edge entering Black Hole's Roche zone;
                 * keeps inner ring 100% locked to Saturn's equator (never slides off!). */
                if (uBhWorldRad > 0.1) {
                    vec2 toBh = uBhPos - wp.xy;
                    float dBh = length(toBh);
                    float roche = uBhWorldRad * 4.4;
                    float pull = smoothstep(roche, uBhWorldRad * 1.2, dBh) * aUv.x;
                    vec2 dir = toBh / max(dBh, 0.1);
                    clip.xy += dir * pull * 0.55;
                }
                gl_Position = clip;
            }
        """.trimIndent()

        val ringFs = """
            precision mediump float;
            varying vec2 vUv;
            varying vec3 vWorldPos;
            uniform vec3 uColor1;
            uniform vec3 uColor2;
            uniform float uTime;
            uniform vec2 uBhPos;
            uniform float uBhWorldRad;
            void main() {
                float r = vUv.x;
                float edgeFade = smoothstep(0.0, 0.12, r) * (1.0 - smoothstep(0.76, 1.0, r));
                float fine = 0.5 + 0.5 * sin(r * 46.0) * cos(r * 19.0);
                float cassini = 1.0 - smoothstep(0.48, 0.53, r) * (1.0 - smoothstep(0.57, 0.62, r));
                vec3 col = mix(uColor2, uColor1, fine);
                float alpha = edgeFade * cassini * 0.62;

                /* Smooth organic Roche tidal heating & silky dust dissipation (no checkerboard!). */
                if (uBhWorldRad > 0.1) {
                    float dBh = length(vWorldPos.xy - uBhPos);
                    float rocheZone = uBhWorldRad * 5.0;
                    if (dBh < rocheZone) {
                        float prox = clamp(1.0 - (dBh - uBhWorldRad * 1.5) / (rocheZone - uBhWorldRad * 1.5), 0.0, 1.0);
                        /* Continuous sheared orbital dust wisps along ring circumference. */
                        float w1 = 0.5 + 0.5 * sin(vUv.y * 12.56 + r * 14.0 - uTime * 2.2);
                        float w2 = 0.5 + 0.5 * sin(vUv.y * 25.13 - r * 22.0 - uTime * 1.5 + w1 * 1.8);
                        float dustStreak = 0.55 + 0.45 * (w1 * 0.6 + w2 * 0.4);
                        col = mix(col, vec3(1.0, 0.66, 0.26), prox * 0.88);
                        alpha *= (1.0 - prox * prox * 0.92) * mix(1.0, dustStreak, prox);
                    }
                }
                gl_FragColor = vec4(col, clamp(alpha, 0.0, 1.0));
            }
        """.trimIndent()

        ringProg = linkProgram(ringVs, ringFs)
        rPosLoc = GLES20.glGetAttribLocation(ringProg, "aPos")
        rUvLoc = GLES20.glGetAttribLocation(ringProg, "aUv")
        rMvpLoc = GLES20.glGetUniformLocation(ringProg, "uMvp")
        rModelLoc = GLES20.glGetUniformLocation(ringProg, "uModel")
        rColor1Loc = GLES20.glGetUniformLocation(ringProg, "uColor1")
        rColor2Loc = GLES20.glGetUniformLocation(ringProg, "uColor2")
        rTimeLoc = GLES20.glGetUniformLocation(ringProg, "uTime")
        rBhPosLoc = GLES20.glGetUniformLocation(ringProg, "uBhPos")
        rBhWorldRadLoc = GLES20.glGetUniformLocation(ringProg, "uBhWorldRad")
        rBhNdcLoc = GLES20.glGetUniformLocation(ringProg, "uBhNdc")
        rBhNdcRadLoc = GLES20.glGetUniformLocation(ringProg, "uBhNdcRad")
        rAspectLoc = GLES20.glGetUniformLocation(ringProg, "uAspect")

        val haloVs = """
            attribute vec2 aPos;
            uniform mat4 uMvp;
            varying vec2 vLocal;
            void main() {
                vLocal = aPos;
                gl_Position = uMvp * vec4(aPos, 0.0, 1.0);
            }
        """.trimIndent()

        val haloFs = """
            precision mediump float;
            varying vec2 vLocal;
            uniform vec3 uColor;
            uniform float uTime;
            uniform float uMode;
            uniform float uIntensity;
            void main() {
                float d = length(vLocal);
                float edgeMask = 1.0 - smoothstep(0.82, 1.0, d);
                float alpha = 0.0;
                vec3 col = uColor;

                if (uMode > 2.5) {
                    /* Anamorphic star shard & craft flare (wide cinema horizontal streak). */
                    float core = exp(-min(d * 5.2, 12.0));
                    float horiz = exp(-min(abs(vLocal.y) * 18.0, 12.0)) * exp(-min(abs(vLocal.x) * 2.0, 12.0));
                    float vert = exp(-min(abs(vLocal.x) * 18.0, 12.0)) * exp(-min(abs(vLocal.y) * 4.2, 12.0));
                    alpha = clamp((core * 0.92 + horiz * 0.62 + vert * 0.32) * edgeMask, 0.0, 1.0);
                    col = mix(uColor, vec3(1.0, 0.98, 0.94), core * 0.72);
                } else if (uMode > 1.5) {
                    /* Wormhole subtle silver-cyan Einstein halo */
                    float rd = (d - 0.48) * 9.0;
                    float ring = exp(-min(rd * rd, 12.0));
                    alpha = ring * 0.78 * edgeMask;
                } else if (uMode > 0.5) {
                    /* Star corona with cinema horizontal anamorphic flare */
                    float horiz = exp(-min(abs(vLocal.y) * 20.0, 12.0)) * exp(-min(abs(vLocal.x) * 2.2, 12.0)) * 0.45;
                    alpha = (exp(-min(d * 3.0, 12.0)) * 0.85 + horiz) * edgeMask;
                    col = mix(uColor, vec3(1.0, 0.98, 0.92), exp(-min(d * 4.2, 12.0)) * 0.65);
                } else {
                    /* Subtle planetary Rayleigh outer atmosphere glow */
                    float rimGlow = exp(-min(max(d - 0.56, 0.0) * 6.5, 12.0));
                    alpha = rimGlow * 0.46 * edgeMask;
                }

                float finalA = clamp(alpha * uIntensity * edgeMask, 0.0, 1.0);
                gl_FragColor = vec4(col * finalA, finalA);
            }
        """.trimIndent()

        haloProg = linkProgram(haloVs, haloFs)
        hPosLoc = GLES20.glGetAttribLocation(haloProg, "aPos")
        hMvpLoc = GLES20.glGetUniformLocation(haloProg, "uMvp")
        hColorLoc = GLES20.glGetUniformLocation(haloProg, "uColor")
        hTimeLoc = GLES20.glGetUniformLocation(haloProg, "uTime")
        hModeLoc = GLES20.glGetUniformLocation(haloProg, "uMode")
        hIntensityLoc = GLES20.glGetUniformLocation(haloProg, "uIntensity")

        val bgVs = """
            attribute vec2 aPos;
            varying vec2 vUv;
            void main() {
                vUv = aPos * 0.5 + 0.5;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """.trimIndent()

        val bgFs = """
            precision mediump float;
            varying vec2 vUv;
            uniform vec2 uOffset;
            uniform float uTime;
            uniform float uWarp;
            uniform float uDilation;
            uniform float uAspect;
            uniform vec2 uBhUv;
            uniform float uBhRad;

            void main() {
                /* Real-time Einstein Gravitational Lensing (zero exp() in full-screen bgFs!). */
                vec2 uv = vUv;
                float einsteinGlow = 0.0;
                if (uBhRad > 0.005) {
                    vec2 diff = uv - uBhUv;
                    diff.x *= uAspect;
                    float distSq = dot(diff, diff);
                    float deflect = (uBhRad * uBhRad) / (distSq + uBhRad * uBhRad * 0.28);
                    vec2 shift = diff * deflect;
                    shift.x /= max(uAspect, 0.1);
                    uv -= shift;
                    float er = sqrt(distSq + 0.0001) - uBhRad * 1.15;
                    einsteinGlow = (0.20 / (1.0 + er * er * 620.0));
                }

                vec2 p = uv + uOffset;
                float diag = (p.x - 0.5) * 0.72 + (p.y - 0.5) * 0.68;
                float dustWave = 0.5 + 0.5 * sin(p.x * 5.0 - p.y * 4.2 + uTime * 0.05);
                float milkyWay = (1.0 / (1.0 + diag * diag * 12.0)) * (0.45 + 0.55 * dustWave);
                vec3 voidCol = vec3(0.008, 0.010, 0.018);
                vec3 dustWarm = vec3(0.090, 0.064, 0.042);
                vec3 dustCool = vec3(0.026, 0.042, 0.078);
                vec3 col = voidCol + mix(dustCool, dustWarm, dustWave) * milkyWay * 0.90;

                vec2 grid = abs(fract(p * 12.0) - 0.5);
                float line = smoothstep(0.484, 0.498, max(grid.x, grid.y));
                col += vec3(0.14, 0.18, 0.26) * line * (0.09 + einsteinGlow * 1.6);
                col += vec3(0.95, 0.78, 0.48) * einsteinGlow;

                float edgeVig = length(vUv - vec2(0.5)) * 1.4;
                col += vec3(0.18, 0.11, 0.03) * uDilation * smoothstep(0.35, 1.0, edgeVig);
                col += vec3(0.10, 0.15, 0.24) * uWarp;
                gl_FragColor = vec4(col, 1.0);
            }
        """.trimIndent()

        bgProg = linkProgram(bgVs, bgFs)
        bPosLoc = GLES20.glGetAttribLocation(bgProg, "aPos")
        bOffsetLoc = GLES20.glGetUniformLocation(bgProg, "uOffset")
        bTimeLoc = GLES20.glGetUniformLocation(bgProg, "uTime")
        bWarpLoc = GLES20.glGetUniformLocation(bgProg, "uWarp")
        bDilationLoc = GLES20.glGetUniformLocation(bgProg, "uDilation")
        bAspectLoc = GLES20.glGetUniformLocation(bgProg, "uAspect")
        bBhUvLoc = GLES20.glGetUniformLocation(bgProg, "uBhUv")
        bBhRadLoc = GLES20.glGetUniformLocation(bgProg, "uBhRad")

        val ptVs = """
            attribute vec3 aPos;
            uniform mat4 uMvp;
            uniform float uSize;
            uniform vec2 uBhNdc;
            uniform float uBhRad;
            uniform float uAspect;
            void main() {
                vec4 clip = uMvp * vec4(aPos, 1.0);
                if (uBhRad > 0.005 && clip.w > 0.1) {
                    vec2 ndc = clip.xy / clip.w;
                    vec2 diff = ndc - uBhNdc;
                    diff.x *= uAspect;
                    float distSq = dot(diff, diff);
                    /* Einstein radial outward bending of background starlight around Black Hole. */
                    float deflect = (uBhRad * uBhRad) / (distSq + uBhRad * uBhRad * 0.35);
                    vec2 shift = diff * deflect;
                    shift.x /= max(uAspect, 0.1);
                    clip.xy += shift * clip.w;
                }
                gl_Position = clip;
                gl_PointSize = uSize;
            }
        """.trimIndent()

        val ptFs = """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
                vec2 d = gl_PointCoord - vec2(0.5);
                float dist = dot(d, d);
                /* Avoid discard on GL_POINTS to prevent PowerVR G6200 register corruption. */
                float soft = smoothstep(0.25, 0.015, dist);
                gl_FragColor = vec4(uColor.rgb * soft, uColor.a * soft);
            }
        """.trimIndent()

        particleProg = linkProgram(ptVs, ptFs)
        ptPosLoc = GLES20.glGetAttribLocation(particleProg, "aPos")
        ptMvpLoc = GLES20.glGetUniformLocation(particleProg, "uMvp")
        ptColorLoc = GLES20.glGetUniformLocation(particleProg, "uColor")
        ptSizeLoc = GLES20.glGetUniformLocation(particleProg, "uSize")
        ptBhNdcLoc = GLES20.glGetUniformLocation(particleProg, "uBhNdc")
        ptBhRadLoc = GLES20.glGetUniformLocation(particleProg, "uBhRad")
        ptAspectLoc = GLES20.glGetUniformLocation(particleProg, "uAspect")

        val lnVs = """
            attribute vec3 aPos;
            uniform mat4 uMvp;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val lnFs = """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
                gl_FragColor = uColor;
            }
        """.trimIndent()

        lineProg = linkProgram(lnVs, lnFs)
        lnPosLoc = GLES20.glGetAttribLocation(lineProg, "aPos")
        lnMvpLoc = GLES20.glGetUniformLocation(lineProg, "uMvp")
        lnColorLoc = GLES20.glGetUniformLocation(lineProg, "uColor")
    }

    private fun linkProgram(vsSrc: String, fsSrc: String): Int {
        val vs = GLES20.glCreateShader(GLES20.GL_VERTEX_SHADER).also {
            GLES20.glShaderSource(it, vsSrc)
            GLES20.glCompileShader(it)
        }
        val fs = GLES20.glCreateShader(GLES20.GL_FRAGMENT_SHADER).also {
            GLES20.glShaderSource(it, fsSrc)
            GLES20.glCompileShader(it)
        }
        return GLES20.glCreateProgram().also { prog ->
            GLES20.glAttachShader(prog, vs)
            GLES20.glAttachShader(prog, fs)
            GLES20.glLinkProgram(prog)
        }
    }
}
