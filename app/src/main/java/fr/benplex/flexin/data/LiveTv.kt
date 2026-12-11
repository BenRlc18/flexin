package fr.benplex.flexin.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

/** Un serveur TV visible pour le compte, avec son code utilisateur (masqué) s'il en a un. */
@Serializable
data class LiveServeur(
    val id: String,
    val nom: String = "",
    val code: String? = null,
    /** Vrai si le compte doit entrer son propre mot de passe (pas de mot de passe commun réglé par les admins). */
    val motDePasse: Boolean = false,
)

@Serializable
data class LiveEtat(
    val visible: Boolean = false,
    val admin: Boolean = false,
    /** Un code enregistré (masqué) sur au moins un serveur, sinon null. */
    val code: String? = null,
    val serveurs: List<LiveServeur> = emptyList(),
)

@Serializable
data class LiveErreur(val nom: String = "", val message: String = "")

@Serializable
data class LiveCategorie(val id: String, val name: String)

@Serializable
data class Chaine(val id: Int, val num: Int? = null, val name: String = "", val logo: String? = null, val cat: String? = null, val src: Int? = null)

/** Serveur TV d'où viennent des chaînes (numéro et nom). */
@Serializable
data class LiveSource(val num: Int, val nom: String = "")

@Serializable
data class Chaines(
    val categories: List<LiveCategorie> = emptyList(),
    val chaines: List<Chaine> = emptyList(),
    /** Serveurs dont les chaînes sont dans la liste : avec plusieurs, on peut n'en regarder qu'un. */
    val serveurs: List<LiveSource> = emptyList(),
    /** Dernière mise à jour des infos par le NAS (toutes les 24 h, ou à la demande), en millisecondes. */
    val maj: Long? = null,
    /** Serveurs qui n'ont pas répondu (les chaînes des autres restent affichées). */
    val erreurs: List<LiveErreur> = emptyList(),
    /** Catégorie « Français » de « Tous les serveurs » : chaînes gratuites réunies, dans l'ordre d'une box (TNT d'abord). */
    val francais: List<Int> = emptyList(),
)

/** Une émission du guide ; [debut] et [fin] en millisecondes. */
@Serializable
data class Programme(val titre: String = "", val desc: String = "", val debut: Long = 0, val fin: Long = 0) {
    val enCours get() = System.currentTimeMillis() in debut until fin
    val avancement get() = ((System.currentTimeMillis() - debut).toFloat() / (fin - debut).coerceAtLeast(1)).coerceIn(0f, 1f)
}

fun List<Programme>?.maintenant() = this?.firstOrNull { it.enCours }
fun List<Programme>?.ensuite() = this?.firstOrNull { it.debut >= System.currentTimeMillis() }

/** Réglages d'un serveur TV, vus par les admins (l'adresse et les mots de passe restent sur le NAS). */
@Serializable
data class ServeurAdmin(
    val id: String,
    val nom: String = "",
    val type: String = "xtream",
    val reseau: String = "maison",
    val ouvert: Boolean = false,
    val direct: Boolean = false,
    val comptes: List<CompteTv> = emptyList(),
) {
    val reseauNom get() = when (reseau) { "maison" -> "Livebox"; "vpn" -> "AirVPN"; "mullvad" -> "Mullvad"; else -> reseau }
}

@Serializable
data class CompteTv(val name: String = "")

@Serializable
private data class AdminTv(val serveurs: List<ServeurAdmin> = emptyList())

/** Résultat d'un test de connexion ([etat] : ok, bloque ou erreur). */
@Serializable
data class TestTv(val etat: String = "", val message: String = "")

@Serializable
private data class ReglageBody(val id: String, val ouvert: Boolean? = null, val direct: Boolean? = null)

@Serializable
private data class TestBody(val serveur: String)

@Serializable
private data class CodeBody(val code: String, val serveur: String? = null, val password: String? = null)

@Serializable
private data class LectureBody(val id: Int, val direct: Boolean)

@Serializable
private data class Lecture(val url: String, val direct: Boolean = false, val headers: Map<String, String> = emptyMap())

/** Flux à lire : relayé par le NAS, ou en direct (adresse réelle et en-têtes à envoyer) si la source le permet. */
data class Flux(val url: String, val headers: Map<String, String> = emptyMap())

/**
 * TV en direct : passe par le service Flexin du NAS (/api/tv), qui garde l'adresse du serveur Xtream
 * et son mot de passe. L'appli n'envoie que le jeton Jellyfin du compte ; l'utilisateur n'entre que son code.
 */
object LiveTv {
    private val base get() = BuildConfig.REGISTER_URL.substringBeforeLast("/") + "/tv"
    private val origin get() = BuildConfig.REGISTER_URL.substringBefore("/api/")
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val jsonType = "application/json".toMediaType()

    /** État de la rubrique (null = pas encore demandé ou indisponible) : l'onglet n'apparaît que si visible. */
    var etat by mutableStateOf<LiveEtat?>(null)
        private set

    /** Liste gardée le temps de l'appli ouverte, et guide par chaîne (rafraîchi toutes les 5 min). */
    var chaines: Chaines? = null
        private set
    private val guide = mutableMapOf<Int, Pair<Long, List<Programme>>>()

    /** Catégorie ouverte et dernière chaîne regardée, retrouvées en revenant du lecteur. */
    var categorie: String? = null
    var derniere: Int? = null

