package com.oldrell.cam

/**
 * One film look = shader numbers. The same numbers drive the live preview, the saved
 * photo, imports and video, so what you see is what you get.
 * Pipeline order lives in Shader.FRAG.
 */
data class Look(
    val name: String,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val gamma: FloatArray = V1,     // >1 darkens mids, per channel
    val lift: FloatArray = V0,      // black point per channel (fade)
    val gain: FloatArray = V1,      // white point per channel
    val tint: FloatArray = V1,
    val mix: FloatArray = IDENTITY, // 3x3 channel mixer, row-major (infrared, redscale)
    val shadowTint: FloatArray = V0, // split toning, added in shadows
    val highTint: FloatArray = V0,   // split toning, added in highlights
    val grain: Float = 0f,
    val grainSize: Float = 1f,      // 1 = fine, 2 = coarse
    val vignette: Float = 0f,
    val leak: Float = 0f,
    val leakColor: FloatArray = floatArrayOf(1f, 0.45f, 0.1f),
    val halation: Float = 0f,       // red glow around highlights
    val bloom: Float = 0f,          // soft white glow
    val aberration: Float = 0f,     // colour fringes toward the edges
    val soft: Float = 0f,           // corner softness
    val scan: Float = 0f,           // scanlines (tape/CRT)
    val wobble: Float = 0f,         // tape wobble + chroma bleed
    val weave: Float = 0f,          // projector gate weave + flicker
    val dust: Float = 0f,           // moving dust specks (film video)
    val dateStamp: Boolean = false,
    val lut: String? = null,        // user .cube file name in filesDir/luts
)

private val V0 = floatArrayOf(0f, 0f, 0f)
private val V1 = floatArrayOf(1f, 1f, 1f)
val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

