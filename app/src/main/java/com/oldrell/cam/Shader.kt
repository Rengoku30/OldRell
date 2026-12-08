package com.oldrell.cam

import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES20.*
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/** Per-shot / per-frame values that are not part of a Look. */
data class Fx(
    val time: Float = 0f,
    val seed: Float = 0f,          // light-leak placement; 0 = default corner
    val exposure: Float = 0f,      // stops, used for instant "development" variance
    val negative: Int = 0,         // 0 none, 1 colour negative (orange base), 2 B&W negative
    val intensity: Float = 1f,
    val flipFx: Boolean = false,   // true when drawing a bitmap into an FBO (rows are top-first)
    val aspect: Float = 0.75f,     // output width / height, keeps effects round
    val overlay: Int = 0,          // GL texture with a premultiplied overlay (video date), 0 = none
)

/**
 * The film engine. One instance per GL context (preview thread, processing thread).
 * Holds both program variants: camera (OES) and bitmap (sampler2D).
 */
class Shader {
    private val oes = Prog(VERT, "#extension GL_OES_EGL_image_external : require\n" + FRAG.replace("SAMPLER", "samplerExternalOES"))
    private val tex2d = Prog(VERT, FRAG.replace("SAMPLER", "sampler2D"))
    private val quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).also { it.position(0) }
    private var lutTex = 0
    private var lutName: String? = null
    private var lutN = 0f
    private val mix = FloatArray(9)

    fun draw(external: Boolean, tex: Int, matrix: FloatArray, look: Look, fx: Fx) {
        val p = if (external) oes else tex2d
        val target = if (external) GL_TEXTURE_EXTERNAL_OES else GL_TEXTURE_2D
        bindLut(look.lut)
        glUseProgram(p.id)
        val aPos = glGetAttribLocation(p.id, "aPos")
        glEnableVertexAttribArray(aPos)
        glVertexAttribPointer(aPos, 2, GL_FLOAT, false, 0, quad)

        glActiveTexture(GL_TEXTURE0); glBindTexture(target, tex); glUniform1i(p.u("uImg"), 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, lutTex); glUniform1i(p.u("uLut"), 1)
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, fx.overlay); glUniform1i(p.u("uOverlay"), 2)
        glActiveTexture(GL_TEXTURE0)

        glUniformMatrix4fv(p.u("uTex"), 1, false, matrix, 0)
        glUniform1f(p.u("uLutOn"), if (look.lut != null && lutTex != 0) 1f else 0f)
        glUniform1f(p.u("uLutN"), lutN)
        glUniform1f(p.u("uOverlayOn"), if (fx.overlay != 0) 1f else 0f)
        glUniform1f(p.u("uTime"), fx.time)
        glUniform1f(p.u("uSeed"), fx.seed)
        glUniform1f(p.u("uExposure"), fx.exposure)
        glUniform1f(p.u("uNegative"), fx.negative.toFloat())
        glUniform1f(p.u("uIntensity"), fx.intensity)
        glUniform1f(p.u("uFlipFx"), if (fx.flipFx) 1f else 0f)
        glUniform1f(p.u("uAspect"), fx.aspect)

        glUniform1f(p.u("uContrast"), look.contrast)
        glUniform1f(p.u("uSat"), look.saturation)
        glUniform3fv(p.u("uGamma"), 1, look.gamma, 0)
        glUniform3fv(p.u("uLift"), 1, look.lift, 0)
        glUniform3fv(p.u("uGain"), 1, look.gain, 0)
        glUniform3fv(p.u("uTint"), 1, look.tint, 0)
        glUniform3fv(p.u("uShadowTint"), 1, look.shadowTint, 0)
        glUniform3fv(p.u("uHighTint"), 1, look.highTint, 0)
        // GLES2 can't transpose on upload; Look.mix is row-major, GLSL wants columns.
        for (r in 0..2) for (c in 0..2) mix[c * 3 + r] = look.mix[r * 3 + c]
        glUniformMatrix3fv(p.u("uMix"), 1, false, mix, 0)
        glUniform1f(p.u("uGrain"), look.grain)
        glUniform1f(p.u("uGrainSize"), look.grainSize)
        glUniform1f(p.u("uVignette"), look.vignette)
        glUniform1f(p.u("uLeak"), look.leak)
        glUniform3fv(p.u("uLeakColor"), 1, look.leakColor, 0)
        glUniform1f(p.u("uHalation"), look.halation)
        glUniform1f(p.u("uBloom"), look.bloom)
        glUniform1f(p.u("uAberr"), look.aberration)
        glUniform1f(p.u("uSoft"), look.soft)
        glUniform1f(p.u("uScan"), look.scan)
        glUniform1f(p.u("uWobble"), look.wobble)
        glUniform1f(p.u("uWeave"), look.weave)
        glUniform1f(p.u("uDust"), look.dust)

        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        glDisableVertexAttribArray(aPos)
    }

    /** Uploads the look's LUT into this context once; later frames reuse it. */
    private fun bindLut(name: String?) {
        if (name == null || name == lutName) return
        val data = Luts.get(name) ?: return
        if (lutTex == 0) lutTex = genTexture(GL_TEXTURE_2D)
        glBindTexture(GL_TEXTURE_2D, lutTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, data.n * data.n, data.n, 0, GL_RGBA, GL_UNSIGNED_BYTE, data.pixels)
        lutName = name
        lutN = data.n.toFloat()
    }

    private class Prog(vs: String, fs: String) {
        val id: Int = glCreateProgram().also { p ->
            glAttachShader(p, shader(GL_VERTEX_SHADER, vs))
            glAttachShader(p, shader(GL_FRAGMENT_SHADER, fs))
            glLinkProgram(p)
            val ok = IntArray(1).also { glGetProgramiv(p, GL_LINK_STATUS, it, 0) }[0]
            check(ok != 0) { "link: " + glGetProgramInfoLog(p) }
        }
        private val cache = HashMap<String, Int>()
        fun u(name: String) = cache.getOrPut(name) { glGetUniformLocation(id, name) }

        private fun shader(type: Int, src: String): Int = glCreateShader(type).also { s ->
            glShaderSource(s, src)
            glCompileShader(s)
            val ok = IntArray(1).also { glGetShaderiv(s, GL_COMPILE_STATUS, it, 0) }[0]
            check(ok != 0) { "compile: " + glGetShaderInfoLog(s) }
        }
    }

    companion object {
        private const val VERT = """
attribute vec2 aPos;
varying vec2 vUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vUv = aPos * 0.5 + 0.5;
}
"""

        // Order: geometry (weave, wobble) -> optics (aberration, softness, halation, bloom)
        // -> exposure -> channel mix -> LUT -> contrast/saturation/curves -> split tone -> leak
        // -> vignette -> scanlines -> dust -> grain -> overlay -> negative -> intensity blend.
        // All distances are in frame units, so the preview and an 8 MP photo look the same.
        private const val FRAG = """
precision highp float;
varying vec2 vUv;
uniform mat4 uTex;
uniform SAMPLER uImg;
uniform sampler2D uLut;
uniform sampler2D uOverlay;
uniform float uLutOn, uLutN, uOverlayOn, uTime, uSeed, uExposure, uNegative, uIntensity, uFlipFx, uAspect;
uniform float uContrast, uSat, uGrain, uGrainSize, uVignette, uLeak, uHalation, uBloom, uAberr, uSoft;
uniform float uScan, uWobble, uWeave, uDust;
uniform vec3 uGamma, uLift, uGain, uTint, uLeakColor, uShadowTint, uHighTint;
uniform mat3 uMix;

vec2 T0; mat2 TL;
vec3 src(vec2 off) { return texture2D(uImg, T0 + TL * off).rgb; }

float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

vec3 lut(vec3 c) {
    float n = uLutN;
    float b = c.b * (n - 1.0);
    float b0 = floor(b);
    float b1 = min(b0 + 1.0, n - 1.0);
    vec2 p = vec2((c.r * (n - 1.0) + 0.5) / (n * n), (c.g * (n - 1.0) + 0.5) / n);
    vec3 lo = texture2D(uLut, p + vec2(b0 / n, 0.0)).rgb;
    vec3 hi = texture2D(uLut, p + vec2(b1 / n, 0.0)).rgb;
    return mix(lo, hi, b - b0);
}

void main() {
    vec2 fx = vec2(vUv.x, mix(vUv.y, 1.0 - vUv.y, uFlipFx)); // upright effect space, y up
    vec2 uv = vUv;
    if (uWeave > 0.0) {
        float f = floor(uTime * 18.0);
        uv += (vec2(hash(vec2(f, 1.0)), hash(vec2(f, 2.0))) - 0.5) * 0.006 * uWeave;
    }
    if (uWobble > 0.0) {
        uv.x += sin(fx.y * 30.0 + uTime * 5.0) * 0.0012 * uWobble
              + (hash(vec2(floor(fx.y * 240.0), floor(uTime * 30.0))) - 0.5) * 0.0016 * uWobble;
    }
    T0 = (uTex * vec4(uv, 0.0, 1.0)).xy;
    TL = mat2(uTex[0].xy, uTex[1].xy);

    vec3 orig = src(vec2(0.0));
    vec2 d = (fx - 0.5) * vec2(uAspect, 1.0);
    float r2 = dot(d, d) * 2.0;
    vec3 c = orig;

    if (uAberr > 0.0) {
        vec2 ca = (uv - 0.5) * 0.012 * uAberr;
        c = vec3(src(ca).r, c.g, src(-ca).b);
    }
    if (uWobble > 0.0) { // chroma bleeds sideways on tape
        vec3 s = src(vec2(0.006 * uWobble, 0.0));
        float l = dot(c, vec3(0.299, 0.587, 0.114));
        c = mix(c, vec3(l) + (s - vec3(dot(s, vec3(0.299, 0.587, 0.114)))), 0.6);
    }
    if (uSoft > 0.0) {
        float k = 0.006 * uSoft * r2;
        vec3 b = (src(vec2(k, 0.0)) + src(vec2(-k, 0.0)) + src(vec2(0.0, k)) + src(vec2(0.0, -k))) * 0.25;
        c = mix(c, b, min(1.0, r2 * uSoft * 1.5));
    }
    if (uHalation > 0.0 || uBloom > 0.0) {
        vec3 acc = vec3(0.0);
        for (int i = 0; i < 8; i++) {
            float a = float(i) * 0.785398;
            vec2 o = vec2(cos(a) / uAspect, sin(a));
            acc += max(src(o * 0.010) - 0.62, 0.0) + max(src(o * 0.024) - 0.62, 0.0);
        }
        acc /= 16.0;
        float glow = dot(acc, vec3(0.333));
        c += uHalation * glow * vec3(2.4, 0.7, 0.35);
        c += uBloom * acc * 2.2;
    }

    c *= exp2(uExposure);
    c = uMix * c;
    c = clamp(c, 0.0, 1.0);
    if (uLutOn > 0.5) c = lut(c);
    c = (c - 0.5) * uContrast + 0.5;
    float l = dot(c, vec3(0.299, 0.587, 0.114));
    c = clamp(mix(vec3(l), c, uSat), 0.0, 1.0);
    c = pow(c, uGamma);
    c = uLift + c * (uGain - uLift);
    c *= uTint;
    l = dot(c, vec3(0.299, 0.587, 0.114));
    c += uShadowTint * (1.0 - smoothstep(0.0, 0.5, l)) + uHighTint * smoothstep(0.5, 1.0, l);

    if (uLeak > 0.0) { // light leak bleeding in from an edge; the seed picks the spot
        vec2 lp = uSeed == 0.0 ? vec2(1.05, 1.0)
            : vec2(step(0.5, hash(vec2(uSeed, 3.0))) * 1.1 - 0.05, hash(vec2(uSeed, 7.0)));
        float rad = uSeed == 0.0 ? 0.75 : 0.5 + 0.4 * hash(vec2(uSeed, 11.0));
        float leak = uLeak * smoothstep(rad, 0.0, distance(fx, lp));
        c = 1.0 - (1.0 - c) * (1.0 - leak * uLeakColor);
    }
    c *= 1.0 - uVignette * smoothstep(0.35, 1.1, length(d / vec2(max(uAspect, 1.0), 1.0)) * 1.4142);
    if (uScan > 0.0) c *= 1.0 - uScan * 0.18 * (0.5 + 0.5 * sin(fx.y * 1507.96));
    if (uDust > 0.0) {
        vec2 cell = floor(fx * vec2(uAspect, 1.0) * 70.0);
        float h = hash(cell + floor(uTime * 12.0));
        if (h > 1.0 - 0.006 * uDust) {
            vec2 f = fract(fx * vec2(uAspect, 1.0) * 70.0) - 0.5;
            c = mix(c, vec3(step(0.5, fract(h * 13.0)) * 0.9), smoothstep(0.35, 0.1, length(f)) * 0.8);
        }
    }
    float g = hash(floor(fx * vec2(720.0 * uAspect, 720.0) / uGrainSize) + fract(uTime) * 61.0) - 0.5;
    c += g * uGrain * (1.2 - l);
    c = clamp(c, 0.0, 1.0);

    if (uOverlayOn > 0.5) {
        vec4 o = texture2D(uOverlay, vec2(fx.x, 1.0 - fx.y));
        c = c * (1.0 - o.a) + o.rgb;
    }
    c = mix(orig, c, uIntensity);
    if (uNegative > 1.5) c = vec3(1.0 - dot(c, vec3(0.299, 0.587, 0.114))) * 0.9 + 0.05;
    else if (uNegative > 0.5) c = (1.0 - c) * vec3(0.95, 0.6, 0.35) + vec3(0.05, 0.03, 0.0);
    gl_FragColor = vec4(c, 1.0);
}
"""
    }
}

