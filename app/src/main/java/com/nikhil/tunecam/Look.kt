package com.nikhil.tunecam

import android.graphics.Color

/** Shared photographic look parameters for live preview and full-resolution still processing. */
class Look(
    val id: String,
    val label: String,
    val swatchA: Int,
    val swatchB: Int,
    val ev: Float = 0f,
    val highlightRoll: Float = 0f,
    val contrast: Float = 0f,
    val blackLift: Float = 0f,
    val saturation: Float = 1f,
    val vibrance: Float = 0f,
    val temp: Float = 0f,
    val tint: Float = 0f,
    val shadowTint: FloatArray = floatArrayOf(0f, 0f, 0f),
    val highlightTint: FloatArray = floatArrayOf(0f, 0f, 0f),
    val bloom: Float = 0f,
    val bloomThreshold: Float = 0.6f,
    val bloomColor: FloatArray = floatArrayOf(1f, 1f, 1f),
    val soften: Float = 0f,
    val vignette: Float = 0f,
    val sharpen: Float = 0f,
    val localTone: Float = 0f,
    val denoise: Float = 0f,
    /** Fine monochrome film grain amount. Zero keeps the image clean. */
    val grain: Float = 0f
)

object Looks {
    /** Four restrained reference-inspired looks. Detail preservation takes priority over beauty smoothing. */
    val all: List<Look> = listOf(
        Look(
            id = "natural", label = "Natural",
            swatchA = Color.parseColor("#C9D2D8"), swatchB = Color.parseColor("#F4EDE5"),
            highlightRoll = 0.16f, contrast = 0.10f, saturation = 1.01f, vibrance = 0.12f,
            temp = -0.01f, sharpen = 0.42f, localTone = 0.45f, denoise = 0.12f
        ),
        Look(
            id = "lavender", label = "Lavender",
            swatchA = Color.parseColor("#A88BDB"), swatchB = Color.parseColor("#F3C9D9"),
            highlightRoll = 0.24f, contrast = 0.12f, saturation = 1.06f, vibrance = 0.16f,
            temp = 0.02f, tint = 0.07f,
            shadowTint = floatArrayOf(0.012f, 0.002f, 0.025f),
            highlightTint = floatArrayOf(0.035f, 0.005f, 0.045f),
            bloom = 0.22f, bloomThreshold = 0.78f,
            bloomColor = floatArrayOf(0.92f, 0.82f, 1.0f),
            soften = 0f, vignette = 0.025f, sharpen = 0.38f, localTone = 0.38f, denoise = 0.12f
        ),
        Look(
            id = "film", label = "Film",
            swatchA = Color.parseColor("#B76E4D"), swatchB = Color.parseColor("#526D55"),
            highlightRoll = 0.12f, contrast = 0.18f, saturation = 1.12f, vibrance = 0.20f,
            temp = 0.035f, sharpen = 0.48f, localTone = 0.42f, denoise = 0.10f, grain = 0.035f
        ),
        Look(
            id = "magic", label = "Magic",
            swatchA = Color.parseColor("#D9945E"), swatchB = Color.parseColor("#A982D8"),
            highlightRoll = 0.28f, contrast = 0.13f, saturation = 1.08f, vibrance = 0.18f,
            temp = 0.10f, tint = 0.025f,
            shadowTint = floatArrayOf(0.018f, 0.004f, 0.012f),
            highlightTint = floatArrayOf(0.045f, 0.012f, 0.018f),
            bloom = 0.30f, bloomThreshold = 0.74f,
            bloomColor = floatArrayOf(1.0f, 0.78f, 0.58f),
            soften = 0f, vignette = 0.045f, sharpen = 0.38f, localTone = 0.42f, denoise = 0.12f
        )
    )
}
