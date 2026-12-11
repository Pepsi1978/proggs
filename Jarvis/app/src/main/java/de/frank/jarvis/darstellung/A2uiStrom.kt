package de.frank.jarvis.darstellung

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Dynamisches Design in Echtzeit: liest die Ausgabe des Gestalters, während sie entsteht. Jeder vollständig geschriebene Baustein
 * der components-Liste kommt einzeln in [bausteine] (Klammern und Zeichenketten werden mitgezählt, unfertige Bausteine nie gelesen).
 */
internal class A2uiStrom {
    private val roh = StringBuilder()
    private var pos = 0
    private var gefunden = false
    private var tiefe = 0
    private var imText = false
    private var flucht = false
    private var objAb = -1
    private var zu = false
    val bausteine = JSONArray()

    /** Hängt ein Stück an; true = mindestens ein Baustein ist neu vollständig. */
    fun neu(delta: String): Boolean {
        if (zu) return false
        roh.append(delta)
        if (!gefunden) {
            val k = roh.indexOf("\"components\"")
            if (k < 0) return false
            val klammer = roh.indexOf("[", k)
            if (klammer < 0) return false
            gefunden = true
            pos = klammer + 1
        }
        var neu = false
        while (pos < roh.length && !zu) {
            val c = roh[pos]
            if (imText) {
                if (flucht) flucht = false else if (c == '\\') flucht = true else if (c == '"') imText = false
            } else when (c) {
                '"' -> imText = true
                '{', '[' -> { if (tiefe == 0 && c == '{') objAb = pos; tiefe++ }
                '}', ']' -> if (tiefe == 0) zu = true else {
                    tiefe--
                    if (tiefe == 0 && c == '}' && objAb >= 0) {
                        runCatching { JSONObject(roh.substring(objAb, pos + 1)) }.getOrNull()?.let { bausteine.put(it); neu = true }
                        objAb = -1
                    }
                }
            }
            pos++
        }
        return neu
    }
}

/**
 * Die entstehende Oberfläche einer Antwort: wächst mit jedem fertigen Baustein des Gestalters ([zeige]), bis das geprüfte
 * Endlayout an der Nachricht hängt. Nur im Speicher, nie gespeichert.
 */
class A2uiEntwurf(val beginn: Long, val frueh: Boolean) {
    var wurzel by mutableStateOf<A2uiLayout.Knoten?>(null)
        private set
    var bausteine by mutableIntStateOf(0)
        private set
    @Volatile var ersterBausteinAm = 0L
        private set

    /** Der Gestalter ist fertig (mit Endstand) oder ohne Layout geendet: keine Fortschrittsanzeige mehr. */
    var fertig by mutableStateOf(false)
        private set
    var ohneLayout by mutableStateOf(false)
        private set

    fun zeige(w: A2uiLayout.Knoten, anzahl: Int) {
        if (ersterBausteinAm == 0L) ersterBausteinAm = System.currentTimeMillis()
        wurzel = w
        bausteine = anzahl
    }

    fun abschliessen(endstand: A2uiLayout.Knoten?, anzahl: Int) {
        if (endstand != null) zeige(endstand, anzahl) else ohneLayout = true
        fertig = true
    }
}