val LOOKS = listOf(
    Look("CLEAN"),
    Look(
        "GOLDEN 200", contrast = 1.08f, saturation = 1.1f,
        gamma = floatArrayOf(0.95f, 1f, 1.1f), lift = floatArrayOf(0.04f, 0.03f, 0.02f),
        gain = floatArrayOf(1f, 0.96f, 0.86f), grain = 0.05f, vignette = 0.3f, halation = 0.15f,
    ),
    Look(
        "PORTRAIT 160", contrast = 0.95f, saturation = 0.92f,
        gamma = floatArrayOf(0.97f, 1f, 1.04f), lift = floatArrayOf(0.05f, 0.04f, 0.04f),
        gain = floatArrayOf(1f, 0.97f, 0.92f), highTint = floatArrayOf(0.03f, 0.01f, -0.02f),
        grain = 0.035f, vignette = 0.15f, bloom = 0.15f,
    ),
    Look(
        "MONO 400", contrast = 1.3f, saturation = 0f,
        lift = floatArrayOf(0.03f, 0.03f, 0.03f), gain = floatArrayOf(0.97f, 0.97f, 0.97f),
        grain = 0.11f, grainSize = 1.6f, vignette = 0.4f,
    ),
    Look(
        "SEPIA 1950", contrast = 1.15f, saturation = 0f,
        lift = floatArrayOf(0.08f, 0.05f, 0.02f), gain = floatArrayOf(0.98f, 0.88f, 0.72f),
        grain = 0.08f, grainSize = 1.4f, vignette = 0.45f, soft = 0.4f,
    ),
    Look(
        "COOL SLIDE", contrast = 1.18f, saturation = 1.25f,
        gamma = floatArrayOf(1.05f, 1f, 0.95f), lift = floatArrayOf(0f, 0.02f, 0.05f),
        grain = 0.03f, vignette = 0.2f,
    ),
    Look(
        "FADED 70s", contrast = 0.88f, saturation = 0.8f,
        lift = floatArrayOf(0.12f, 0.09f, 0.06f), gain = floatArrayOf(0.98f, 0.9f, 0.78f),
        grain = 0.07f, vignette = 0.35f, leak = 0.35f, soft = 0.25f,
    ),
    Look(
        "NIGHT CINEMA", contrast = 1.12f, saturation = 1.05f,
        tint = floatArrayOf(0.9f, 0.98f, 1.12f), lift = floatArrayOf(0.01f, 0.02f, 0.04f),
        shadowTint = floatArrayOf(-0.01f, 0.02f, 0.04f), highTint = floatArrayOf(0.05f, 0.01f, -0.03f),
        grain = 0.08f, halation = 0.6f, bloom = 0.2f, vignette = 0.25f,
    ),
    Look(
        "CROSS PRO", contrast = 1.3f, saturation = 1.3f,
        gamma = floatArrayOf(0.9f, 0.95f, 1.25f), lift = floatArrayOf(0.02f, 0.05f, 0.1f),
        gain = floatArrayOf(1.05f, 1.02f, 0.8f), shadowTint = floatArrayOf(-0.02f, 0.03f, 0.06f),
        grain = 0.05f, vignette = 0.35f,
    ),
    Look(
        "INFRARED", contrast = 1.2f, saturation = 1.1f,
        // Foliage (green) turns red/pink, sky goes deep: swap and boost channels.
        mix = floatArrayOf(0.2f, 1.1f, -0.2f, 0.6f, 0.4f, 0f, 0.2f, -0.1f, 0.9f),
        grain = 0.06f, vignette = 0.3f, bloom = 0.25f,
    ),
    Look(
        "REDSCALE", contrast = 1.15f, saturation = 1.2f,
        mix = floatArrayOf(1f, 0.3f, 0.1f, 0.45f, 0.4f, 0.05f, 0.05f, 0.1f, 0.15f),
        lift = floatArrayOf(0.06f, 0.02f, 0f), grain = 0.07f, vignette = 0.35f,
    ),
    Look(
        "DIGICAM 03", contrast = 1.12f, saturation = 1.15f,
        gamma = floatArrayOf(0.95f, 0.95f, 0.92f), tint = floatArrayOf(0.95f, 1f, 1.08f),
        gain = floatArrayOf(1.05f, 1.05f, 1.05f), grain = 0.025f, aberration = 0.3f, dateStamp = true,
    ),
    Look(
        "DISPOSABLE", contrast = 1.22f, saturation = 1.05f,
        lift = floatArrayOf(0.02f, 0.04f, 0.02f), gain = floatArrayOf(1f, 0.98f, 0.88f),
        grain = 0.09f, vignette = 0.6f, leak = 0.2f, soft = 0.35f, aberration = 0.2f, dateStamp = true,
    ),
    Look(
        "TUNGSTEN", contrast = 1.1f, saturation = 0.9f,
        lift = floatArrayOf(0.01f, 0.03f, 0.07f), tint = floatArrayOf(0.86f, 0.96f, 1.18f),
        grain = 0.1f, vignette = 0.35f, halation = 0.3f,
    ),
    Look(
        "PASTEL", contrast = 0.9f, saturation = 0.85f,
        lift = floatArrayOf(0.08f, 0.06f, 0.08f), gain = floatArrayOf(1f, 0.95f, 0.97f),
        grain = 0.04f, vignette = 0.15f, leak = 0.25f, leakColor = floatArrayOf(1f, 0.55f, 0.7f), bloom = 0.2f,
    ),
    Look(
        "VHS", contrast = 1.05f, saturation = 1.25f,
        lift = floatArrayOf(0.04f, 0.03f, 0.05f), tint = floatArrayOf(1.02f, 0.98f, 1.04f),
        grain = 0.04f, scan = 0.5f, wobble = 0.6f, aberration = 0.5f, soft = 0.3f, dateStamp = true,
    ),
    Look(
        "8MM FILM", contrast = 1.15f, saturation = 0.9f,
        lift = floatArrayOf(0.07f, 0.05f, 0.03f), gain = floatArrayOf(1f, 0.93f, 0.8f),
        grain = 0.14f, grainSize = 2f, vignette = 0.55f, weave = 0.6f, dust = 0.5f, soft = 0.4f,
    ),
)

/** Built-in looks plus one look per imported .cube LUT (roadmap B4). */
fun allLooks(lutNames: List<String>): List<Look> =
    LOOKS + lutNames.map { Look("LUT " + it.substringBeforeLast('.').uppercase().take(12), lut = it, grain = 0.03f) }

/**
 * How much of the camera image to show so it fills the view without stretching
 * (centre crop). Returns the (x, y) fraction of the image that stays visible.
 * [swapped] = the image is turned 90 degrees before display, so width/height trade places.
 */
fun cropScale(bufW: Int, bufH: Int, swapped: Boolean, viewW: Int, viewH: Int): Pair<Float, Float> {
    val imgAspect = if (swapped) bufH.toFloat() / bufW else bufW.toFloat() / bufH
    val viewAspect = viewW.toFloat() / viewH
    return if (imgAspect > viewAspect) Pair(viewAspect / imgAspect, 1f)
    else Pair(1f, imgAspect / viewAspect)
}
