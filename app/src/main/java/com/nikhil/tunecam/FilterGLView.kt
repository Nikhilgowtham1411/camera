package com.nikhil.tunecam

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.Log
import android.view.Surface
import androidx.camera.core.SurfaceRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Live camera preview rendered on the GPU with the selected [Look] applied. */
class FilterGLView(context: Context) : GLSurfaceView(context) {

    private val renderer = Renderer(this)

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun setLook(look: Look) {
        renderer.look = look
        requestRender()
    }

    fun attach(request: SurfaceRequest, executor: Executor, mirror: Boolean) {
        renderer.submit(request, executor, mirror)
    }

    private class Pending(val request: SurfaceRequest, val executor: Executor, val mirror: Boolean)

    private class Renderer(private val view: GLSurfaceView) : GLSurfaceView.Renderer {
        @Volatile var look: Look = Looks.all[0]
        @Volatile private var rotation = 90
        @Volatile private var mirror = false

        private var program = 0
        private var oesTex = 0
        private var st: SurfaceTexture? = null
        private val frameReady = AtomicBoolean(false)
        private var hasFrame = false
        private val lock = Any()
        private var pending: Pending? = null
        private var bufW = 1440
        private var bufH = 1080
        private var viewW = 1
        private var viewH = 1
        private val texMat = FloatArray(16)
        private val locs = HashMap<String, Int>()

        private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply {
                put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
                position(0)
            }

        fun submit(request: SurfaceRequest, executor: Executor, mirror: Boolean) {
            synchronized(lock) {
                pending?.request?.willNotProvideSurface()
                pending = Pending(request, executor, mirror)
            }
            view.queueEvent { tryAttach() }
            view.requestRender()
        }

        private fun tryAttach() {
            val tex = st ?: return
            val p = synchronized(lock) {
                val x = pending
                pending = null
                x
            } ?: return
            val res = p.request.resolution
            bufW = res.width
            bufH = res.height
            tex.setDefaultBufferSize(res.width, res.height)
            mirror = p.mirror
            hasFrame = false
            val surface = Surface(tex)
            p.request.provideSurface(surface, p.executor) { surface.release() }
            p.request.setTransformationInfoListener(p.executor) { info ->
                rotation = info.rotationDegrees
                view.requestRender()
            }
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            val t = IntArray(1)
            GLES20.glGenTextures(1, t, 0)
            oesTex = t[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            st = SurfaceTexture(oesTex).also {
                it.setOnFrameAvailableListener {
                    frameReady.set(true)
                    view.requestRender()
                }
            }
            locs.clear()
            program = buildProgram(VERT, FRAG)
            hasFrame = false
            tryAttach()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewW = width.coerceAtLeast(1)
            viewH = height.coerceAtLeast(1)
            GLES20.glViewport(0, 0, width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            val t = st ?: return
            if (frameReady.getAndSet(false)) {
                try {
                    t.updateTexImage()
                    hasFrame = true
                } catch (e: Exception) {
                    Log.w("FilterGL", "updateTexImage failed", e)
                }
            }
            if (!hasFrame || program == 0) return
            t.getTransformMatrix(texMat)

            GLES20.glUseProgram(program)
            val aPos = GLES20.glGetAttribLocation(program, "aPos")
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 8, quad)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
            GLES20.glUniform1i(loc("uTex"), 0)

            GLES20.glUniformMatrix4fv(loc("uTexMatrix"), 1, false, texMat, 0)
            val rot = rotation
            val c = when (rot) { 180 -> -1f; 0 -> 1f; else -> 0f }
            // SurfaceRequest rotationDegrees is clockwise. OpenGL texture coordinates
            // use a bottom-left origin, so use the inverse sign here.
            val s = when (rot) { 90 -> -1f; 270 -> 1f; else -> 0f }
            GLES20.glUniformMatrix2fv(loc("uRot"), 1, false, floatArrayOf(c, s, -s, c), 0)
            val rotated = rot == 90 || rot == 270
            val sourceAspect = if (rotated) bufH.toFloat() / bufW else bufW.toFloat() / bufH
            val viewAspect = viewW.toFloat() / viewH
            var cropX = 1f
            var cropY = 1f
            if (sourceAspect > viewAspect) cropX = viewAspect / sourceAspect
            else cropY = sourceAspect / viewAspect
            GLES20.glUniform2f(loc("uCrop"), cropX, cropY)
            GLES20.glUniform1f(loc("uMirror"), if (mirror) -1f else 1f)
            GLES20.glUniform2f(loc("uPx"), 1f / bufW, 1f / bufH)

            val l = look
            GLES20.glUniform1f(loc("uEv"), l.ev)
            GLES20.glUniform1f(loc("uH"), l.highlightRoll)
            GLES20.glUniform1f(loc("uContrast"), l.contrast)
            GLES20.glUniform1f(loc("uBlack"), l.blackLift)
            GLES20.glUniform1f(loc("uSat"), l.saturation)
            GLES20.glUniform1f(loc("uVib"), l.vibrance)
            GLES20.glUniform1f(loc("uTemp"), l.temp)
            GLES20.glUniform1f(loc("uTint"), l.tint)
            GLES20.glUniform1f(loc("uBloom"), l.bloom)
            GLES20.glUniform1f(loc("uBloomThr"), l.bloomThreshold)
            GLES20.glUniform1f(loc("uSoft"), l.soften)
            GLES20.glUniform1f(loc("uVig"), l.vignette)
            GLES20.glUniform1f(loc("uSharp"), l.sharpen)
            GLES20.glUniform1f(loc("uLocal"), l.localTone)
            GLES20.glUniform1f(loc("uGrain"), l.grain)
            GLES20.glUniform3f(loc("uShT"), l.shadowTint[0], l.shadowTint[1], l.shadowTint[2])
            GLES20.glUniform3f(loc("uHiT"), l.highlightTint[0], l.highlightTint[1], l.highlightTint[2])
            GLES20.glUniform3f(loc("uBloomCol"), l.bloomColor[0], l.bloomColor[1], l.bloomColor[2])

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aPos)
        }

