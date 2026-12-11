package fr.benplex.flexin.data

import fr.benplex.flexin.BuildConfig
import fr.benplex.flexin.Flexin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable data class AdStats(
    val comptes: Int = 0, val admins: Int = 0, val suspendus: Int = 0, val lectures: Int = 0, val transcodages: Int = 0,
    val en4k: Int = 0, val appareils: Int = 0, val actifsAuj: Int = 0, val profils: Int = 0, val alertes: Int = 0, val demandes: Int = 0, val plantages: Int = 0,
)
@Serializable data class AdLecture(
    val session: String, val qui: String = "", val appareil: String? = null, val titre: String = "", val item: String = "",
    val pct: Int = 0, val pause: Boolean = false, val mode: String? = null, val qualite: String? = null,
    val reseau: String? = null, val pilotable: Boolean = false,
)
@Serializable data class AdInvitation(val par: String? = null, val code: String? = null, val note: String? = null)
@Serializable data class AdAlerte(val niveau: String, val texte: String)
/** Accès à la TV en direct d'un compte : sur le site, dans l'appli TV (les admins ont toujours tout). */
@Serializable data class AdTv(val web: Boolean = false, val app: Boolean = true)
@Serializable data class AdCompte(
    val id: String, val nom: String, val admin: Boolean = false, val statut: String = "hors_ligne", val profils: Int = 1,
    val appareils: Int = 0, val derniere: String? = null, val invitation: AdInvitation? = null, val alerte: AdAlerte? = null, val note: String? = null,
    val tv: AdTv = AdTv(),
)
@Serializable data class AdVue(val stats: AdStats = AdStats(), val lectures: List<AdLecture> = emptyList(), val comptes: List<AdCompte> = emptyList())
@Serializable data class AdProfil(val id: String, val nom: String, val principal: Boolean = false, val enfant: Boolean = false)
@Serializable data class AdAppareil(
    val id: String, val nom: String? = null, val app: String? = null, val profil: String? = null, val derniere: String? = null,
    val tv: Boolean = false, val reseau: String? = null, val enLecture: Boolean = false,
)
@Serializable data class AdDetail(
    val id: String, val nom: String, val admin: Boolean = false, val suspendu: Boolean = false, val creeLe: String? = null,
    val invitation: AdInvitation? = null, val profils: List<AdProfil> = emptyList(), val appareils: List<AdAppareil> = emptyList(),
    val alerte: AdAlerte? = null, val note: String? = null, val tv: AdTv = AdTv(),
)
@Serializable data class AdCode(val code: String, val note: String = "", val expire: Long = 0, val etat: String = "", val comptes: List<String> = emptyList())
@Serializable data class AdDemande(
    val id: Int, val type: String = "movie", val titre: String = "", val annee: String? = null, val affiche: String? = null,
    val resume: String? = null, val qui: String = "", val saisons: Int? = null, val le: String? = null,
)
@Serializable data class AdPlantage(
    val date: String = "", val qui: String = "", val appareil: String = "", val version: String = "", val android: String = "",
    val ecran: String = "", val trace: String = "", val n: Int = 1,
)
@Serializable data class AdJournal(val date: String = "", val texte: String = "", val source: String = "")

/**
 * Dashboard des admins (service du NAS, /api/admin) : seulement les admins, et leurs profils adultes.
 * Le serveur vérifie lui-même : l'entrée du menu n'est qu'un raccourci.
 */
object Admin {
    private val ADMINS = setOf<String>() // identifiants Jellyfin des admins (voir ADMINS côté serveur)
    private val base get() = BuildConfig.REGISTER_URL.substringBeforeLast("/") + "/admin"
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    val visible: Boolean get() {
        val s = Flexin.api.session
        return s.isDefaultServer && !s.enfant && (s.compteId ?: s.userId) in ADMINS
    }

