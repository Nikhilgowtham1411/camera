package com.nikhil.tunecam

import android.graphics.Color

/** One photographic "look". Same parameters drive the live GPU preview and the full-res photo processing. */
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
    val denoise: Float = 0f
)

object Looks {
    val all: List<Look> = listOf(
        // Google-Camera style: lifted shadows, protected highlights, strong micro-contrast, natural colour.
        Look(
            id = "normal", label = "Normal",
            swatchA = Color.parseColor("#9DB7E8"), swatchB = Color.parseColor("#F1F3F7"),
            highlightRoll = 0.10f, contrast = 0.24f, saturation = 1.03f, vibrance = 0.30f,
            temp = -0.02f, sharpen = 0.8f, localTone = 1.25f, denoise = 0.35f
        ),
        // Reference 1: clean, airy, neutral, slightly desaturated, soft glow.
        Look(
            id = "studio", label = "Studio",
            swatchA = Color.parseColor("#EDEAEA"), swatchB = Color.parseColor("#8A8587"),
            ev = 0.12f, highlightRoll = 0.30f, contrast = 0.20f, saturation = 0.90f, vibrance = 0.12f,
            temp = -0.03f, soften = 0.10f, vignette = 0.08f, sharpen = 0.55f, localTone = 0.8f, denoise = 0.35f
        ),
        // Reference 2: purple haze, lifted blacks, pink-lavender highlights, bloom.
        Look(
            id = "dream", label = "Dream",
            swatchA = Color.parseColor("#B795EE"), swatchB = Color.parseColor("#F6DDF1"),
            ev = 0.02f, highlightRoll = 0.20f, contrast = 0.12f, blackLift = 0.07f, saturation = 1.05f, vibrance = 0.15f,
            temp = -0.10f, tint = 0.15f,
            shadowTint = floatArrayOf(0.05f, -0.02f, 0.10f), highlightTint = floatArrayOf(0.03f, -0.02f, 0.04f),
            bloom = 0.38f, bloomThreshold = 0.62f, bloomColor = floatArrayOf(1f, 0.9f, 1f),
            soften = 0.25f, vignette = 0.05f, sharpen = 0.3f, localTone = 0.5f, denoise = 0.3f
        ),
        // Reference 3: rich saturated greens/reds, deep contrast, warm highlights.
        Look(
            id = "vivid", label = "Vivid",
            swatchA = Color.parseColor("#D9482F"), swatchB = Color.parseColor("#2E7A3A"),
            ev = -0.08f, highlightRoll = 0.15f, contrast = 0.30f, saturation = 1.35f, vibrance = 0.35f,
            temp = 0.18f, tint = -0.05f,
            shadowTint = floatArrayOf(0.02f, 0.03f, -0.02f), highlightTint = floatArrayOf(0.03f, 0.01f, -0.03f),
            bloom = 0.10f, bloomThreshold = 0.7f, vignette = 0.12f, sharpen = 0.65f, localTone = 0.6f, denoise = 0.3f
        ),
        // Reference 4: golden backlight, warm brown shadows, peach highlights, warm glow.
        Look(
            id = "golden", label = "Golden",
            swatchA = Color.parseColor("#F4B36B"), swatchB = Color.parseColor("#D9806A"),
            ev = 0.10f, highlightRoll = 0.30f, contrast = 0.15f, blackLift = 0.03f, saturation = 1.15f, vibrance = 0.25f,
            temp = 0.30f, tint = 0.08f,
            shadowTint = floatArrayOf(0.06f, 0.01f, -0.02f), highlightTint = floatArrayOf(0.05f, 0.0f, -0.03f),
            bloom = 0.50f, bloomThreshold = 0.55f, bloomColor = floatArrayOf(1.0f, 0.85f, 0.70f),
            soften = 0.12f, vignette = 0.10f, sharpen = 0.4f, localTone = 0.6f, denoise = 0.3f
        )
    )
}
