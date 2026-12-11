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

/** Titre trouvé par Seerr, absent ou en cours d'ajout dans la bibliothèque. [statut] : demandable, demande, en_cours, partiel, disponible. */
@Serializable
data class Absent(
    val tmdb: Int, val type: String, val titre: String, val annee: String? = null,
    val affiche: String? = null, val fond: String? = null, val resume: String? = null, val note: Double? = null,
    val statut: String = "demandable",
) {
    val serie get() = type == "tv"
    val libelleStatut get() = when (statut) {
        "demande" -> "Demandé"; "en_cours" -> "En cours d'ajout"; "partiel" -> "En partie dispo"
        else -> if (serie) "Série" else "Film"
    }
}

/**
 * Demandes de films et séries (Seerr, par le service du NAS qui garde sa clé) : la recherche propose les titres
 * absents de la bibliothèque. Pas pour les profils enfants ni hors du serveur benplex.
 */
object Demandes {
    @Serializable private data class Recherche(val resultats: List<Absent> = emptyList())
    @Serializable private data class Reponse(val statut: String = "demande", val deja: Boolean = false)
    @Serializable private data class Corps(val tmdb: Int, val type: String)

    private val base get() = BuildConfig.REGISTER_URL.substringBeforeLast("/") + "/demandes"
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    val disponibles get() = Flexin.api.session.isDefaultServer && !Flexin.api.session.enfant

    private suspend fun call(method: String, path: String, body: String? = null): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(base + path)
            .header("Authorization", Flexin.api.authHeader)
            .header("Accept", "application/json")
            .method(method, body?.toRequestBody("application/json".toMediaType()))
            .build()
        val r = try { http.newCall(req).execute() } catch (e: IOException) { throw IOException("Le serveur ne répond pas. Réessaie plus tard.") }
        r.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                val msg = runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                throw IOException(msg ?: "Erreur ${it.code}")
            }
            text
        }
    }

    @Serializable data class Notif(val id: String = "", val texte: String = "", val titre: String = "", val statut: String = "")
    @Serializable private data class NotifsR(val notifs: List<Notif> = emptyList())
    /** Déjà montrées depuis l'ouverture de l'appli. */
    var notifsVues = false

    /** « Ton film est disponible », « demande refusée » : à montrer une fois, puis marquées lues. */
    suspend fun notifs(): List<Notif> = json.decodeFromString<NotifsR>(call("GET", "/notifs")).notifs
    suspend fun lues() { call("POST", "/notifs/lu", "{}") }

    /** Titres de Seerr pour [q] qui ne sont pas (encore) dans la bibliothèque. */
    suspend fun absents(q: String): List<Absent> =
        json.decodeFromString<Recherche>(call("GET", "/recherche?q=" + java.net.URLEncoder.encode(q, "UTF-8"))).resultats
            .filter { it.statut != "disponible" }

    /** Demande [a] (série : toutes les saisons). Renvoie le message à afficher. */
    suspend fun demander(a: Absent): String {
        val r = json.decodeFromString<Reponse>(call("POST", "", json.encodeToString(Corps.serializer(), Corps(a.tmdb, a.type))))
        return if (r.deja) "« ${a.titre} » est déjà demandé : il arrive bientôt."
        else "« ${a.titre} » est demandé ! Il apparaîtra dans Flexin dès qu'il sera ajouté."
    }
}
