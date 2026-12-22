package de.frank.jarvis.cad

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.hypot
import kotlin.math.max

/**
 * Zustand der 3D-Ansicht außerhalb der Ansicht selbst: Blickwinkel, Zoom, Maßanzeige, Auswahl und Vollbild.
 * Vollbild ist nur ein zweiter Behälter für denselben Zustand; beim Zurückkehren bleibt alles erhalten.
 */
class Blick {
    var gier by mutableStateOf(Raum3D.GIER_START)
    var nick by mutableStateOf(Raum3D.NICK_START)
    var abstand by mutableStateOf(Raum3D.ABSTAND_START)
    var masseAn by mutableStateOf(true)
    var auswahl by mutableStateOf<Set<Int>>(emptySet())
    var vollbild by mutableStateOf(false)
    /** Maßstab 1:1 (nur Anzeige): Abstand folgt aus der Bildschirmgröße, nicht aus [abstand]. */
    var einsZuEins by mutableStateOf(false)
    /** Drahtmodell: Flächen durchsichtig, alle Modelllinien sichtbar, auch die hinteren. */
    var draht by mutableStateOf(false)

    /** Zusätzliche Vergrößerung, wenn [abstand] schon am nächsten ist (1 = aus). */
    var lupe by mutableStateOf(1.0)
    /** Modellpunkt (mm) in der Bildmitte; null = Mitte des Teils. */
    var fokus by mutableStateOf<DoubleArray?>(null)

    fun zuruecksetzen() { gier = Raum3D.GIER_START; nick = Raum3D.NICK_START; abstand = Raum3D.ABSTAND_START; lupe = 1.0; fokus = null }

    /** Wieder das ganze Teil, Blickrichtung bleibt. Nur nach Lupe, Heranholen oder Verschieben, sonst gilt Franks Zoom weiter. */
    fun ganzesTeil() {
        if (lupe > 1.0 || fokus != null) { abstand = Raum3D.ABSTAND_START; lupe = 1.0; fokus = null }
    }

    /**
     * Holt [punkte] (Maßlinie und Messstellen am Teil) groß in die Bildmitte, ohne die Blickrichtung zu ändern; gedreht wird danach um sie.
     * [seiten] = Breite durch Höhe der Ansicht. Im Maßstab 1:1 rückt nur die Bildmitte dorthin, die Größe bleibt echt.
     */
    fun heranholen(punkte: List<DoubleArray>, grenzen: FloatArray, seiten: Double) {
        val von = DoubleArray(3) { i -> punkte.minOf { it[i] } }; val bis = DoubleArray(3) { i -> punkte.maxOf { it[i] } }
        fokus = DoubleArray(3) { (von[it] + bis[it]) / 2 }
        if (einsZuEins) return
        val lang = kotlin.math.sqrt((0..2).sumOf { (bis[it] - von[it]) * (bis[it] - von[it]) })
        // Sichtbare Höhe: Diagonale mit Rand, mindestens 16 mm, damit die Umgebung erkennbar bleibt; im Hochformat zählt die Breite.
        naehe(max(lang * 1.5, 16.0) / seiten.coerceIn(0.2, 1.0) * Raum3D.massstab(grenzen) / (2 * kotlin.math.tan(Math.toRadians(Raum3D.SICHTWINKEL / 2))))
    }

    /** Setzt den gedachten Kameraabstand [w]; was näher wäre als erlaubt, übernimmt die Lupe. */
    private fun naehe(w: Double) {
        abstand = w.coerceIn(Raum3D.ABSTAND_MIN, Raum3D.ABSTAND_MAX)
        lupe = (Raum3D.ABSTAND_MIN / w).coerceIn(1.0, Raum3D.LUPE_MAX)
    }

    /** Verschiebt das Bild um ([dx], [dy]) Bildpunkte (zwei Finger). */
    fun verschieben(dx: Double, dy: Double, grenzen: FloatArray, hoehePx: Double, pxProMm: Double) {
        val mm = if (einsZuEins) 1 / pxProMm
            else 2 * abstand / lupe * kotlin.math.tan(Math.toRadians(Raum3D.SICHTWINKEL / 2)) / hoehePx / Raum3D.massstab(grenzen)
        val r = Raum3D.drehung(gier, nick)
        val m = fokus ?: DoubleArray(3) { (grenzen[it] + grenzen[it + 3]) / 2.0 }
        // Nie weiter als bis an den Rand des Teils (oder wo die Bildmitte nach dem Heranholen schon liegt): Es geht nicht aus dem Bild verloren.
        fokus = DoubleArray(3) { (m[it] - (r[it] * dx - r[it + 3] * dy) * mm).coerceIn(minOf(grenzen[it].toDouble(), m[it]), maxOf(grenzen[it + 3].toDouble(), m[it])) }
    }