        private fun loc(name: String): Int = locs.getOrPut(name) { GLES20.glGetUniformLocation(program, name) }

        private fun buildProgram(vs: String, fs: String): Int {
            val v = compile(GLES20.GL_VERTEX_SHADER, vs)
            val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
            if (v == 0 || f == 0) return 0
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, v)
            GLES20.glAttachShader(p, f)
            GLES20.glLinkProgram(p)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                Log.e("FilterGL", "link failed: " + GLES20.glGetProgramInfoLog(p))
                return 0
            }
            return p
        }

        private fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                Log.e("FilterGL", "compile failed: " + GLES20.glGetShaderInfoLog(s))
                return 0
            }
            return s
        }
    }

    companion object {
        private const val VERT = """
uniform mat4 uTexMatrix;
uniform mat2 uRot;
uniform vec2 uCrop;
uniform float uMirror;
attribute vec4 aPos;
varying vec2 vTex;
varying vec2 vPos;
void main() {
  gl_Position = aPos;
  vec2 q = aPos.xy * 0.5;
  q.x *= uMirror;
  vec2 p = uRot * q + 0.5;
  p = (p - 0.5) * uCrop + 0.5;
  vTex = (uTexMatrix * vec4(p, 0.0, 1.0)).xy;
  vPos = aPos.xy;
}
"""

        private const val FRAG = """
#extension GL_OES_EGL_image_external : require
precision highp float;
varying vec2 vTex;
varying vec2 vPos;
uniform samplerExternalOES uTex;
uniform vec2 uPx;
uniform float uEv;
uniform float uH;
uniform float uContrast;
uniform float uBlack;
uniform float uSat;
uniform float uVib;
uniform float uTemp;
uniform float uTint;
uniform float uBloom;
uniform float uBloomThr;
uniform float uSoft;
uniform float uVig;
uniform float uSharp;
uniform float uLocal;
uniform float uGrain;
uniform vec3 uShT;
uniform vec3 uHiT;
uniform vec3 uBloomCol;

const vec3 LW = vec3(0.2126, 0.7152, 0.0722);

vec3 S(vec2 o) { return texture2D(uTex, vTex + o * uPx).rgb; }

float tone(float x) {
  float x1 = x * (1.0 + uH) / (1.0 + uH * x);
  float xc = clamp(x1, 0.0, 1.0);
  float x3 = x1 + uContrast * (xc * xc * (3.0 - 2.0 * xc) - xc);
  return uBlack + x3 * (1.0 - uBlack);
}

void main() {
  vec3 c0 = S(vec2(0.0));
  vec3 col = c0;

  if (uBloom + uSoft > 0.001) {
    vec3 ring = (c0
      + S(vec2(6.0, 0.0)) + S(vec2(4.2, 4.2)) + S(vec2(0.0, 6.0)) + S(vec2(-4.2, 4.2))
      + S(vec2(-6.0, 0.0)) + S(vec2(-4.2, -4.2)) + S(vec2(0.0, -6.0)) + S(vec2(4.2, -4.2))
      + S(vec2(14.0, 0.0)) + S(vec2(9.9, 9.9)) + S(vec2(0.0, 14.0)) + S(vec2(-9.9, 9.9))
      + S(vec2(-14.0, 0.0)) + S(vec2(-9.9, -9.9)) + S(vec2(0.0, -14.0)) + S(vec2(9.9, -9.9))) / 17.0;
    col = mix(col, ring, uSoft);
    col += max(ring - vec3(uBloomThr), vec3(0.0)) * uBloomCol * (uBloom * 2.0);
  }

  if (uSharp > 0.001) {
    vec3 nb = (S(vec2(1.0, 0.0)) + S(vec2(-1.0, 0.0)) + S(vec2(0.0, 1.0)) + S(vec2(0.0, -1.0))) * 0.25;
    float dl = dot(c0 - nb, LW);
    float cored = dl * smoothstep(0.004, 0.03, abs(dl));
    col += vec3(cored * uSharp * 1.5);
  }

  vec3 gains = vec3(1.0 + 0.10 * uTemp + 0.04 * uTint, 1.0 - 0.06 * uTint, 1.0 - 0.10 * uTemp + 0.04 * uTint);
  float evg = exp2(uEv);
  col *= gains * evg;

  if (uLocal > 0.001) {
    vec3 r2 = (c0
      + S(vec2(24.0, 0.0)) + S(vec2(17.0, 17.0)) + S(vec2(0.0, 24.0)) + S(vec2(-17.0, 17.0))
      + S(vec2(-24.0, 0.0)) + S(vec2(-17.0, -17.0)) + S(vec2(0.0, -24.0)) + S(vec2(17.0, -17.0))
      + S(vec2(56.0, 0.0)) + S(vec2(40.0, 40.0)) + S(vec2(0.0, 56.0)) + S(vec2(-40.0, 40.0))
      + S(vec2(-56.0, 0.0)) + S(vec2(-40.0, -40.0)) + S(vec2(0.0, -56.0)) + S(vec2(40.0, -40.0))) / 17.0;
    float B = dot(r2, LW) * evg;
    float lg = uLocal * (0.9 * max(0.42 - B, 0.0) - 0.55 * max(B - 0.60, 0.0));
    col *= exp2(lg);
  }

  float L = dot(col, LW);
  float Lt = tone(L);
  col *= clamp(Lt / max(L, 0.002), 0.0, 4.0);

  float L2 = dot(col, LW);
  float mx = max(col.r, max(col.g, col.b));
  float mn = min(col.r, min(col.g, col.b));
  float sat0 = (mx - mn) / max(mx, 0.001);
  float t = (col.g - col.b) / max(col.r - col.b, 0.001);
  float skin = 0.0;
  if (col.r > col.g && col.g > col.b) {
    skin = smoothstep(0.2, 0.4, t) * (1.0 - smoothstep(0.65, 0.85, t));
  }
  float f = uSat * (1.0 + uVib * (1.0 - sat0) * (1.0 - 0.6 * skin));
  col = L2 + (col - L2) * f;

  float L3 = clamp(dot(col, LW), 0.0, 1.0);
  col += uShT * ((1.0 - L3) * (1.0 - L3)) + uHiT * (L3 * L3);
  col *= 1.0 - uVig * dot(vPos, vPos) * 0.5;
  float grainHash = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453);
  col += vec3((grainHash - 0.5) * uGrain);
  gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
    }
}