    /** Chaînes de la catégorie ouverte, dans l'ordre : haut/bas dans le lecteur passe de l'une à l'autre. */
    var zapping: List<Chaine> = emptyList()

    private suspend fun call(method: String, path: String, body: String? = null): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(base + path)
            .header("Authorization", Flexin.api.authHeader)
            .header("Accept", "application/json")
            .method(method, body?.toRequestBody(jsonType) ?: if (method == "POST") "".toRequestBody(jsonType) else null)
            .build()
        val r = try {
            http.newCall(req).execute()
        } catch (e: IOException) {
            throw IOException("Le service TV ne répond pas. Réessaie plus tard.")
        }
        r.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                val msg = runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                throw IOException(msg ?: "Erreur ${it.code}")
            }
            text
        }
    }

    /** Les Paramètres demandent à ouvrir « Mes codes » en arrivant sur la TV en direct. */
    var ouvrirCodes = false

    /** Serveurs TV et leurs réglages (administrateurs seulement : le NAS refuse les autres). */
    suspend fun adminServeurs(): List<ServeurAdmin> = json.decodeFromString<AdminTv>(call("GET", "/admin")).serveurs

    suspend fun adminTest(id: String): TestTv = json.decodeFromString(call("POST", "/admin/test", json.encodeToString(TestBody.serializer(), TestBody(id))))

    /** « Visible pour tous » et/ou « lecture directe » d'un serveur. */
    suspend fun adminReglage(id: String, ouvert: Boolean? = null, direct: Boolean? = null) {
        call("POST", "/admin", json.encodeToString(ReglageBody.serializer(), ReglageBody(id, ouvert, direct)))
        chaines = null
        guide.clear()
    }

    /** Demande au NAS si la rubrique existe pour ce compte (seulement sur le serveur benplex). */
    suspend fun refresh() {
        val s = Flexin.api.session
        if (!s.isLoggedIn || !s.isDefaultServer) { etat = null; return }
        etat = runCatching { json.decodeFromString<LiveEtat>(call("GET", "/etat")) }.getOrNull()
    }

    /** Enregistre le code utilisateur du compte sur un serveur TV (vérifié par le NAS auprès du serveur). */
    suspend fun saveCode(code: String, serveur: String?, password: String? = null) {
        call("POST", "/code", json.encodeToString(CodeBody.serializer(), CodeBody(code, serveur, password)))
        chaines = null
        guide.clear()
        refresh()
    }

    suspend fun forgetCode(serveur: String?) {
        call("DELETE", "/code" + (serveur?.let { "?serveur=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: ""))
        chaines = null
        guide.clear()
        refresh()
    }

    suspend fun loadChaines(): Chaines =
        chaines ?: json.decodeFromString<Chaines>(call("GET", "/chaines"))
            .let { c -> c.copy(chaines = c.chaines.map { ch -> ch.copy(logo = ch.logo?.let { origin + it }) }) }
            .also { chaines = it }

    /** Demande au NAS de remettre à jour la liste et le guide tout de suite (au plus une fois toutes les 10 min). */
    suspend fun updateNow(): Chaines {
        call("POST", "/actualiser")
        chaines = null
        guide.clear()
        return loadChaines()
    }

    /** Après un nouveau code : la liste fusionnée sera relue (sans forcer la mise à jour côté serveur). */
    fun updateNowSafe() { chaines = null; guide.clear() }

    fun guideOf(id: Int): List<Programme>? = guide[id]?.second

    /** Charge le guide des chaînes qui n'en ont pas, ou dont le guide a plus de 5 minutes. */
    suspend fun loadGuide(ids: List<Int>) {
        val now = System.currentTimeMillis()
        val manque = ids.filter { id -> guide[id]?.let { now - it.first > 300_000 } ?: true }
        manque.chunked(60).forEach { part ->
            val m = json.decodeFromString<Map<String, List<Programme>>>(call("GET", "/guide?ids=${part.joinToString(",")}"))
            m.forEach { (id, l) -> id.toIntOrNull()?.let { guide[it] = now to l } }
        }
    }

    /**
     * Flux HLS de la chaîne : relayé par le NAS (valable 24 h), ou lu par la connexion de l'appareil quand l'admin a
     * activé la lecture directe pour cette source.
     */
    suspend fun stream(id: Int): Flux {
        val l = json.decodeFromString<Lecture>(call("POST", "/lecture", json.encodeToString(LectureBody.serializer(), LectureBody(id, direct = true))))
        if (l.direct && l.url.startsWith("http")) return Flux(l.url, l.headers)
        // Téléphone : jamais de relais par le NAS, la chaîne doit être lue par la connexion (l'IP) de l'appareil
        if (appareilSeulement) throw IOException("Cette chaîne passe par le serveur : indisponible sur téléphone.")
        return Flux(origin + l.url)
    }

    /** Vrai sur téléphone : seules les sources en lecture directe (IP de l'appareil) peuvent être regardées. */
    var appareilSeulement = false

    /** Cette chaîne est-elle lue par la connexion de l'appareil (lecture directe activée pour sa source) ? */
    suspend fun lectureParAppareil(id: Int): Boolean = runCatching {
        val l = json.decodeFromString<Lecture>(call("POST", "/lecture", json.encodeToString(LectureBody.serializer(), LectureBody(id, direct = true))))
        l.direct && l.url.startsWith("http")
    }.getOrDefault(false)

    fun reset() { etat = null; chaines = null; guide.clear(); zapping = emptyList(); categorie = null; derniere = null }
}
