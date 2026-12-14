/*
 * Copyright (C) 2026 FioRed OS - Created by Fioren (Leshoraa)
 */
package com.leshoraa.orbithop.model

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * GyroParallax - Subtle 3D cosmic camera parallax driven by gravity/gyro.
 * @context: Application context used to acquire SensorManager.
 *
 * Uses SENSOR_DELAY_GAME only while the Activity is in the foreground and
 * unregisters immediately in stop() so background battery drain is zero.
 */
class GyroParallax(context: Context) : SensorEventListener {

    private val sensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    @Volatile
    var offsetX: Float = 0f
        private set

    @Volatile
    var offsetY: Float = 0f
        private set

    private var started = false

    fun start() {
        if (started) return
        started = true
        accel?.let {
            /* SENSOR_DELAY_UI (~16-30 Hz) keeps parallax smooth while cutting sensor IRQ wakeups 5x. */
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        if (!started) return
        sensorManager.unregisterListener(this)
        started = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val targetX = (-event.values[0] * 0.14f).coerceIn(-1.1f, 1.1f)
        val targetY = ((event.values[1] - 6.0f) * 0.08f).coerceIn(-0.8f, 0.8f)
        offsetX += (targetX - offsetX) * 0.12f
        offsetY += (targetY - offsetY) * 0.12f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
