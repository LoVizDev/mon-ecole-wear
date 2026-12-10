package com.robin.monecole.wear

import android.util.Base64
import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Chaîne JSON sans le piège du "null" littéral. */
fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key, "")

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

fun b64Decode(s: String?): String {
    if (s.isNullOrEmpty()) return ""
    return try {
        String(Base64.decode(s, Base64.DEFAULT), Charsets.UTF_8)
    } catch (e: Exception) {
        s
    }
}

private val ENTITIES = mapOf(
    "nbsp" to " ", "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
    "eacute" to "é", "egrave" to "è", "ecirc" to "ê", "agrave" to "à", "acirc" to "â", "ccedil" to "ç",
    "ocirc" to "ô", "ucirc" to "û", "ugrave" to "ù", "icirc" to "î", "iuml" to "ï", "euml" to "ë",
    "Eacute" to "É", "Egrave" to "È", "Agrave" to "À", "Ccedil" to "Ç", "laquo" to "«", "raquo" to "»",
    "rsquo" to "’", "lsquo" to "‘", "ldquo" to "“", "rdquo" to "”", "hellip" to "…", "ndash" to "–",
    "mdash" to "—", "euro" to "€", "deg" to "°", "oelig" to "œ", "OElig" to "Œ",
)

/** HTML d'École Directe → texte lisible. */
fun htmlToText(html: String): String {
    var s = html
    s = s.replace(Regex("<\\s*br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
    s = s.replace(Regex("<\\s*li[^>]*>", RegexOption.IGNORE_CASE), "\n• ")
    s = s.replace(Regex("</(p|div|h[1-6]|tr|ul|ol)>", RegexOption.IGNORE_CASE), "\n")
    s = s.replace(Regex("<[^>]+>"), "")
    s = s.replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: "" }
    s = s.replace(Regex("&#x([0-9a-fA-F]+);")) { m -> m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: "" }
    s = s.replace(Regex("&([a-zA-Z]+);")) { m -> ENTITIES[m.groupValues[1]] ?: m.value }
    s = s.replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n")
    return s.trim()
}

fun decodeHtml(b64: String?): String = htmlToText(b64Decode(b64))

/** "12,5" → 12.5 ; null si ce n'est pas une note chiffrée. */
fun toNum(v: String?): Double? = v?.replace(',', '.')?.trim()?.toDoubleOrNull()

fun fmtNum(n: Double?): String {
    if (n == null || n.isNaN()) return "–"
    return String.format(Locale.FRANCE, "%.2f", n).replace(Regex(",00$"), "").replace(Regex("(,\\d)0$"), "$1")
}

private val DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

fun parseDateTime(s: String): LocalDateTime? = try {
    LocalDateTime.parse(s.take(16).replace('T', ' '), DT)
} catch (e: Exception) {
    null
}

fun parseDay(s: String): LocalDate? = try {
    LocalDate.parse(s.take(10))
} catch (e: Exception) {
    null
}

fun fmtTime(s: String): String {
    val d = parseDateTime(s) ?: return ""
    return String.format(Locale.FRANCE, "%02dh%02d", d.hour, d.minute)
}

private val JOURS = listOf("Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche")
private val MOIS = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")

fun fmtDay(d: LocalDate?): String {
    if (d == null) return ""
    val today = LocalDate.now()
    return when (d) {
        today -> "Aujourd'hui"
        today.plusDays(1) -> "Demain"
        today.minusDays(1) -> "Hier"
        else -> "${JOURS[d.dayOfWeek.value - 1]} ${d.dayOfMonth} ${MOIS[d.monthValue - 1]}"
    }
}

fun fmtDayShort(s: String): String {
    val d = parseDay(s) ?: return ""
    return "${d.dayOfMonth} ${MOIS[d.monthValue - 1]}"
}

fun capitalizeName(s: String): String =
    s.lowercase(Locale.FRANCE).split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

private val PALETTE = listOf(
    0xFF7C9CFF, 0xFF5ED3A8, 0xFFFFB86B, 0xFFFF7A90, 0xFFB58CFF,
    0xFF4CC9F0, 0xFFF7D154, 0xFFFF9F6E, 0xFF8BD17C, 0xFFE58BD8,
)

/** Couleur stable pour une matière. */
fun subjectColor(code: String): Color {
    var h = 0L
    for (ch in code) h = (h * 31 + ch.code) and 0xFFFFFFFFL
    return Color(PALETTE[(h % PALETTE.size).toInt()])
}

// ---------- Notes ----------

class NoteLine(val matiere: String, val devoir: String, val valeur: String, val sur: String, val date: String, val sur20: Double?)

class SubjectAvg(val nom: String, val code: String, val moyenne: Double?, val classe: Double?)

class NotesView(val periode: String, val generale: Double?, val subjects: List<SubjectAvg>, val last: List<NoteLine>)

private fun sur20(n: JSONObject): Double? {
    if (n.optBoolean("nonSignificatif")) return null
    val v = toNum(n.str("valeur")) ?: return null
    val sur = toNum(n.str("noteSur")) ?: 20.0
    if (sur <= 0) return null
    return v / sur * 20
}

private fun moyenne(notes: List<JSONObject>): Double? {
    var sum = 0.0
    var w = 0.0
    for (n in notes) {
        val v = sur20(n) ?: continue
        val c = toNum(n.str("coef")) ?: 1.0
        if (c <= 0) continue
        sum += v * c
        w += c
    }
    return if (w > 0) sum / w else null
}

fun buildNotes(data: JSONObject): NotesView {
    val all = (data.optJSONArray("notes") ?: JSONArray()).objects()
    val periodes = (data.optJSONArray("periodes") ?: JSONArray()).objects()
    val today = LocalDate.now().toString()
    val period = periodes.firstOrNull { !it.optBoolean("annuel") && it.str("dateDebut") <= today && today <= it.str("dateFin") }
        ?: periodes.firstOrNull { !it.optBoolean("annuel") }
        ?: periodes.firstOrNull()
    val inPeriod = if (period == null || period.optBoolean("annuel")) all else all.filter { it.str("codePeriode") == period.str("codePeriode") }
    val ens = period?.optJSONObject("ensembleMatieres") ?: JSONObject()
    val disciplines = (ens.optJSONArray("disciplines") ?: JSONArray()).objects()

    val subjects = ArrayList<SubjectAvg>()
    val known = HashSet<String>()
    for (d in disciplines) {
        if (d.optBoolean("groupeMatiere") || d.optBoolean("sousMatiere")) continue
        val code = d.str("codeMatiere")
        known.add(code)
        val m = toNum(d.str("moyenne")) ?: moyenne(inPeriod.filter { it.str("codeMatiere") == code })
        subjects.add(SubjectAvg(d.str("discipline"), code, m, toNum(d.str("moyenneClasse"))))
    }
    for ((code, list) in inPeriod.filter { it.str("codeMatiere") !in known }.groupBy { it.str("codeMatiere") }) {
        subjects.add(SubjectAvg(list.first().str("libelleMatiere"), code, moyenne(list), null))
    }

    var generale = toNum(ens.str("moyenneGenerale"))
    if (generale == null) {
        val ms = subjects.mapNotNull { it.moyenne }
        generale = if (ms.isNotEmpty()) ms.average() else null
    }

    val last = inPeriod
        .sortedByDescending { it.str("dateSaisie").ifEmpty { it.str("date") } }
        .take(12)
        .map { NoteLine(it.str("libelleMatiere"), it.str("devoir"), it.str("valeur"), it.str("noteSur"), it.str("date"), sur20(it)) }

    return NotesView(period?.str("periode") ?: "", generale, subjects, last)
}