    /** Feste Ansicht aus [Raum3D.ANSICHTEN] (Knöpfe am Modell und Sprache); „Schräg“ ist die Ausgangslage samt Abstand. */
    fun ansicht(name: String) {
        if (name == "Schräg") zuruecksetzen()
        else Raum3D.ANSICHTEN.firstOrNull { it.first == name }?.second?.let { (g, n) -> gier = g; nick = n; ganzesTeil() }
    }

    fun abbildung(grenzen: FloatArray, breite: Double, hoehe: Double, pxProMm: Double): Abbildung {
        if (einsZuEins) return Abbildung(grenzen, gier, nick, Raum3D.abstandEinsZuEins(grenzen, hoehe, pxProMm), breite, hoehe, Raum3D.SICHTWINKEL_EINS, fokus)
        // Gleich große Darstellung von weiter weg mit engerem Winkel (siehe ABSTAND_KAMERA).
        val fern = max(abstand, Raum3D.ABSTAND_KAMERA)
        val winkel = 2 * Math.toDegrees(kotlin.math.atan(kotlin.math.tan(Math.toRadians(Raum3D.SICHTWINKEL / 2)) * abstand / fern / lupe))
        return Abbildung(grenzen, gier, nick, fern, breite, hoehe, winkel, fokus)
    }

    /** Zoomen; im 1:1 vom gerade gezeigten Bild aus (gleich groß mit normalem Winkel), dann ist 1:1 aus. */
    fun zoomen(faktor: Double, einsZuEinsAbstand: Double) {
        if (einsZuEins) { abstand = Raum3D.abstandNachEinsZuEins(einsZuEinsAbstand); lupe = 1.0; einsZuEins = false }
        if (lupe > 1.0 || (faktor > 1 && abstand / faktor < Raum3D.ABSTAND_MIN)) naehe(abstand / lupe / faktor)
        else abstand = Raum3D.zoomen(abstand, faktor)
    }
    fun umschalten(id: Int) { auswahl = if (id in auswahl) auswahl - id else auswahl + id }

    companion object {
        val Sicherung: Saver<Blick, Any> = listSaver(
            save = { listOf(it.gier, it.nick, it.abstand, it.masseAn, it.auswahl.toList(), it.vollbild, it.einsZuEins, it.draht, it.lupe, it.fokus?.toList() ?: emptyList<Double>()) },
            restore = { l ->
                Blick().apply {
                    gier = l[0] as Double; nick = l[1] as Double; abstand = l[2] as Double; masseAn = l[3] as Boolean
                    @Suppress("UNCHECKED_CAST") auswahl = (l[4] as List<Int>).toSet(); vollbild = l[5] as Boolean
                    einsZuEins = l[6] as Boolean; draht = l[7] as Boolean
                    // Ein Stand von vor dem Update hat diese beiden noch nicht.
                    lupe = l.getOrNull(8) as? Double ?: 1.0
                    @Suppress("UNCHECKED_CAST") fokus = (l.getOrNull(9) as? List<Double>)?.takeIf { it.size == 3 }?.toDoubleArray()
                }
            },
        )
    }
}

/**
 * Bildschirmmaß für „Maßstab 1:1“: Pixel je Millimeter aus der gemeldeten Pixeldichte, mit Franks Kalibrierfaktor
 * (je Pixeldichte gespeichert, damit Innen- und Außendisplay des Fold getrennt stimmen). Ohne Kalibrierung ist die Größe nur ungefähr.
 */
object CadKalibrierung {
    var faktor by mutableStateOf(1.0)
    var kalibriert by mutableStateOf(false)
    private var geladenFuer = -1

    private fun dichte(c: Context) = c.resources.displayMetrics.let { (it.xdpi + it.ydpi) / 2 }
    private fun schluessel(c: Context) = "kalibrierung_" + Math.round(dichte(c))