    private suspend fun call(method: String, path: String, body: String? = null): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(base + path)
            .header("Authorization", Flexin.api.authHeader)
            .header("Accept", "application/json")
            .method(method, body?.toRequestBody("application/json".toMediaType()) ?: if (method == "POST") "{}".toRequestBody("application/json".toMediaType()) else null)
            .build()
        val r = try { http.newCall(req).execute() } catch (e: IOException) { throw IOException("Le serveur ne répond pas.") }
        r.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                val msg = runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                throw IOException(msg ?: "Erreur ${it.code}")
            }
            text
        }
    }
    private fun str(v: String) = json.encodeToString(kotlinx.serialization.serializer<String>(), v)

    suspend fun vue(): AdVue = json.decodeFromString(call("GET", ""))
    suspend fun detail(id: String): AdDetail = json.decodeFromString(call("GET", "/compte/$id"))
    suspend fun suspendre(id: String, actif: Boolean) { call("POST", "/compte/$id/suspendre", """{"actif":$actif}""") }
    suspend fun deconnecter(id: String, appareil: String? = null): Int =
        json.parseToJsonElement(call("POST", "/compte/$id/deconnecter", appareil?.let { """{"appareil":${str(it)}}""" } ?: "{}"))
            .jsonObject["n"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
    suspend fun motDePasse(id: String): String =
        json.parseToJsonElement(call("POST", "/compte/$id/motdepasse")).jsonObject["motDePasse"]?.jsonPrimitive?.content.orEmpty()
    suspend fun noter(id: String, note: String) { call("POST", "/compte/$id/note", """{"note":${str(note)}}""") }
    /** TV en direct : accès de ces comptes sur le site ([web]) et/ou dans l'appli TV ([app]) ; null = inchangé. */
    suspend fun tvAcces(ids: List<String>, web: Boolean? = null, app: Boolean? = null) {
        val champs = listOfNotNull(web?.let { "\"web\":$it" }, app?.let { "\"app\":$it" }).joinToString(",")
        call("POST", "/tv-acces", """{"comptes":[${ids.joinToString(",") { "{\"id\":${str(it)},$champs}" }}]}""")
    }
    suspend fun supprimer(id: String) { call("DELETE", "/compte/$id") }
    suspend fun arreter(session: String) { call("POST", "/session/$session/arret") }
    suspend fun message(session: String, texte: String) { call("POST", "/session/$session/message", """{"texte":${str(texte)}}""") }
    suspend fun nouveauCode(): String =
        json.parseToJsonElement(call("POST", "/codes", """{"jours":30}""")).jsonObject["code"]?.jsonPrimitive?.content.orEmpty()
    suspend fun codes(): List<AdCode> = json.decodeFromString<CodesR>(call("GET", "/codes")).codes
    suspend fun journal(): List<AdJournal> = json.decodeFromString<JournalR>(call("GET", "/journal")).items

    suspend fun plantages(): List<AdPlantage> = json.decodeFromString<PlantagesR>(call("GET", "/plantages")).items
    suspend fun viderPlantages() { call("DELETE", "/plantages") }
    @Serializable private data class PlantagesR(val items: List<AdPlantage> = emptyList())

    suspend fun demandes(): List<AdDemande> = json.decodeFromString<DemandesR>(call("GET", "/demandes")).demandes
    suspend fun valider(id: Int, accepter: Boolean) { call("POST", "/demandes/$id", "{\"accepter\":$accepter}") }
    @Serializable private data class DemandesR(val demandes: List<AdDemande> = emptyList())
    @Serializable private data class CodesR(val codes: List<AdCode> = emptyList())
    @Serializable private data class JournalR(val items: List<AdJournal> = emptyList())

    /** « il y a 5 min », « il y a 2 jours »… */
    fun depuis(iso: String?): String {
        if (iso == null) return "jamais"
        // Les 19 premiers caractères en UTC (Jellyfin donne jusqu'à 7 décimales ; java.time n'existe pas avant Android 8)
        val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val t = runCatching { f.parse(iso.take(19))!!.time }.getOrNull() ?: return "?"
        val m = (System.currentTimeMillis() - t) / 60_000
        return when {
            m < 2 -> "maintenant"
            m < 60 -> "il y a $m min"
            m < 1440 -> "il y a ${m / 60} h"
            m < 43200 -> "il y a ${m / 1440} j"
            else -> java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.FRANCE).format(java.util.Date(t))
        }
    }
}
