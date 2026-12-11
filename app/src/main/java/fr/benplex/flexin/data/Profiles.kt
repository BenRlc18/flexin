package fr.benplex.flexin.data

import fr.benplex.flexin.BuildConfig
import fr.benplex.flexin.Flexin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Avatar : affiche d'un film de la bibliothèque, découpée en rond (zoom et cadrage en %, comme en CSS). */
@Serializable
data class Avatar(val cle: String, val nom: String, val univers: String, val item: String, val z: Int = 150, val x: Int = 50, val y: Int = 20) {
    val image get() = "${BuildConfig.DEFAULT_SERVER}/Items/$item/Images/Primary?maxWidth=500&quality=90"
    val fond get() = "${BuildConfig.DEFAULT_SERVER}/Items/$item/Images/Backdrop/0?maxWidth=${TvCaps.imageWidth}&quality=85"
}

@Serializable
data class Profil(val id: String, val nom: String, val avatar: String? = null, val enfant: Boolean = false, val principal: Boolean = false)

/** Compte principal : [configure] faux tant que son profil n'a pas été créé (premier lancement). */
@Serializable
data class CompteVue(val id: String = "", val configure: Boolean = true)

@Serializable
data class ProfilsVue(val compte: CompteVue = CompteVue(), val profils: List<Profil> = emptyList())

@Serializable
data class ConnexionProfil(val token: String, val userId: String, val nom: String, val enfant: Boolean = false, val avatar: String? = null)

/**
 * Profils du compte (service du NAS) : chaque profil est un utilisateur Jellyfin à part, avec ses reprises, sa liste
 * et ses réglages. Seulement sur le serveur benplex.
 */
object Profiles {
    @Serializable private data class Avatars(val avatars: List<Avatar> = emptyList())
    @Serializable private data class Edition(val nom: String? = null, val avatar: String? = null, val enfant: Boolean? = null)

    private val base get() = BuildConfig.REGISTER_URL.substringBeforeLast("/") + "/profils"
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /** Catalogue des avatars, gardé le temps de l'appli ouverte. */
    var avatars: List<Avatar> = emptyList()
        private set
    fun avatar(cle: String?): Avatar? = avatars.firstOrNull { it.cle == cle }

    val available get() = Flexin.api.session.isDefaultServer

    private suspend fun call(method: String, path: String, body: String? = null): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(base + path)
            .header("Authorization", Flexin.api.authHeader)
            .header("Accept", "application/json")
            .method(method, body?.toRequestBody("application/json".toMediaType()) ?: if (method == "POST") "".toRequestBody(null) else null)
            .build()
        val r = try { http.newCall(req).execute() } catch (e: IOException) { throw IOException("Le service des profils ne répond pas. Réessaie plus tard.") }
        r.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                val msg = runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                throw IOException(msg ?: "Erreur ${it.code}")
            }
            text
        }
    }

    suspend fun loadAvatars(): List<Avatar> {
        if (avatars.isEmpty()) avatars = json.decodeFromString<Avatars>(call("GET", "/avatars")).avatars
        return avatars
    }

    suspend fun vue(): ProfilsVue = json.decodeFromString<ProfilsVue>(call("GET", ""))
    suspend fun list(): List<Profil> = vue().profils

    suspend fun create(nom: String, avatar: String, enfant: Boolean): List<Profil> =
        json.decodeFromString<ProfilsVue>(call("POST", "", json.encodeToString(Edition(nom, avatar, enfant)))).profils

    suspend fun update(id: String, nom: String?, avatar: String?, enfant: Boolean?): List<Profil> =
        json.decodeFromString<ProfilsVue>(call("POST", "/$id", json.encodeToString(Edition(nom, avatar, enfant)))).profils

    suspend fun delete(id: String): List<Profil> = json.decodeFromString<ProfilsVue>(call("DELETE", "/$id")).profils

    /**
     * Passe sur [p] : le compte principal reprend sa propre connexion, un autre profil reçoit son jeton du NAS
     * (demandé avec la connexion du compte principal). L'appli repart ensuite de l'accueil.
     */
    suspend fun switchTo(p: Profil) {
        val s = Flexin.api.session
        if (p.principal) { s.useProfile(null, null, null, false) }
        else {
            // Demandé au nom du compte principal : un profil enfant peut aussi revenir sur un autre profil
            val avant = Triple(s.userId, s.userName, s.token)
            val wasKid = s.enfant
            s.useProfile(null, null, null, false)
            val c = try { json.decodeFromString<ConnexionProfil>(call("POST", "/${p.id}/connexion")) }
            catch (e: Exception) { s.useProfile(avant.first, avant.second, avant.third, wasKid); throw e }
            s.useProfile(c.userId, c.nom, c.token, c.enfant)
        }
        s.avatar = p.avatar
        s.profilChoisi = true
        LiveTv.reset()
    }
}