fun genTexture(target: Int): Int {
    val t = IntArray(1).also { glGenTextures(1, it, 0) }[0]
    glBindTexture(target, t)
    glTexParameteri(target, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
    glTexParameteri(target, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
    glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    return t
}

/** Imported .cube LUTs (roadmap B4), parsed once and shared by every GL context. */
object Luts {
    class Data(val n: Int, val pixels: ByteBuffer)

    lateinit var dir: File
    private val cache = ConcurrentHashMap<String, Data>()

    fun names(): List<String> = dir.listFiles()?.map { it.name }?.sorted() ?: emptyList()

    fun get(name: String): Data? = cache[name] ?: try {
        parse(File(dir, name).readText()).also { cache[name] = it }
    } catch (e: Exception) {
        Log.e("Luts", "bad LUT $name", e); null
    }

    /** .cube text -> RGBA strip texture: width n*n (r + b*n), height n (g). */
    fun parse(text: String): Data {
        var n = 0
        val values = ArrayList<Float>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            if (line.startsWith("LUT_3D_SIZE")) { n = line.split(Regex("\\s+"))[1].toInt(); continue }
            if (line[0].isLetter()) continue // TITLE, DOMAIN_MIN/MAX, LUT_1D_SIZE...
            line.split(Regex("\\s+")).take(3).forEach { values += it.toFloat() }
        }
        require(n in 2..65 && values.size == n * n * n * 3) { "not a 3D LUT (size $n, ${values.size / 3} entries)" }
        val buf = ByteBuffer.allocateDirect(n * n * n * 4).order(ByteOrder.nativeOrder())
        val w = n * n
        for (i in 0 until n * n * n) { // .cube order: red fastest, then green, then blue
            val r = i % n; val g = (i / n) % n; val b = i / (n * n)
            val at = (g * w + r + b * n) * 4
            for (k in 0..2) buf.put(at + k, (values[i * 3 + k].coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte())
            buf.put(at + 3, -1)
        }
        return Data(n, buf)
    }
}