    fun pxProMm(c: Context): Double {
        val k = Math.round(dichte(c))
        if (k != geladenFuer) {
            geladenFuer = k
            val sp = c.getSharedPreferences("cad", Context.MODE_PRIVATE)
            val f = sp.getFloat(schluessel(c), 0f)
            kalibriert = f > 0f; faktor = if (f > 0f) f.toDouble() else 1.0
        }
        return dichte(c) / 25.4 * faktor
    }

    fun speichern(c: Context, neu: Double) {
        faktor = neu; kalibriert = true
        c.getSharedPreferences("cad", Context.MODE_PRIVATE).edit().putFloat(schluessel(c), neu.toFloat()).apply()
    }

    fun zuruecksetzen(c: Context) {
        faktor = 1.0; kalibriert = false
        c.getSharedPreferences("cad", Context.MODE_PRIVATE).edit().remove(schluessel(c)).apply()
    }
}

/**
 * 3D-Ansicht mit Tiefenpuffer (OpenGL ES 2) vor einem ruhigen Zeichenbrett mit Raster: ein Finger dreht frei über 360° in beide Richtungen,
 * zwei Finger zoomen und verschieben, kurzes Tippen meldet die Stelle ([tippen]) zur Auswahl. Zeigt genau das Netz, das auch in 3MF/STL geht.
 * Gezeichnet wird nur bei Änderungen (RENDERMODE_WHEN_DIRTY).
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Vorschau3D(context: Context, private val dunkel: Boolean, private val blick: Blick, private val tippen: (Float, Float) -> Unit) : GLSurfaceView(context) {
    private val maler = Maler()
    private var letztX = 0f
    private var letztY = 0f
    private var startX = 0f
    private var startY = 0f
    private var startZeit = 0L
    private var gezogen = false
    private var mehrfinger = false
    private var richtung = 1.0
    private var paarX = Float.NaN
    private var paarY = Float.NaN
    private val schwelle = ViewConfiguration.get(context).scaledTouchSlop
    private val zoom = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        private var gesamt = 1.0
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean { gesamt = 1.0; return true }
        override fun onScale(d: ScaleGestureDetector): Boolean {
            // Beim Verschieben ändert sich der Fingerabstand immer ein wenig: 1:1 endet erst bei deutlichem Zoomen.
            gesamt *= d.scaleFactor
            if (blick.einsZuEins && kotlin.math.abs(gesamt - 1) < 0.08) return true
            // Zoomen verlässt den Maßstab 1:1 ohne Sprung: vom gerade gezeigten Abstand aus weiter.
            blick.zoomen(d.scaleFactor.toDouble(), maler.zuletztAbstand); requestRender(); return true
        }
    })

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        preserveEGLContextOnPause = true
        setRenderer(maler)
        renderMode = RENDERMODE_WHEN_DIRTY
        contentDescription = "Drehbare 3D-Ansicht des Teils"
    }

    fun setzeNetz(n: Netz?, auswahl: Set<Int>) { queueEvent { maler.netz(n, auswahl) }; requestRender() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        zoom.onTouchEvent(e)
        // Neuer Finger oder einer weniger: Die Mitte der Finger springt, der Zug beginnt neu.
        if (e.actionMasked != MotionEvent.ACTION_MOVE) { paarX = Float.NaN; paarY = Float.NaN }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                letztX = e.x; letztY = e.y; startX = e.x; startY = e.y; startZeit = System.currentTimeMillis()
                gezogen = false; mehrfinger = false
                // Kopfüber dreht die Waagrechte spiegelverkehrt; die Richtung gilt für den ganzen Zug.
                richtung = Raum3D.gierRichtung(blick.nick)
            }
            MotionEvent.ACTION_POINTER_DOWN -> mehrfinger = true
            MotionEvent.ACTION_MOVE -> if (e.pointerCount == 2) {
                val x = (e.getX(0) + e.getX(1)) / 2; val y = (e.getY(0) + e.getY(1)) / 2
                val g = maler.netzGrenzen
                if (!paarX.isNaN() && g != null) {
                    blick.verschieben((x - paarX).toDouble(), (y - paarY).toDouble(), g, max(1, height).toDouble(), CadKalibrierung.pxProMm(context)); requestRender()
                }
                paarX = x; paarY = y
            } else if (e.pointerCount == 1 && !zoom.isInProgress && !mehrfinger) {
                if (!gezogen && hypot(e.x - startX, e.y - startY) > schwelle) gezogen = true
                if (gezogen) {
                    blick.gier = Raum3D.winkel(blick.gier + richtung * (e.x - letztX) * Raum3D.ZUG)
                    blick.nick = Raum3D.winkel(blick.nick + (e.y - letztY) * Raum3D.ZUG)
                    requestRender()
                }
                letztX = e.x; letztY = e.y
            }
            MotionEvent.ACTION_UP -> {
                if (!gezogen && !mehrfinger && System.currentTimeMillis() - startZeit < 400) tippen(e.x, e.y)
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    private inner class Maler : Renderer {
        private var programm = 0
        private var raster = 0
        private var pos: FloatBuffer? = null
        private var nor: FloatBuffer? = null
        private var farbe: FloatBuffer? = null
        private var anzahl = 0
        private var grenzen = FloatArray(6)
        private var breite = 1
        private var hoehe = 1
        /** Grenzen des gezeigten Netzes für die Bedienung; null, solange nichts gezeigt wird. */
        @Volatile var netzGrenzen: FloatArray? = null
        @Volatile var zuletztAbstand = Raum3D.ABSTAND_START
        private val proj = FloatArray(16); private val sicht = FloatArray(16)
        private val mvp = FloatArray(16); private val tmp = FloatArray(16)
        private val flaeche = puffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))

        fun netz(n: Netz?, auswahl: Set<Int>) {
            if (n == null || n.dreiecke == 0) { anzahl = 0; netzGrenzen = null; return }
            // Reicht der Speicher für die Puffer nicht (sehr feines Modell vom CAD Skill): nichts zeichnen statt abzustürzen.
            try {
                val f = FloatArray(n.dreiecke * 9)
                for (t in 0 until n.dreiecke) {
                    val gew = n.merkmal.getOrElse(t) { -1 }.let { it >= 0 && it in auswahl }
                    val r = if (gew) 0.98f else 0.36f; val g = if (gew) 0.55f else 0.62f; val b = if (gew) 0.12f else 0.95f
                    for (k in 0 until 3) { val o = (t * 3 + k) * 3; f[o] = r; f[o + 1] = g; f[o + 2] = b }
                }
                val p = puffer(n.pos); val no = puffer(n.nor); val fa = puffer(f)
                pos = p; nor = no; farbe = fa
                grenzen = n.grenzen()
                netzGrenzen = grenzen
                anzahl = n.dreiecke * 3
            } catch (_: OutOfMemoryError) {
                anzahl = 0
                de.frank.jarvis.observability.Logbuch.system("Drucker-Skill", "3D-Ansicht: zu wenig Speicher für ${n.dreiecke} Dreiecke")
            }
        }

        private fun puffer(a: FloatArray) = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            val vs = """
                uniform mat4 uMvp; uniform mat4 uModell;
                attribute vec3 aPos; attribute vec3 aNor; attribute vec3 aFarbe; varying vec3 vFarbe;
                void main() {
                  vec3 n = normalize((uModell * vec4(aNor, 0.0)).xyz);
                  vec3 l = normalize(vec3(0.35, 0.55, 0.75));
                  float licht = 0.28 + 0.62 * max(dot(n, l), 0.0) + 0.12 * max(dot(n, vec3(-0.4, -0.2, 0.5)), 0.0);
                  vFarbe = aFarbe * licht;
                  gl_Position = uMvp * vec4(aPos, 1.0);
                }"""
            val fs = """
                precision mediump float; varying vec3 vFarbe; uniform float uAlpha;
                void main() { gl_FragColor = vec4(vFarbe, uAlpha); }"""
            programm = programm(vs, fs)
            // Zeichenbrett: feines Raster alle uSchritt Pixel, kräftiger alle fünf.
            val rvs = "attribute vec2 aEcke; void main() { gl_Position = vec4(aEcke, 0.0, 1.0); }"
            val rfs = """
                precision mediump float; uniform vec3 uGrund; uniform vec3 uFein; uniform vec3 uGrob; uniform float uSchritt;
                void main() {
                  vec2 p = gl_FragCoord.xy;
                  vec2 a = mod(p, uSchritt); vec2 b = mod(p, uSchritt * 5.0);
                  vec3 c = uGrund;
                  if (a.x < 1.0 || a.y < 1.0) c = uFein;
                  if (b.x < 1.5 || b.y < 1.5) c = uGrob;
                  gl_FragColor = vec4(c, 1.0);
                }"""
            raster = programm(rvs, rfs)
        }

        private fun programm(vs: String, fs: String) = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, shader(GLES20.GL_VERTEX_SHADER, vs))
            GLES20.glAttachShader(it, shader(GLES20.GL_FRAGMENT_SHADER, fs))
            GLES20.glLinkProgram(it)
        }

        private fun shader(art: Int, quelle: String) = GLES20.glCreateShader(art).also { GLES20.glShaderSource(it, quelle); GLES20.glCompileShader(it) }

        override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
            GLES20.glViewport(0, 0, w, h)
            breite = max(1, w); hoehe = max(1, h)
            Matrix.perspectiveM(proj, 0, Raum3D.SICHTWINKEL.toFloat(), breite.toFloat() / hoehe, Raum3D.NAH.toFloat(), Raum3D.FERN.toFloat())
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glDepthMask(true)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            // Raster ohne Tiefe
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glUseProgram(raster)
            if (dunkel) {
                GLES20.glUniform3f(GLES20.glGetUniformLocation(raster, "uGrund"), 0.09f, 0.10f, 0.13f)
                GLES20.glUniform3f(GLES20.glGetUniformLocation(raster, "uFein"), 0.12f, 0.135f, 0.17f)
                GLES20.glUniform3f(GLES20.glGetUniformLocation(raster, "uGrob"), 0.16f, 0.18f, 0.23f)
            } else {
                GLES20.glUniform3f(GLES20.glGetUniformLocation(raster, "uGrund"), 0.95f, 0.96f, 0.97f)
                GLES20.glUniform3f(GLES20.glGetUniformLocation(raster, "uFein"), 0.90f, 0.915f, 0.935f)
                GLES20.glUniform3f(GLES20.glGetUniformLocation(raster, "uGrob"), 0.83f, 0.855f, 0.89f)
            }
            GLES20.glUniform1f(GLES20.glGetUniformLocation(raster, "uSchritt"), 12f * resources.displayMetrics.density)
            val aEcke = GLES20.glGetAttribLocation(raster, "aEcke")
            GLES20.glEnableVertexAttribArray(aEcke)
            GLES20.glVertexAttribPointer(aEcke, 2, GLES20.GL_FLOAT, false, 0, flaeche)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aEcke)
            if (anzahl == 0) return
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            val abb = blick.abbildung(grenzen, breite.toDouble(), hoehe.toDouble(), CadKalibrierung.pxProMm(context))
            zuletztAbstand = abb.abstand
            Matrix.perspectiveM(proj, 0, abb.sichtwinkel.toFloat(), breite.toFloat() / hoehe, abb.nah.toFloat(), abb.fern.toFloat())
            Matrix.setLookAtM(sicht, 0, 0f, 0f, abb.abstand.toFloat(), 0f, 0f, 0f, 0f, 1f, 0f)
            Matrix.multiplyMM(tmp, 0, sicht, 0, abb.glModell(), 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
            GLES20.glUseProgram(programm)
            val aPos = GLES20.glGetAttribLocation(programm, "aPos"); val aNor = GLES20.glGetAttribLocation(programm, "aNor"); val aFarbe = GLES20.glGetAttribLocation(programm, "aFarbe")
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(programm, "uMvp"), 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(programm, "uModell"), 1, false, abb.glDrehung(), 0)
            // Drahtmodell: Flächen nur als zarter Schleier, ohne Tiefe zu schreiben; die Linien zeichnet die Überlagerung.
            if (blick.draht) {
                GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
                GLES20.glUniform1f(GLES20.glGetUniformLocation(programm, "uAlpha"), 0.16f)
            } else {
                GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDepthMask(true)
                GLES20.glUniform1f(GLES20.glGetUniformLocation(programm, "uAlpha"), 1f)
            }
            GLES20.glEnableVertexAttribArray(aPos); GLES20.glEnableVertexAttribArray(aNor); GLES20.glEnableVertexAttribArray(aFarbe)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, pos)
            GLES20.glVertexAttribPointer(aNor, 3, GLES20.GL_FLOAT, false, 0, nor)
            GLES20.glVertexAttribPointer(aFarbe, 3, GLES20.GL_FLOAT, false, 0, farbe)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, anzahl)
            GLES20.glDisableVertexAttribArray(aPos); GLES20.glDisableVertexAttribArray(aNor); GLES20.glDisableVertexAttribArray(aFarbe)
        }
    }
}
