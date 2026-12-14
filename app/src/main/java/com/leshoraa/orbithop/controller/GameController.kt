/*
 * Copyright (C) 2026 FioRed OS - Created by Fioren (Leshoraa)
 */
package com.leshoraa.orbithop.controller

import android.app.Activity
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.leshoraa.orbithop.R
import com.leshoraa.orbithop.model.GyroParallax
import com.leshoraa.orbithop.model.OrbitPhysics
import com.leshoraa.orbithop.model.SoundEngine
import com.leshoraa.orbithop.view.CosmicRenderer
import com.leshoraa.orbithop.view.OrbitGLSurfaceView

/**
 * GameController - Coordinates OrbitPhysics, CosmicRenderer, GyroParallax,
 * SoundEngine, and the HUD overlay.
 */
class GameController(private val activity: Activity) {

    private val prefs = activity.getSharedPreferences("orbithop_prefs", Context.MODE_PRIVATE)
    private val physics = OrbitPhysics().apply {
        bestScore = prefs.getInt(KEY_BEST_SCORE, 0)
    }
    private val gyroParallax = GyroParallax(activity.applicationContext)
    private val sound = SoundEngine()

    private val glSurface: OrbitGLSurfaceView = activity.findViewById(R.id.gl_surface)
    private val tvScore: TextView = activity.findViewById(R.id.tv_score)
    private val tvBest: TextView = activity.findViewById(R.id.tv_best)
    private val tvBanner: TextView = activity.findViewById(R.id.tv_banner)
    private val tvDilation: TextView = activity.findViewById(R.id.tv_dilation)
    private val chargeTrack: FrameLayout = activity.findViewById(R.id.charge_track)
    private val chargeFill: View = activity.findViewById(R.id.charge_fill)
    private val tvHint: TextView = activity.findViewById(R.id.tv_hint)
    private val gameOverCard: LinearLayout = activity.findViewById(R.id.game_over_card)
    private val tvOverReason: TextView = activity.findViewById(R.id.tv_over_reason)
    private val tvOverScore: TextView = activity.findViewById(R.id.tv_over_score)
    private val tvOverBest: TextView = activity.findViewById(R.id.tv_over_best)
    private val btnRestart: TextView = activity.findViewById(R.id.btn_restart)

    private var hasLaunchedOnce = false

    fun initialize() {
        physics.setEventListener { ev ->
            activity.runOnUiThread { handlePhysicsEvent(ev) }
        }
        physics.reset()

        val renderer = CosmicRenderer(
            context = activity.applicationContext,
            physics = physics,
            gyroParallax = gyroParallax,
            onHudTick = { activity.runOnUiThread { syncHudTelemetry() } }
        )
        glSurface.setRenderer(renderer)

        glSurface.onPressDown = {
            glSurface.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            synchronized(physics) { physics.onTouchDown() }
        }
        glSurface.onPressUp = {
            if (!hasLaunchedOnce) {
                hasLaunchedOnce = true
                tvHint.animate().alpha(0f).setDuration(300L).start()
            }
            synchronized(physics) { physics.onTouchUp() }
        }
        btnRestart.setOnClickListener {
            btnRestart.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            synchronized(physics) { physics.reset() }
        }

        renderScores()
    }

    fun onResume() {
        gyroParallax.start()
        glSurface.onResume()
    }

    fun onPause() {
        gyroParallax.stop()
        glSurface.onPause()
    }

    private fun handlePhysicsEvent(ev: OrbitPhysics.Event) {
        if (ev.score > prefs.getInt(KEY_BEST_SCORE, 0)) {
            prefs.edit().putInt(KEY_BEST_SCORE, ev.score).apply()
        }
        renderScores()

        when (ev.type) {
            OrbitPhysics.EventType.RESET -> {
                gameOverCard.visibility = View.GONE
            }
            OrbitPhysics.EventType.LAUNCH -> {
                sound.playLaunch()
            }
            OrbitPhysics.EventType.BOOST -> {
                sound.playBoost()
                glSurface.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                showBanner(ev.label)
            }
            OrbitPhysics.EventType.SHARD -> {
                sound.playChime(ev.combo + 1)
                showBanner(ev.label)
            }
            OrbitPhysics.EventType.LANDED -> {
                sound.playChime(ev.combo)
                glSurface.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                if (ev.label.isNotEmpty()) showBanner(ev.label)
            }
            OrbitPhysics.EventType.SLINGSHOT -> {
                sound.playSlingshot()
                glSurface.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showBanner(ev.label)
            }
            OrbitPhysics.EventType.WARP -> {
                sound.playWarp()
                glSurface.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showBanner(ev.label)
            }
            OrbitPhysics.EventType.GAME_OVER -> {
                sound.playFail()
                tvOverReason.text = ev.label
                tvOverScore.text = ev.score.toString()
                tvOverBest.text = physics.bestScore.toString()
                gameOverCard.alpha = 0f
                gameOverCard.scaleX = 0.92f
                gameOverCard.scaleY = 0.92f
                gameOverCard.visibility = View.VISIBLE
                gameOverCard.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(240L)
                    .start()
            }
        }
    }

    private fun renderScores() {
        tvScore.text = physics.score.toString()
        tvBest.text = "BEST ${physics.bestScore}"
    }

    private fun showBanner(text: String) {
        tvBanner.text = text
        tvBanner.animate().cancel()
        tvBanner.alpha = 0f
        tvBanner.translationY = -12f
        tvBanner.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(180L)
            .withEndAction {
                tvBanner.animate()
                    .alpha(0f)
                    .setStartDelay(850L)
                    .setDuration(260L)
                    .start()
            }
            .start()
    }

    private fun syncHudTelemetry() {
        val charging: Boolean
        val level: Float
        val dilation: Float
        synchronized(physics) {
            charging = physics.isCharging
            level = physics.chargeLevel
            dilation = physics.timeDilation
        }
        if (charging) {
            if (chargeTrack.alpha < 0.9f) chargeTrack.alpha = 1f
            chargeFill.pivotX = 0f
            /* GPU-only scaleX transform: zero requestLayout() or SurfaceFlinger relayout! */
            chargeFill.scaleX = level.coerceIn(0.05f, 1.0f)
        } else if (chargeTrack.alpha > 0f) {
            chargeTrack.alpha = 0f
        }

        if (dilation < 0.93f) {
            tvDilation.text = String.format("TIME %.2fx • GRAV WELL", dilation)
            if (tvDilation.alpha < 0.9f) tvDilation.alpha = 1f
        } else if (tvDilation.alpha > 0f) {
            tvDilation.alpha = 0f
        }
    }

    companion object {
        private const val KEY_BEST_SCORE = "best_score"
    }
}
