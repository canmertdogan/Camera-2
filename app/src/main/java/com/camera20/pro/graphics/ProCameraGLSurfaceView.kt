package com.camera20.pro.graphics

import android.content.Context
import android.opengl.GLSurfaceView
import android.view.Surface
import com.camera20.pro.domain.model.CubeLutData
import com.camera20.pro.domain.model.FilterPreset
import com.camera20.pro.domain.model.HistogramData
import com.camera20.pro.domain.model.ImageAdjustments
import com.camera20.pro.domain.model.ProSettings

/**
 * Hardware-accelerated OpenGL ES 3.0 viewfinder surface view for Camera 2.0.
 * Uses [RENDERMODE_WHEN_DIRTY] triggered immediately by incoming camera frames and visual
 * parameter changes for minimal latency and zero idle GPU drain.
 */
class ProCameraGLSurfaceView(
    context: Context,
    onHistogramUpdated: (HistogramData) -> Unit
) : GLSurfaceView(context) {

    val renderer: ProCameraGLRenderer = ProCameraGLRenderer(onHistogramUpdated)

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        preserveEGLContextOnPause = true
        renderer.onFrameAvailable = { requestRender() }
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun setPreviewSize(
        width: Int,
        height: Int,
        sensorOrientation: Int,
        isFrontFacing: Boolean
    ) {
        renderer.setPreviewBufferSize(width, height, sensorOrientation, isFrontFacing)
        requestRender()
    }

    fun updateVisualParams(
        preset: FilterPreset,
        adjustments: ImageAdjustments,
        settings: ProSettings,
        splitComparePosition: Float = 1.0f
    ) {
        renderer.updateVisualParams(preset, adjustments, settings, splitComparePosition)
        requestRender()
    }

    fun setCustomLut(lut: CubeLutData?) {
        renderer.setCustomLut(lut)
        requestRender()
    }

    fun attachVideoRecordingSurface(surface: Surface?, width: Int, height: Int) {
        renderer.attachVideoRecordingSurface(surface, width, height)
        requestRender()
    }

    override fun onDetachedFromWindow() {
        queueEvent { renderer.release() }
        super.onDetachedFromWindow()
    }
}
