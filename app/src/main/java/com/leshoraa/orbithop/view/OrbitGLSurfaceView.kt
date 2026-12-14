/*
 * Copyright (C) 2026 FioRed OS - Created by Fioren (Leshoraa)
 */
package com.leshoraa.orbithop.view

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.MotionEvent

/**
 * OrbitGLSurfaceView - OpenGL ES 2.0 host forwarding hold-to-charge gestures.
 */
class OrbitGLSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    var onPressDown: (() -> Unit)? = null
    var onPressUp: (() -> Unit)? = null

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        /* Render at 54% native resolution (576x1024, 16x16 PowerVR tile aligned):
         * cuts GPU fragment fill-rate by ~71% vs 1080p so MT6795 stays cool & stutter-free. */
        val dm = context.resources.displayMetrics
        val scaledW = (((dm.widthPixels * 0.54f).toInt().coerceAtLeast(480)) / 16) * 16
        val scaledH = (((dm.heightPixels * 0.54f).toInt().coerceAtLeast(848)) / 16) * 16
        holder.setFixedSize(scaledW, scaledH)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onPressDown?.invoke()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                onPressUp?.invoke()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
