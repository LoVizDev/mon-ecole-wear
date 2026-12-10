package com.robin.monecole.wear

import android.app.RemoteInput
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Card
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.input.RemoteInputIntentHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime

// Couleurs reprises du thème sombre « verre liquide » de l'appli téléphone
val Accent = Color(0xFF8AA6FF)
val Good = Color(0xFF5ED3A8)
val Warn = Color(0xFFFFB86B)
val Bad = Color(0xFFFF6B7F)
val Sub = Color(0xFFA3A3B0)
val Surface = Color(0xFF16161C)

private val AppColors = Colors(
    primary = Accent,
    primaryVariant = Accent,
    secondary = Good,
    secondaryVariant = Good,
    background = Color.Black,
    surface = Surface,
    error = Bad,
    onPrimary = Color(0xFF0B0B10),
    onSecondary = Color(0xFF0B0B10),
    onBackground = Color(0xFFF4F4F7),
    onSurface = Color(0xFFF4F4F7),
    onSurfaceVariant = Sub,
    onError = Color.Black,
)

fun gradeColor(v: Double?): Color = when {
    v == null -> Sub
    v >= 14 -> Good
    v >= 10 -> Color(0xFFF4F4F7)
    v >= 8 -> Warn
    else -> Bad
}

/** Éléments choisis dans une liste, lus par l'écran de détail. */
object Sel {
    var devoirDate: String = ""
    var devoirId: Int = 0
    var devoirMatiere: String = ""
    var messageId: Int = 0
    var messageSubject: String = ""
    var messageFrom: String = ""
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ed.init(this)
        setContent { MaterialTheme(colors = AppColors) { App() } }
    }
}

sealed class Stage {
    object Boot : Stage()
    class Login(val error: String? = null) : Stage()
    class TwoFa(val token: String) : Stage()
    class BootError(val message: String) : Stage()
    object Main : Stage()
}

@Composable
fun App() {
    var stage by remember { mutableStateOf<Stage>(Stage.Boot) }
    val onLogin: (LoginResult) -> Unit = { r ->
        stage = when {
            r.ok -> Stage.Main
            r.need2fa && r.token2fa != null -> Stage.TwoFa(r.token2fa)
            else -> Stage.Login("Connexion impossible.")
        }
    }
    when (val s = stage) {
        is Stage.Boot -> {
            LaunchedEffect(Unit) {
                if (!Ed.hasCreds()) {
                    stage = Stage.Login()
                } else {
                    try {
                        onLogin(withContext(Dispatchers.IO) { Ed.resume() })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: EdError) {
                        stage = if (e.code == 505) Stage.Login(e.message) else Stage.BootError(e.message ?: "Erreur")
                    } catch (e: Exception) {
                        stage = Stage.BootError(e.message ?: "Erreur")
                    }
                }
            }
            Centered { CircularProgressIndicator() }
        }
        is Stage.BootError -> Page {
            item { Text(s.message, textAlign = TextAlign.Center, color = Bad, fontSize = 13.sp) }
            item { MenuChip("Réessayer") { stage = Stage.Boot } }
            item { MenuChip("Changer de compte", secondary = true) { Ed.logout(); stage = Stage.Login() } }
        }
        is Stage.Login -> LoginScreen(s.error, onLogin)
        is Stage.TwoFa -> TwoFaScreen(s.token, onLogin) { stage = Stage.Login() }
        is Stage.Main -> MainNav { Ed.logout(); stage = Stage.Login() }
    }
}

// ---------- Briques d'interface ----------

@Composable
fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { content() }
}

@Composable
fun Page(content: ScalingLazyListScope.() -> Unit) {
    val state = rememberScalingLazyListState()
    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = state) },
    ) {
        ScalingLazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().background(Color.Black),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content() }
    }
}

@Composable
fun Title(text: String) {
    Text(
        text,
        color = Accent,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
    )
}

