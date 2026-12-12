package de.frank.jarvis.cad

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

/**
 * Drehbare 3D-Vorschau mit Tiefenpuffer (OpenGL ES 2): ein Finger dreht, zwei Finger zoomen, Doppeltipp setzt zurück.
 * Zeigt genau das Netz, das auch in 3MF/STL geht.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Vorschau3D(context: Context, private val dunkel: Boolean) : GLSurfaceView(context) {
    private val maler = Maler()
    private var letztX = 0f
    private var letztY = 0f
    private var letzterTipp = 0L
    private val zoom = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            maler.abstand = (maler.abstand / d.scaleFactor).coerceIn(1.2f, 8f); requestRender(); return true
        }
    })

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        preserveEGLContextOnPause = true
        setRenderer(maler)
        renderMode = RENDERMODE_WHEN_DIRTY
        contentDescription = "Drehbare 3D-Vorschau des Teils"
    }

    fun setzeNetz(n: Netz?) { queueEvent { maler.netz(n) }; requestRender() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        zoom.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                letztX = e.x; letztY = e.y
                val jetzt = System.currentTimeMillis()
                if (jetzt - letzterTipp < 300) { maler.drehY = -35f; maler.drehX = 25f; maler.abstand = 2.6f; requestRender() }
                letzterTipp = jetzt
            }
            MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1 && !zoom.isInProgress) {
                maler.drehY += (e.x - letztX) * 0.45f
                maler.drehX = (maler.drehX + (e.y - letztY) * 0.45f).coerceIn(-89f, 89f)
                letztX = e.x; letztY = e.y
                requestRender()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    private inner class Maler : Renderer {
        @Volatile var drehX = 25f
        @Volatile var drehY = -35f
        @Volatile var abstand = 2.6f
        private var programm = 0
        private var pos: FloatBuffer? = null
        private var nor: FloatBuffer? = null
        private var anzahl = 0
        private var mitte = floatArrayOf(0f, 0f, 0f)
        private var groesse = 1f
        private val proj = FloatArray(16); private val sicht = FloatArray(16); private val modell = FloatArray(16)
        private val mvp = FloatArray(16); private val tmp = FloatArray(16)

        fun netz(n: Netz?) {
            if (n == null || n.dreiecke == 0) { anzahl = 0; return }
            pos = puffer(n.pos); nor = puffer(n.nor); anzahl = n.dreiecke * 3
            val g = n.grenzen()
            mitte = floatArrayOf((g[0] + g[3]) / 2, (g[1] + g[4]) / 2, (g[2] + g[5]) / 2)
            groesse = max(max(g[3] - g[0], g[4] - g[1]), g[5] - g[2]).coerceAtLeast(1e-3f)
        }

        private fun puffer(a: FloatArray) = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            val vs = """
                uniform mat4 uMvp; uniform mat4 uModell;
                attribute vec3 aPos; attribute vec3 aNor; varying float vLicht;
                void main() {
                  vec3 n = normalize((uModell * vec4(aNor, 0.0)).xyz);
                  vec3 l = normalize(vec3(0.35, 0.55, 0.75));
                  vLicht = 0.28 + 0.62 * max(dot(n, l), 0.0) + 0.12 * max(dot(n, vec3(-0.4, -0.2, 0.5)), 0.0);
                  gl_Position = uMvp * vec4(aPos, 1.0);
                }"""
            val fs = """
                precision mediump float; varying float vLicht; uniform vec3 uFarbe;
                void main() { gl_FragColor = vec4(uFarbe * vLicht, 1.0); }"""
            programm = GLES20.glCreateProgram().also {
                GLES20.glAttachShader(it, shader(GLES20.GL_VERTEX_SHADER, vs))
                GLES20.glAttachShader(it, shader(GLES20.GL_FRAGMENT_SHADER, fs))
                GLES20.glLinkProgram(it)
            }
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        }

        private fun shader(art: Int, quelle: String) = GLES20.glCreateShader(art).also { GLES20.glShaderSource(it, quelle); GLES20.glCompileShader(it) }

        override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
            GLES20.glViewport(0, 0, w, h)
            Matrix.perspectiveM(proj, 0, 35f, w.toFloat() / max(1, h), 0.05f, 50f)
        }

        override fun onDrawFrame(gl: GL10?) {
            if (dunkel) GLES20.glClearColor(0.09f, 0.10f, 0.13f, 1f) else GLES20.glClearColor(0.94f, 0.95f, 0.97f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            if (anzahl == 0) return
            Matrix.setLookAtM(sicht, 0, 0f, 0f, abstand, 0f, 0f, 0f, 0f, 1f, 0f)
            // Modell: zentrieren, auf Einheitsgröße bringen, Z nach oben (Teil steht auf der Druckplatte), dann drehen.
            Matrix.setIdentityM(modell, 0)
            Matrix.rotateM(modell, 0, drehX, 1f, 0f, 0f)
            Matrix.rotateM(modell, 0, drehY, 0f, 1f, 0f)
            Matrix.rotateM(modell, 0, -90f, 1f, 0f, 0f)
            val s = 1f / groesse
            Matrix.scaleM(modell, 0, s, s, s)
            Matrix.translateM(modell, 0, -mitte[0], -mitte[1], -mitte[2])
            Matrix.multiplyMM(tmp, 0, sicht, 0, modell, 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
            val nurDrehung = FloatArray(16).also { Matrix.setIdentityM(it, 0); Matrix.rotateM(it, 0, drehX, 1f, 0f, 0f); Matrix.rotateM(it, 0, drehY, 0f, 1f, 0f); Matrix.rotateM(it, 0, -90f, 1f, 0f, 0f) }
            GLES20.glUseProgram(programm)
            val aPos = GLES20.glGetAttribLocation(programm, "aPos"); val aNor = GLES20.glGetAttribLocation(programm, "aNor")
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(programm, "uMvp"), 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(programm, "uModell"), 1, false, nurDrehung, 0)
            GLES20.glUniform3f(GLES20.glGetUniformLocation(programm, "uFarbe"), 0.36f, 0.62f, 0.95f)
            GLES20.glEnableVertexAttribArray(aPos); GLES20.glEnableVertexAttribArray(aNor)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, pos)
            GLES20.glVertexAttribPointer(aNor, 3, GLES20.GL_FLOAT, false, 0, nor)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, anzahl)
            GLES20.glDisableVertexAttribArray(aPos); GLES20.glDisableVertexAttribArray(aNor)
        }
    }
}
