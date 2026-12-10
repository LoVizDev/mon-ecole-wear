package com.robin.monecole.wear

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit

class EdError(message: String, val code: Int) : Exception(message)

class LoginResult(val ok: Boolean, val need2fa: Boolean = false, val token2fa: String? = null)

class Question(val question: String, val propositions: List<Pair<String, String>>) // (brut, lisible)

class Student(
    val id: Int,
    val prenom: String,
    val classe: String,
    val accountId: Int,
    val typeCompte: String,
    val msgBase: String,
    val annee: String,
)

/** Client École Directe (API non officielle de api.ecoledirecte.com), repris de l'appli téléphone. */
object Ed {
    private const val API = "https://api.ecoledirecte.com"
    private const val VERSION = "8.0.0"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; SM-S916B) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile EDMOBILE v$VERSION"
    private const val KEY = "ed_creds_v1"

    private var prefs: SharedPreferences? = null
    private var creds: JSONObject? = null // { identifiant, motdepasse, uuid, cn, cv }
    private var token: String? = null
    private var accounts: JSONArray = JSONArray()

    private val cookieStore = HashMap<String, Cookie>()
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                synchronized(cookieStore) { for (c in cookies) cookieStore[c.name] = c }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> =
                synchronized(cookieStore) { cookieStore.values.filter { it.matches(url) } }
        })
        .build()

    fun init(context: Context) {
        if (prefs != null) return
        prefs = try {
            EncryptedSharedPreferences.create(
                "ed_secure",
                MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
                context.applicationContext,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (e: Exception) {
            null // sans stockage chiffré, on ne garde rien : il faudra se reconnecter
        }
        creds = try {
            prefs?.getString(KEY, null)?.let { JSONObject(it) }
        } catch (e: Exception) {
            null
        }
    }

    fun hasCreds(): Boolean = creds != null
    fun savedId(): String = creds?.str("identifiant") ?: ""

    private fun saveCreds() {
        val c = creds ?: return
        prefs?.edit()?.putString(KEY, c.toString())?.apply()
    }

    fun logout() {
        creds = null
        token = null
        accounts = JSONArray()
        synchronized(cookieStore) { cookieStore.clear() }
        prefs?.edit()?.remove(KEY)?.apply()
    }

    private fun call(path: String, body: JSONObject, extra: Map<String, String> = emptyMap()): Pair<JSONObject, Headers> {
        val url = API + path + (if (path.contains("?")) "&" else "?") + "v=" + VERSION
        val form = "data=" + URLEncoder.encode(body.toString(), "UTF-8")
        val rb = Request.Builder()
            .url(url)
            .post(form.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
        token?.let { rb.header("X-Token", it) }
        for ((k, v) in extra) rb.header(k, v)
        val res = try {
            client.newCall(rb.build()).execute()
        } catch (e: Exception) {
            throw EdError("Pas de connexion à École Directe. Vérifie le réseau.", -1)
        }
        return res.use { r ->
            val text = try {
                r.body?.string() ?: ""
            } catch (e: Exception) {
                throw EdError("Pas de connexion à École Directe. Vérifie le réseau.", -1)
            }
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw EdError("Réponse illisible d'École Directe (HTTP ${r.code}).", r.code)
            }
            val newToken = json.str("token").ifEmpty { r.header("x-token") ?: "" }
            if (newToken.isNotEmpty() && json.optInt("code") == 200) token = newToken
            json to r.headers
        }
    }

    // ---------- Connexion ----------

    private fun loginBody(c: JSONObject): JSONObject {
        val cn = c.str("cn")
        val cv = c.str("cv")
        val fa = JSONArray()
        val body = JSONObject()
            .put("identifiant", c.str("identifiant"))
            .put("motdepasse", c.str("motdepasse"))
            .put("isReLogin", false)
            .put("uuid", c.str("uuid"))
            .put("sesouvenirdemoi", true)
        if (cn.isNotEmpty() && cv.isNotEmpty()) {
            fa.put(JSONObject().put("cn", cn).put("cv", cv))
            body.put("cn", cn).put("cv", cv)
        }
        body.put("fa", fa)
        return body
    }

    private fun getGtk(): String? = try {
        val req = Request.Builder().url("$API/v3/login.awp?gtk=1&v=$VERSION").header("User-Agent", UA).build()
        client.newCall(req).execute().use { r ->
            r.headers("Set-Cookie").firstNotNullOfOrNull { Regex("GTK=([^;,\\s]+)").find(it)?.groupValues?.get(1) }
        }
    } catch (e: Exception) {
        null
    }

    @Synchronized
    private fun doLogin(): LoginResult {
        val c = creds ?: throw EdError("Reconnecte-toi.", 401)
        token = null
        val gtk = getGtk()
        val (json, headers) = call("/v3/login.awp", loginBody(c), if (gtk != null) mapOf("X-Gtk" to gtk) else emptyMap())
        val code = json.optInt("code")
        if (code == 200) {
            token = json.str("token").ifEmpty { headers["x-token"] ?: "" }
            accounts = json.optJSONObject("data")?.optJSONArray("accounts") ?: JSONArray()
            return LoginResult(ok = true)
        }
        if (code == 250) {
            val t = headers["2fa-token"] ?: headers["x-token"] ?: json.str("token")
            return LoginResult(ok = false, need2fa = true, token2fa = t)
        }
        if (code == 505) throw EdError("Identifiant ou mot de passe incorrect.", 505)
        throw EdError(json.str("message").ifEmpty { "Connexion refusée (code $code)." }, code)
    }

    fun login(identifiant: String, motdepasse: String): LoginResult {
        val old = creds
        val same = old != null && old.str("identifiant") == identifiant
        val c = JSONObject()
            .put("identifiant", identifiant)
            .put("motdepasse", motdepasse)
            .put("uuid", if (same) old!!.str("uuid") else UUID.randomUUID().toString())
        if (same) {
            c.put("cn", old!!.str("cn")).put("cv", old.str("cv"))
        }
        creds = c
        val r = doLogin()
        if (r.ok) saveCreds()
        return r
    }

    /** Reconnexion silencieuse au démarrage. */
    fun resume(): LoginResult = doLogin()

    private fun headers2fa(t: String) = mapOf("2fa-token" to t, "X-Token" to t)

    fun get2faQuestion(token2fa: String): Question {
        val (json, _) = call("/v3/connexion/doubleauth.awp?verbe=get", JSONObject(), headers2fa(token2fa))
        if (json.optInt("code") != 200) {
            throw EdError(json.str("message").ifEmpty { "Impossible de charger la question de sécurité." }, json.optInt("code"))
        }
        val data = json.optJSONObject("data") ?: JSONObject()
        val props = data.optJSONArray("propositions") ?: JSONArray()
        return Question(
            b64Decode(data.str("question")),
            (0 until props.length()).map { props.optString(it) }.map { it to b64Decode(it) },
        )
    }

    fun answer2fa(rawChoice: String, token2fa: String): LoginResult {
        val (json, _) = call("/v3/connexion/doubleauth.awp?verbe=post", JSONObject().put("choix", rawChoice), headers2fa(token2fa))
        if (json.optInt("code") != 200) {
            throw EdError(json.str("message").ifEmpty { "Mauvaise réponse à la question de sécurité." }, json.optInt("code"))
        }
        val data = json.optJSONObject("data") ?: JSONObject()
        creds?.put("cn", data.str("cn"))?.put("cv", data.str("cv"))
        val r = doLogin()
        if (r.ok) saveCreds()
        return r
    }

    private fun authed(path: String, body: JSONObject = JSONObject()): JSONObject {
        var json = call(path, body).first
        val code = json.optInt("code")
        if ((code == 520 || code == 525) && creds != null) {
            if (!doLogin().ok) throw EdError("La session a expiré. Reconnecte-toi.", 401)
            json = call(path, body).first
        }
        if (json.optInt("code") != 200) {
            throw EdError(json.str("message").ifEmpty { "Erreur École Directe (code ${json.optInt("code")})." }, json.optInt("code"))
        }
        return json
    }

    private fun dataObj(json: JSONObject): JSONObject = json.optJSONObject("data") ?: JSONObject()

    // ---------- Élève ----------

    fun student(): Student? {
        if (accounts.length() == 0) return null
        var acc = accounts.optJSONObject(0) ?: return null
        for (i in 0 until accounts.length()) {
            val a = accounts.optJSONObject(i) ?: continue
            if (a.optBoolean("main")) {
                acc = a
                break
            }
        }
        val type = acc.str("typeCompte")
        val annee = acc.str("anneeScolaireCourante")
        val accId = acc.optInt("id")
        val profile = acc.optJSONObject("profile") ?: JSONObject()
        if (type == "E") {
            return Student(
                accId, acc.str("prenom"), profile.optJSONObject("classe")?.str("libelle") ?: "",
                accId, type, "eleves/$accId", annee,
            )
        }
        val e = profile.optJSONArray("eleves")?.optJSONObject(0) ?: return null
        return Student(
            e.optInt("id"), e.str("prenom"), e.optJSONObject("classe")?.str("libelle") ?: "",
            accId, type, "familles/$accId", annee,
        )
    }

    // ---------- Données ----------

    fun notes(s: Student): JSONObject =
        dataObj(authed("/v3/eleves/${s.id}/notes.awp?verbe=get", JSONObject().put("anneeScolaire", "")))

    fun devoirsAVenir(s: Student): JSONObject = dataObj(authed("/v3/Eleves/${s.id}/cahierdetexte.awp?verbe=get"))

    fun devoirsDuJour(s: Student, date: String): JSONObject =
        dataObj(authed("/v3/Eleves/${s.id}/cahierdetexte/$date.awp?verbe=get"))

    fun setDevoirFait(s: Student, id: Int, fait: Boolean) {
        val oui = JSONArray()
        val non = JSONArray()
        if (fait) oui.put(id) else non.put(id)
        authed(
            "/v3/Eleves/${s.id}/cahierdetexte.awp?verbe=put",
            JSONObject().put("idDevoirsEffectues", oui).put("idDevoirsNonEffectues", non),
        )
    }

    fun edt(s: Student, day: LocalDate): List<JSONObject> {
        val json = authed(
            "/v3/E/${s.id}/emploidutemps.awp?verbe=get",
            JSONObject().put("dateDebut", day.toString()).put("dateFin", day.toString()).put("avecTrous", false),
        )
        return (json.optJSONArray("data") ?: JSONArray()).objects()
            .filter { it.str("start_date").startsWith(day.toString()) }
            .sortedBy { it.str("start_date") }
    }

    fun vieScolaire(s: Student): JSONObject = dataObj(authed("/v3/eleves/${s.id}/viescolaire.awp?verbe=get"))

    fun messages(s: Student): List<JSONObject> {
        val data = dataObj(
            authed(
                "/v3/${s.msgBase}/messages.awp?force=false&typeRecuperation=received&idClasseur=0&orderBy=date&order=desc&query=&onlyRead=&page=0&itemsPerPage=40&getAll=0&verbe=get",
                JSONObject().put("anneeMessages", s.annee),
            ),
        )
        return (data.optJSONObject("messages")?.optJSONArray("received") ?: JSONArray()).objects()
    }

    fun message(s: Student, id: Int): JSONObject =
        dataObj(authed("/v3/${s.msgBase}/messages/$id.awp?verbe=get&mode=destinataire", JSONObject().put("anneeMessages", s.annee)))
}