@Composable
fun Info(text: String, color: Color = Sub) {
    Text(text, color = color, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
}

@Composable
fun MenuChip(label: String, sub: String? = null, secondary: Boolean = false, dot: Color? = null, onClick: () -> Unit) {
    Chip(
        onClick = onClick,
        label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        secondaryLabel = if (sub != null) {
            { Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } else {
            null
        },
        icon = if (dot != null) {
            { Box(Modifier.size(10.dp).background(dot, CircleShape)) }
        } else {
            null
        },
        colors = if (secondary) ChipDefaults.secondaryChipColors() else ChipDefaults.primaryChipColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

sealed class Res<out T> {
    object Loading : Res<Nothing>()
    class Ok<T>(val value: T) : Res<T>()
    class Err(val message: String) : Res<Nothing>()
}

class Loaded<T>(val res: Res<T>, val reload: () -> Unit)

/** Charge des données en arrière-plan ; recharge quand une clé change. */
@Composable
fun <T> rememberLoad(vararg keys: Any?, fetch: () -> T): Loaded<T> {
    var tick by remember { mutableStateOf(0) }
    var res by remember { mutableStateOf<Res<T>>(Res.Loading) }
    LaunchedEffect(tick, *keys) {
        res = Res.Loading
        res = try {
            Res.Ok(withContext(Dispatchers.IO) { fetch() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Res.Err(e.message ?: "Erreur")
        }
    }
    return Loaded(res) { tick++ }
}

/** Affiche l'état chargement / erreur, sinon le contenu. */
fun <T> ScalingLazyListScope.loadState(l: Loaded<T>, content: ScalingLazyListScope.(T) -> Unit) {
    when (val r = l.res) {
        is Res.Loading -> item { CircularProgressIndicator(modifier = Modifier.padding(top = 12.dp)) }
        is Res.Err -> {
            item { Info(r.message, Bad) }
            item { CompactChip(onClick = l.reload, label = { Text("Réessayer") }) }
        }
        is Res.Ok -> content(r.value)
    }
}

/** Ouvre le clavier / la dictée de la montre et renvoie le texte saisi. */
@Composable
fun rememberTextInput(label: String, onText: (String) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (data != null) {
            val text = RemoteInput.getResultsFromIntent(data)?.getCharSequence("txt")?.toString()
            if (text != null) onText(text)
        }
    }
    return {
        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(RemoteInput.Builder("txt").setLabel(label).build()))
        launcher.launch(intent)
    }
}

// ---------- Connexion ----------

@Composable
fun LoginScreen(initialError: String?, onLogin: (LoginResult) -> Unit) {
    var id by remember { mutableStateOf(Ed.savedId()) }
    var pwd by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf(initialError) }
    val scope = rememberCoroutineScope()
    val askId = rememberTextInput("Identifiant") { id = it.trim() }
    val askPwd = rememberTextInput("Mot de passe") { pwd = it }

    Page {
        item { Title("Mon École") }
        item { Info("Compte École Directe") }
        item { MenuChip("Identifiant", id.ifEmpty { "Appuie pour saisir" }, secondary = true, onClick = askId) }
        item {
            MenuChip("Mot de passe", if (pwd.isEmpty()) "Appuie pour saisir" else "•".repeat(pwd.length.coerceAtMost(12)), secondary = true, onClick = askPwd)
        }
        if (err != null) item { Info(err ?: "", Bad) }
        item {
            if (busy) {
                CircularProgressIndicator()
            } else {
                MenuChip("Connexion") {
                    if (id.isNotEmpty() && pwd.isNotEmpty()) {
                        busy = true
                        err = null
                        scope.launch {
                            try {
                                onLogin(withContext(Dispatchers.IO) { Ed.login(id, pwd) })
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                err = e.message ?: "Erreur"
                            } finally {
                                busy = false
                            }
                        }
                    } else {
                        err = "Saisis l'identifiant et le mot de passe."
                    }
                }
            }
        }
    }
}

@Composable
fun TwoFaScreen(token: String, onLogin: (LoginResult) -> Unit, onCancel: () -> Unit) {
    val q = rememberLoad(token) { Ed.get2faQuestion(token) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Page {
        item { Title("Question de sécurité") }
        loadState(q) { question ->
            item { Info(question.question, Color.White) }
            if (err != null) item { Info(err ?: "", Bad) }
            if (busy) {
                item { CircularProgressIndicator() }
            } else {
                items(question.propositions.size) { i ->
                    val (raw, label) = question.propositions[i]
                    MenuChip(label, secondary = true) {
                        busy = true
                        err = null
                        scope.launch {
                            try {
                                onLogin(withContext(Dispatchers.IO) { Ed.answer2fa(raw, token) })
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                err = e.message ?: "Erreur"
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            }
        }
        item { CompactChip(onClick = onCancel, label = { Text("Annuler") }, colors = ChipDefaults.secondaryChipColors()) }
    }
}

// ---------- Navigation ----------

@Composable
fun MainNav(onLogout: () -> Unit) {
    val student = remember { Ed.student() }
    if (student == null) {
        Page {
            item { Info("Aucun élève trouvé sur ce compte.", Bad) }
            item { MenuChip("Déconnexion", secondary = true, onClick = onLogout) }
        }
        return
    }
    val nav = rememberSwipeDismissableNavController()
    SwipeDismissableNavHost(navController = nav, startDestination = "home") {
        composable("home") { HomeScreen(student, { nav.navigate(it) }, onLogout) }
        composable("edt") { EdtScreen(student) }
        composable("devoirs") { DevoirsScreen(student) { nav.navigate("devoir") } }
        composable("devoir") { DevoirScreen(student) }
        composable("notes") { NotesScreen(student) }
        composable("messages") { MessagesScreen(student) { nav.navigate("message") } }
        composable("message") { MessageScreen(student) }
        composable("vie") { VieScreen(student) }
    }
}

// ---------- Accueil ----------

@Composable
fun CourseCard(k: JSONObject) {
    val cancelled = k.optBoolean("isAnnule")
    val name = k.str("matiere").ifEmpty { k.str("text") }.ifEmpty { if (k.str("typeCours") == "PERMANENCE") "Permanence" else "Cours" }
    val color = subjectColor(k.str("codeMatiere").ifEmpty { name })
    val place = listOf(k.str("salle"), capitalizeName(k.str("prof"))).filter { it.isNotBlank() }.joinToString(" · ")
    Card(onClick = {}, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(if (cancelled) Bad else color, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text("${fmtTime(k.str("start_date"))} – ${fmtTime(k.str("end_date"))}", fontSize = 12.sp, color = Sub)
        }
        Text(name, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = if (cancelled) Sub else Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (place.isNotEmpty()) Text(place, fontSize = 12.sp, color = Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (cancelled) Text("ANNULÉ", fontSize = 11.sp, color = Bad, fontWeight = FontWeight.Bold)
        else if (k.optBoolean("isModifie")) Text("MODIFIÉ", fontSize = 11.sp, color = Warn, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun HomeScreen(s: Student, go: (String) -> Unit, onLogout: () -> Unit) {
    val today = rememberLoad(s.id) { Ed.edt(s, LocalDate.now()) }
    Page {
        item { Title(if (s.prenom.isNotEmpty()) "Salut ${capitalizeName(s.prenom)}" else "Mon École") }
        when (val r = today.res) {
            is Res.Loading -> item { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
            is Res.Err -> item { Info(r.message, Bad) }
            is Res.Ok -> {
                val now = LocalDateTime.now()
                val next = r.value.firstOrNull { k ->
                    !k.optBoolean("isAnnule") && (parseDateTime(k.str("end_date"))?.isAfter(now) ?: false)
                }
                if (next != null) {
                    val started = parseDateTime(next.str("start_date"))?.isBefore(now) ?: false
                    item { Info(if (started) "En ce moment" else "Prochain cours") }
                    item { CourseCard(next) }
                } else {
                    item { Info(if (r.value.isEmpty()) "Pas de cours aujourd'hui" else "Plus de cours aujourd'hui") }
                }
            }
        }
        item { MenuChip("Emploi du temps", dot = Accent, secondary = true) { go("edt") } }
        item { MenuChip("Devoirs", dot = Good, secondary = true) { go("devoirs") } }
        item { MenuChip("Notes", dot = Warn, secondary = true) { go("notes") } }
        item { MenuChip("Messages", dot = Color(0xFFB58CFF), secondary = true) { go("messages") } }
        item { MenuChip("Vie scolaire", dot = Bad, secondary = true) { go("vie") } }
        item { Spacer(Modifier.height(4.dp)) }
        item { CompactChip(onClick = onLogout, label = { Text("Déconnexion") }, colors = ChipDefaults.secondaryChipColors()) }
        item { Info("v" + BuildConfig.VERSION_NAME) }
    }
}

// ---------- Emploi du temps ----------

@Composable
fun EdtScreen(s: Student) {
    var day by remember { mutableStateOf(LocalDate.now()) }
    val data = rememberLoad(day) { Ed.edt(s, day) }
    Page {
        item { Title(fmtDay(day)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactChip(onClick = { day = day.minusDays(1) }, label = { Text("◀") }, colors = ChipDefaults.secondaryChipColors())
                CompactChip(onClick = { day = LocalDate.now() }, label = { Text("Auj.") }, colors = ChipDefaults.secondaryChipColors())
                CompactChip(onClick = { day = day.plusDays(1) }, label = { Text("▶") }, colors = ChipDefaults.secondaryChipColors())
            }
        }
        loadState(data) { list ->
            if (list.isEmpty()) {
                item { Info("Aucun cours") }
            } else {
                items(list.size) { i -> CourseCard(list[i]) }
            }
        }
    }
}

// ---------- Devoirs ----------

class DevoirItem(val date: String, val id: Int, val matiere: String, val code: String, val fait: Boolean, val controle: Boolean)

@Composable
fun DevoirsScreen(s: Student, open: () -> Unit) {
    val data = rememberLoad(s.id) {
        val obj = Ed.devoirsAVenir(s)
        val out = ArrayList<DevoirItem>()
        for (date in obj.keys().asSequence().toList().sorted()) {
            for (h in (obj.optJSONArray(date) ?: JSONArray()).objects()) {
                out.add(DevoirItem(date, h.optInt("idDevoir"), h.str("matiere"), h.str("codeMatiere"), h.optBoolean("effectue"), h.optBoolean("interrogation")))
            }
        }
        out
    }
    Page {
        item { Title("Devoirs") }
        loadState(data) { list ->
            if (list.isEmpty()) item { Info("Rien à faire, profite !") }
            val reste = list.count { !it.fait }
            if (list.isNotEmpty()) item { Info(if (reste == 0) "Tout est fait" else "$reste à faire") }
            var lastDate = ""
            for (d in list) {
                if (d.date != lastDate) {
                    lastDate = d.date
                    val label = fmtDay(parseDay(d.date))
                    item { Text(label, color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
                }
                item {
                    MenuChip(
                        label = d.matiere,
                        sub = (if (d.controle) "Contrôle · " else "") + (if (d.fait) "Fait" else "À faire"),
                        secondary = true,
                        dot = if (d.fait) Good else if (d.controle) Bad else subjectColor(d.code),
                    ) {
                        Sel.devoirDate = d.date
                        Sel.devoirId = d.id
                        Sel.devoirMatiere = d.matiere
                        open()
                    }
                }
            }
        }
    }
}

@Composable
fun DevoirScreen(s: Student) {
    val date = Sel.devoirDate
    val id = Sel.devoirId
    val data = rememberLoad(date, id) {
        val mats = (Ed.devoirsDuJour(s, date).optJSONArray("matieres") ?: JSONArray()).objects()
        mats.firstOrNull { it.optJSONObject("aFaire")?.optInt("idDevoir") == id }
            ?: mats.firstOrNull { it.optJSONObject("aFaire") != null && it.str("matiere") == Sel.devoirMatiere }
    }
    var override by remember { mutableStateOf<Boolean?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Page {
        item { Title(Sel.devoirMatiere) }
        item { Info("Pour " + fmtDay(parseDay(date)).lowercase()) }
        loadState(data) { m ->
            val af = m?.optJSONObject("aFaire")
            if (af == null) {
                item { Info("Détail introuvable.") }
            } else {
                val fait = override ?: af.optBoolean("effectue")
                val texte = decodeHtml(af.str("contenu")).ifEmpty { "(pas de texte)" }
                if (m?.optBoolean("interrogation") == true) item { Text("CONTRÔLE", color = Bad, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                item { Text(texte, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) }
                if (af.str("donneLe").isNotEmpty()) item { Info("Donné le " + fmtDayShort(af.str("donneLe"))) }
                if (err != null) item { Info(err ?: "", Bad) }
                item {
                    MenuChip(if (fait) "Fait ✓" else "Marquer comme fait", secondary = fait) {
                        val next = !fait
                        override = next
                        err = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { Ed.setDevoirFait(s, id, next) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                override = !next
                                err = e.message ?: "Erreur"
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- Notes ----------

@Composable
fun NotesScreen(s: Student) {
    val data = rememberLoad(s.id) { buildNotes(Ed.notes(s)) }
    Page {
        item { Title("Notes") }
        loadState(data) { v ->
            if (v.periode.isNotEmpty()) item { Info(v.periode) }
            item {
                Card(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                    Text("Moyenne générale", fontSize = 12.sp, color = Sub)
                    Text(fmtNum(v.generale), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = gradeColor(v.generale))
                }
            }
            if (v.last.isNotEmpty()) item { Text("Dernières notes", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
            items(v.last.size) { i ->
                val n = v.last[i]
                Card(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(n.matiere, fontSize = 12.sp, color = Sub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(fmtDayShort(n.date), fontSize = 11.sp, color = Sub)
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(n.valeur, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = gradeColor(n.sur20))
                        if (n.sur.isNotEmpty()) Text(" /${n.sur}", fontSize = 12.sp, color = Sub)
                    }
                    if (n.devoir.isNotEmpty()) Text(n.devoir, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (v.subjects.isNotEmpty()) item { Text("Matières", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
            items(v.subjects.size) { i ->
                val m = v.subjects[i]
                Card(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(subjectColor(m.code), CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(m.nom, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(6.dp))
                        Text(fmtNum(m.moyenne), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = gradeColor(m.moyenne))
                    }
                    if (m.classe != null) Text("Classe : ${fmtNum(m.classe)}", fontSize = 11.sp, color = Sub)
                }
            }
            if (v.last.isEmpty() && v.subjects.isEmpty()) item { Info("Aucune note pour l'instant") }
        }
    }
}

// ---------- Messages ----------

fun personName(p: JSONObject?): String {
    if (p == null) return ""
    val name = p.str("name").ifEmpty { listOf(p.str("civilite"), p.str("prenom"), p.str("nom")).filter { it.isNotBlank() }.joinToString(" ") }
    return name.trim()
}

@Composable
fun MessagesScreen(s: Student, open: () -> Unit) {
    val data = rememberLoad(s.id) { Ed.messages(s) }
    Page {
        item { Title("Messages") }
        loadState(data) { list ->
            if (list.isEmpty()) item { Info("Aucun message") }
            val unread = list.count { !it.optBoolean("read") }
            if (unread > 0) item { Info("$unread non lu" + if (unread > 1) "s" else "") }
            items(list.size) { i ->
                val m = list[i]
                val from = personName(m.optJSONObject("from"))
                val subject = m.str("subject").ifEmpty { "(sans objet)" }
                MenuChip(
                    label = subject,
                    sub = listOf(from, fmtDayShort(m.str("date"))).filter { it.isNotBlank() }.joinToString(" · "),
                    secondary = true,
                    dot = if (m.optBoolean("read")) null else Accent,
                ) {
                    Sel.messageId = m.optInt("id")
                    Sel.messageSubject = subject
                    Sel.messageFrom = from
                    open()
                }
            }
        }
    }
}

@Composable
fun MessageScreen(s: Student) {
    val id = Sel.messageId
    val data = rememberLoad(id) { decodeHtml(Ed.message(s, id).str("content")) }
    Page {
        item { Title(Sel.messageSubject) }
        if (Sel.messageFrom.isNotEmpty()) item { Info(Sel.messageFrom) }
        loadState(data) { text ->
            item { Text(text.ifEmpty { "(message vide)" }, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) }
        }
    }
}

// ---------- Vie scolaire ----------

@Composable
fun VieScreen(s: Student) {
    val data = rememberLoad(s.id) { Ed.vieScolaire(s) }
    Page {
        item { Title("Vie scolaire") }
        loadState(data) { d ->
            val abs = (d.optJSONArray("absencesRetards") ?: JSONArray()).objects()
            val sanc = (d.optJSONArray("sanctionsEncouragements") ?: JSONArray()).objects()
            val nAbs = abs.count { it.str("typeElement") == "Absence" }
            val nRet = abs.count { it.str("typeElement") == "Retard" }
            item { Info("$nAbs absence" + (if (nAbs > 1) "s" else "") + " · $nRet retard" + (if (nRet > 1) "s" else "")) }
            val all = abs + sanc
            if (all.isEmpty()) item { Info("Rien à signaler") }
            items(all.size) { i ->
                val e = all[i]
                val type = e.str("typeElement")
                Card(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                    Text(type.ifEmpty { "Événement" }, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (type == "Absence" || type == "Retard") Warn else Bad)
                    Text(e.str("displayDate").ifEmpty { e.str("libelle") }, fontSize = 13.sp)
                    if (e.str("displayDate").isNotEmpty() && e.str("libelle").isNotEmpty()) Text(e.str("libelle"), fontSize = 12.sp, color = Sub)
                    if (e.str("motif").isNotEmpty()) Text("Motif : " + e.str("motif"), fontSize = 12.sp, color = Sub)
                    if ((type == "Absence" || type == "Retard") && e.has("justifie")) {
                        val j = e.optBoolean("justifie")
                        Text(if (j) "JUSTIFIÉ" else "NON JUSTIFIÉ", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (j) Good else Sub)
                    }
                }
            }
        }
    }
}
