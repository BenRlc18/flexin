package fr.benplex.flexin.data

import android.content.Context
import android.os.Build
import fr.benplex.flexin.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

// --- Modèles (seuls les champs utilisés par l'appli) ---

@Serializable
data class UserData(
    @SerialName("PlaybackPositionTicks") val positionTicks: Long = 0,
    @SerialName("PlayedPercentage") val playedPercentage: Double? = null,
    @SerialName("Played") val played: Boolean = false,
    @SerialName("IsFavorite") val isFavorite: Boolean = false,
    @SerialName("UnplayedItemCount") val unplayedCount: Int? = null,
    @SerialName("LastPlayedDate") val lastPlayed: String? = null,
)

@Serializable
data class Item(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: String = "",
    @SerialName("CollectionType") val collectionType: String? = null,
    @SerialName("Overview") val overview: String? = null,
    @SerialName("ProductionYear") val year: Int? = null,
    @SerialName("CommunityRating") val rating: Double? = null,
    @SerialName("CriticRating") val criticRating: Int? = null,
    @SerialName("OfficialRating") val officialRating: String? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("Genres") val genres: List<String> = emptyList(),
    @SerialName("DateCreated") val dateCreated: String? = null,
    @SerialName("PremiereDate") val premiereDate: String? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("BackdropImageTags") val backdropTags: List<String> = emptyList(),
    @SerialName("ParentBackdropItemId") val parentBackdropItemId: String? = null,
    @SerialName("ParentBackdropImageTags") val parentBackdropTags: List<String> = emptyList(),
    @SerialName("ParentLogoItemId") val parentLogoItemId: String? = null,
    @SerialName("ParentThumbItemId") val parentThumbItemId: String? = null,
    @SerialName("SeriesId") val seriesId: String? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryTag: String? = null,
    @SerialName("SeasonId") val seasonId: String? = null,
    @SerialName("ParentIndexNumber") val seasonNumber: Int? = null,
    @SerialName("IndexNumber") val number: Int? = null,
    @SerialName("ChildCount") val childCount: Int? = null,
    @SerialName("UserData") val userData: UserData? = null,
    @SerialName("MediaSources") val mediaSources: List<MediaSource> = emptyList(),
    @SerialName("Path") val path: String? = null,
    @SerialName("People") val people: List<Person> = emptyList(),
    @SerialName("RemoteTrailers") val remoteTrailers: List<RemoteTrailer> = emptyList(),
    @SerialName("ProviderIds") val providerIds: Map<String, String?> = emptyMap(),
    @SerialName("MediaStreams") val streams: List<MediaStream> = emptyList(),
    /** Rang de qualité calculé au chargement des listes (les pistes sont alors retirées : légères en mémoire). */
    val qualite: Int? = null,
) {
    val isEpisode get() = type == "Episode"
    val isSeries get() = type == "Series"
    val minutes get() = runTimeTicks?.let { (it / 600_000_000L).toInt() }
}

/** Bande-annonce externe (lien YouTube le plus souvent). */
@Serializable
data class RemoteTrailer(@SerialName("Url") val url: String? = null)

/** Une personne du générique (acteur, réalisateur…). */
@Serializable
data class Person(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Role") val role: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("PrimaryImageTag") val imageTag: String? = null,
)

/** Version IMAX : repérée au dossier « IMAX » ou à l'édition « {edition-IMAX} » dans le nom du fichier. */
val Item.isImax: Boolean
    get() = listOfNotNull(path, mediaSources.firstOrNull()?.path, mediaSources.firstOrNull()?.name)
        .any { IMAX.containsMatchIn(it) }
private val IMAX = Regex("""(^|[^a-z])imax([^a-z]|$)""", RegexOption.IGNORE_CASE)

/** Qualités d'un fichier, cumulables (masque) : IMAX, 4K, 1080p ; 8 = plus petit, 0 = inconnu (séries : pas de fichier à lire). */
const val Q_IMAX = 1
const val Q_4K = 2
const val Q_1080 = 4
private const val Q_AUTRE = 8

val Item.masqueQualite: Int
    get() {
        qualite?.let { return it }
        val w = (streams + mediaSources.firstOrNull()?.streams.orEmpty()).firstOrNull { it.type == "Video" }?.width
        val res = when { w == null -> 0; w >= 3400 -> Q_4K; w >= 1800 -> Q_1080; else -> Q_AUTRE }
        return res or (if (isImax) Q_IMAX else 0)
    }

/** Rang pour départager deux copies d'un même titre : IMAX, puis 4K, 1080p, plus petit, inconnu. */
val Item.rangQualite: Int
    get() { val m = masqueQualite; return when { m and Q_IMAX != 0 -> 0; m and Q_4K != 0 -> 1; m and Q_1080 != 0 -> 2; m and Q_AUTRE != 0 -> 3; else -> 4 } }

private val POUR_PETITS = setOf("animation", "kids", "children", "enfants", "family", "familial", "famille")
private val PAS_POUR_PETITS = setOf("horror", "horreur", "war", "guerre", "crime", "thriller", "war & politics")

private val OK_TOUT_PUBLIC = setOf("FR-TP", "FR-U", "FR-10", "FR-12", "G", "PG", "TV-G", "TV-Y", "TV-Y7", "TV-PG", "6", "6+", "10", "12", "TP", "U")

/** Titre montrable à tout le monde (guide de démarrage) : classement tous publics à 12 ans, ni horreur, ni guerre, ni crime. */
val Item.toutPublic: Boolean
    get() = officialRating in OK_TOUT_PUBLIC && genres.none { it.lowercase() in PAS_POUR_PETITS }

/** Profil enfant (5-6 ans) : dessins animés et films famille ; ni horreur, guerre, crime, thriller, ni animes (souvent violents). */
val Item.convientAuxPetits: Boolean
    get() {
        val g = genres.map { it.lowercase() }
        if (g.any { it in PAS_POUR_PETITS }) return false
        if (path?.contains("/Anime", ignoreCase = true) == true) return false
        return g.any { it in POUR_PETITS }
    }

/** Une version du fichier (le plus souvent une seule) et ses pistes. */
@Serializable
data class MediaSource(
    @SerialName("Id") val id: String = "",
    @SerialName("Container") val container: String? = null,
    @SerialName("Size") val size: Long? = null,
    @SerialName("Bitrate") val bitrate: Long? = null,
    @SerialName("Path") val path: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("MediaStreams") val streams: List<MediaStream> = emptyList(),
)

@Serializable
data class MediaStream(
    @SerialName("Type") val type: String = "",
    @SerialName("Index") val index: Int = 0,
    @SerialName("Codec") val codec: String? = null,
    @SerialName("Profile") val profile: String? = null,
    @SerialName("Language") val language: String? = null,
    @SerialName("Title") val title: String? = null,
    @SerialName("DisplayTitle") val displayTitle: String? = null,
    @SerialName("Channels") val channels: Int? = null,
    @SerialName("Width") val width: Int? = null,
    @SerialName("Height") val height: Int? = null,
    @SerialName("BitRate") val bitRate: Long? = null,
    @SerialName("BitDepth") val bitDepth: Int? = null,
    @SerialName("VideoRangeType") val videoRangeType: String? = null,
    @SerialName("DvProfile") val dvProfile: Int? = null,
    @SerialName("RealFrameRate") val frameRate: Float? = null,
    @SerialName("IsDefault") val isDefault: Boolean = false,
    @SerialName("IsForced") val isForced: Boolean = false,
    @SerialName("IsExternal") val isExternal: Boolean = false,
)

@Serializable
data class ItemPage(@SerialName("Items") val items: List<Item> = emptyList())

@Serializable
private data class AuthRequest(@SerialName("Username") val username: String, @SerialName("Pw") val password: String)

@Serializable
private data class AuthUser(@SerialName("Id") val id: String, @SerialName("Name") val name: String)

class QuickConnectCode(val code: String, val secret: String)

@Serializable
private data class QcInit(@SerialName("Secret") val secret: String, @SerialName("Code") val code: String)

@Serializable
private data class QcEtat(@SerialName("Authenticated") val authenticated: Boolean = false)

@Serializable
private data class AuthResult(@SerialName("AccessToken") val token: String, @SerialName("User") val user: AuthUser)

@Serializable
private data class PlaybackReport(
    @SerialName("ItemId") val itemId: String,
    @SerialName("PositionTicks") val positionTicks: Long,
    @SerialName("IsPaused") val isPaused: Boolean = false,
    @SerialName("PlayMethod") val playMethod: String = "DirectPlay",
    @SerialName("PlaySessionId") val playSessionId: String,
    @SerialName("CanSeek") val canSeek: Boolean = true,
)

// --- Session : serveur, utilisateur et jeton, gardés dans les préférences ---

class Session(context: Context) {
    private val prefs = context.getSharedPreferences("flexin", Context.MODE_PRIVATE)

    val deviceId: String = prefs.getString("deviceId", null)
        ?: UUID.randomUUID().toString().also { prefs.edit().putString("deviceId", it).apply() }

    var server: String
        get() = prefs.getString("server", null) ?: BuildConfig.DEFAULT_SERVER
        set(v) = prefs.edit().putString("server", v.trim().trimEnd('/')).apply()
    var userId: String?
        get() = prefs.getString("userId", null)
        set(v) = prefs.edit().putString("userId", v).apply()
    var userName: String?
        get() = prefs.getString("userName", null)
        set(v) = prefs.edit().putString("userName", v).apply()
    /** « Rester connecté » : sinon le jeton ne vit que le temps de l'appli ouverte. */
    var rememberMe: Boolean
        get() = prefs.getBoolean("rememberMe", true)
        set(v) = prefs.edit().putBoolean("rememberMe", v).apply()

    private var memToken: String? = null
    var token: String?
        get() = memToken ?: if (rememberMe) prefs.getString("token", null) else null
        set(v) {
            memToken = v
            prefs.edit().putString("token", if (rememberMe) v else null).apply()
        }

    // --- Profils : le compte principal (celui de la connexion) et le profil en cours ---
    // userId / token / userName sont ceux du profil en cours (toutes les demandes à Jellyfin s'en servent) ;
    // le compte principal garde les siens pour y revenir. Réglages propres à chaque profil : voir [k].
    var compteId: String?
        get() = prefs.getString("compteId", null)
        set(v) = prefs.edit().putString("compteId", v).apply()
    var compteNom: String?
        get() = prefs.getString("compteNom", null)
        set(v) = prefs.edit().putString("compteNom", v).apply()
    private var memCompteToken: String? = null
    var compteToken: String?
        get() = memCompteToken ?: if (rememberMe) prefs.getString("compteToken", null) else null
        set(v) {
            memCompteToken = v
            prefs.edit().putString("compteToken", if (rememberMe) v else null).apply()
        }
    /** Profil enfant en cours : accueil des dessins animés, pas de TV en direct. */
    var enfant: Boolean
        get() = prefs.getBoolean("enfant", false)
        set(v) = prefs.edit().putBoolean("enfant", v).apply()
    /** Avatar du profil en cours (clé du catalogue), pour la pastille. */
    var avatar: String?
        get() = prefs.getString(k("avatar"), null)
        set(v) = prefs.edit().putString(k("avatar"), v).apply()
    /** Profil lancé tout seul à l'ouverture sur cet appareil (case « Toujours lancer ce profil »), sinon null. */
    var autoProfil: String?
        get() = prefs.getString("autoProfil", null)
        set(v) = prefs.edit().putString("autoProfil", v).apply()
    /** Le choix du profil a été fait depuis l'ouverture de l'appli. */
    var profilChoisi = false

    /** Clé d'un réglage du profil en cours : le compte principal garde les anciennes clés, les autres profils les leurs. */
    private fun k(name: String): String {
        val u = userId
        return if (u == null || u == compteId) name else "$u:$name"
    }
    /** Écrit un réglage pour un autre profil (réglages choisis à sa création). */
    fun setFor(profileId: String, name: String, value: String) {
        val key = if (profileId == compteId) name else "$profileId:$name"
        prefs.edit().putString(key, value).apply()
    }

    /** Après la connexion : ce compte est le compte principal. */
    fun setCompte(id: String, nom: String, tok: String) {
        compteId = id; compteNom = nom; compteToken = tok; enfant = false
    }
    /** Passe sur un profil (jeton fourni par le NAS), ou revient au compte principal (null). */
    fun useProfile(id: String?, nom: String?, tok: String?, kid: Boolean) {
        if (id == null) { userId = compteId; userName = compteNom; token = compteToken; enfant = false }
        else { userId = id; userName = nom; token = tok; enfant = kid }
    }
    /** Anciennes installations : le compte connecté devient le compte principal. */
    fun migrateCompte() {
        if (compteId == null && userId != null && token != null) setCompte(userId!!, userName ?: "", token!!)
    }

    /** Fonds des derniers films « à la une », réaffichés sur l'écran de connexion. */
    var loginBackdrops: List<String>
        get() = prefs.getString("loginBackdrops", null)?.split("\n")?.filter { it.isNotBlank() }.orEmpty()
        set(v) = prefs.edit().putString("loginBackdrops", v.joinToString("\n")).apply()

    /** Langue audio préférée : « fr », « en » ou « orig » (la piste marquée par défaut dans le fichier). */
    var audioPref: String
        get() = prefs.getString(k("audioPref"), "fr") ?: "fr"
        set(v) = prefs.edit().putString(k("audioPref"), v).apply()
    /** Sous-titres : « auto » (seulement les sous-titres forcés), « fr » (toujours en français) ou « off ». */
    var subtitlePref: String
        get() = prefs.getString(k("subtitlePref"), "auto") ?: "auto"
        set(v) = prefs.edit().putString(k("subtitlePref"), v).apply()
    /** Qualité : « orig » (fichier d'origine), « 1080 » ou « 720 » (transcodage par le serveur). */
    var qualityPref: String
        get() = prefs.getString(k("qualityPref"), "auto") ?: "auto"
        set(v) = prefs.edit().putString(k("qualityPref"), v).apply()

    /** Chaînes favorites de la TV en direct (identifiants Xtream). */
    var liveFavoris: Set<Int>
        get() = prefs.getStringSet(k("liveFavoris"), emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
        set(v) = prefs.edit().putStringSet(k("liveFavoris"), v.map { it.toString() }.toSet()).apply()

    /** Serveur TV choisi dans la TV en direct (0 = tous). */
    var liveServeur: Int
        get() = prefs.getInt(k("liveServeur"), 0)
        set(v) = prefs.edit().putInt(k("liveServeur"), v).apply()
    /** Apparence des sous-titres : fond (0 sans, 1 léger, 2 noir), couleur (rang dans la liste du lecteur), taille en %. */
    var subFond: Int
        get() = prefs.getInt(k("subFond"), 0)
        set(v) = prefs.edit().putInt(k("subFond"), v).apply()
    var subCouleur: Int
        get() = prefs.getInt(k("subCouleur"), 0)
        set(v) = prefs.edit().putInt(k("subCouleur"), v).apply()
    var subTaille: Int
        get() = prefs.getInt(k("subTaille"), 100)
        set(v) = prefs.edit().putInt(k("subTaille"), v).apply()

    /**
     * Épisodes à suivre retirés de « Continuer à regarder », sur cet appareil. On retient l'épisode et pas la série :
     * dès qu'un autre épisode de la série est regardé, la série revient avec son nouvel épisode à suivre.
     */
    /**
     * Séries retirées de « Continuer à regarder » (croix) : série → date du retrait (ISO, UTC). Elles reviennent dès
     * qu'un de leurs épisodes est regardé après cette date.
     */
    var hiddenSeries: Map<String, String>
        get() = prefs.getStringSet(k("hiddenSeries"), emptySet()).orEmpty().mapNotNull { e -> e.split('|').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        set(v) = prefs.edit().putStringSet(k("hiddenSeries"), v.map { (s, d) -> "$s|$d" }.toSet()).apply()

    var hiddenNextUp: Set<String>
        get() = prefs.getStringSet(k("hiddenNextUpEp"), emptySet()).orEmpty()
        set(v) = prefs.edit().putStringSet(k("hiddenNextUpEp"), v).apply()

    val isLoggedIn get() = token != null && userId != null

    /** « Caster sur ma TV » depuis Flexin web : la TV attend les envois, même appli fermée (réglage de l'appareil). */
    var castActif: Boolean
        get() = prefs.getBoolean("castActif", true)
        set(v) = prefs.edit().putBoolean("castActif", v).apply()

    /** Vrai sur le serveur de benplex (le seul où les codes d'invitation fonctionnent). */
    val isDefaultServer get() = server == BuildConfig.DEFAULT_SERVER

    /** Change de serveur : on repart déconnecté, et les fonds de connexion de l'ancien serveur sont oubliés. */
    fun useServer(url: String) {
        server = url
        token = null
        userId = null
        compteId = null
        compteToken = null
        loginBackdrops = emptyList()
    }

    fun logout() { token = null; userId = null; compteToken = null; compteId = null; compteNom = null; enfant = false; profilChoisi = false; autoProfil = null }
}

// --- Client de l'API Jellyfin ---

class JellyfinClient(val session: Session) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val jsonType = "application/json".toMediaType()

    private val fields = "Overview,Genres,ProductionYear,OfficialRating,CommunityRating,CriticRating,ParentId,ChildCount"

    val authHeader: String
        get() = buildString {
            append("MediaBrowser Client=\"Flexin\", Device=\"")
            append(Build.MODEL.replace("\"", ""))
            append("\", DeviceId=\"").append(session.deviceId)
            append("\", Version=\"").append(BuildConfig.VERSION_NAME).append('"')
            session.token?.let { append(", Token=\"").append(it).append('"') }
        }

    private suspend fun call(method: String, path: String, body: String? = null): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(session.server + path)
            .header("Authorization", authHeader)
            .header("Accept", "application/json")
            .method(method, body?.toRequestBody(jsonType) ?: if (method == "POST") "".toRequestBody(jsonType) else null)
            .build()
        http.newCall(req).execute().use { r ->
            if (r.code == 401) throw IOException("Identifiants refusés")
            if (!r.isSuccessful) throw IOException("Erreur serveur ${r.code}")
            r.body?.string().orEmpty()
        }
    }

    // Le décodage (jusqu'à plusieurs Mo pour une bibliothèque) se fait hors du thread principal : sinon l'écran se fige
    private suspend inline fun <reified T> get(path: String): T {
        val texte = call("GET", path)
        return withContext(Dispatchers.Default) { json.decodeFromString<T>(texte) }
    }

    private val uid get() = session.userId ?: error("Non connecté")

    /**
     * Vérifie qu'une adresse mène bien à un serveur Jellyfin et renvoie (adresse retenue, nom du serveur).
     * Sans « http(s):// », on essaie https, puis http, puis http sur le port 8096 de Jellyfin.
     */
    suspend fun probe(input: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val raw = input.trim().trimEnd('/')
        require(raw.isNotEmpty()) { "Entre l'adresse du serveur." }
        val candidates = if (raw.startsWith("http://") || raw.startsWith("https://")) listOf(raw)
        else listOf("https://$raw", "http://$raw", "http://$raw:8096").distinct()
        for (url in candidates) {
            val name = runCatching {
                http.newCall(Request.Builder().url("$url/System/Info/Public").build()).execute().use { r ->
                    if (!r.isSuccessful) null
                    else json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject["ServerName"]?.jsonPrimitive?.content
                }
            }.getOrNull()
            if (name != null) return@withContext url to name
        }
        throw IOException("Aucun serveur Jellyfin trouvé à cette adresse.")
    }

    suspend fun login(server: String, user: String, password: String) {
        session.server = server
        session.token = null
        val res: AuthResult = json.decodeFromString(
            call("POST", "/Users/AuthenticateByName", json.encodeToString(AuthRequest(user, password)))
        )
        session.token = res.token
        session.userId = res.user.id
        session.userName = res.user.name
        session.setCompte(res.user.id, res.user.name, res.token)
    }

    /** Connexion par code (Quick Connect) : demande un code à afficher sur la TV. */
    suspend fun quickConnectDemarrer(): QuickConnectCode = try {
        json.decodeFromString<QcInit>(call("POST", "/QuickConnect/Initiate")).let { QuickConnectCode(it.code, it.secret) }
    } catch (e: java.io.IOException) {
        throw java.io.IOException(if (e.message == "Identifiants refusés") "La connexion par code est désactivée sur ce serveur." else e.message ?: "Connexion impossible")
    }

    suspend fun quickConnectAutorise(secret: String): Boolean =
        json.decodeFromString<QcEtat>(call("GET", "/QuickConnect/Connect?secret=$secret")).authenticated

    /** Le code a été validé sur un autre appareil : ouvre la session du compte. */
    suspend fun loginQuickConnect(secret: String) {
        session.token = null
        val res: AuthResult = json.decodeFromString(call("POST", "/Users/AuthenticateWithQuickConnect", "{\"Secret\":\"$secret\"}"))
        session.token = res.token
        session.userId = res.user.id
        session.userName = res.user.name
        session.setCompte(res.user.id, res.user.name, res.token)
    }

    suspend fun views(): List<Item> = get<ItemPage>("/Users/$uid/Views").items

    suspend fun resume(): List<Item> =
        get<ItemPage>("/Users/$uid/Items/Resume?Limit=16&MediaTypes=Video&Fields=$fields").items

    /**
     * Épisodes à suivre : pour chaque série, l'épisode qui suit **le dernier regardé** (et pas le plus avancé de la
     * série comme le fait Jellyfin). Les séries les plus récemment regardées d'abord.
     */
    suspend fun nextUp(): List<Item> = coroutineScope {
        val recent = get<ItemPage>(
            "/Users/$uid/Items?IncludeItemTypes=Episode&Recursive=true&Filters=IsPlayed&SortBy=DatePlayed&SortOrder=Descending&Limit=60&Fields=$fields"
        ).items
        // L'épisode suivant porte la date de l'épisode regardé, pour le comparer aux épisodes en cours
        recent.filter { it.seriesId != null }.distinctBy { it.seriesId }.take(12)
            .map { ep -> async { runCatching { nextEpisode(ep) }.getOrNull()?.let { n -> n.copy(userData = (n.userData ?: UserData()).copy(lastPlayed = ep.userData?.lastPlayed)) } } }
            .awaitAll().filterNotNull()
    }

    suspend fun latest(parentId: String): List<Item> =
        get("/Users/$uid/Items/Latest?ParentId=$parentId&Limit=20&Fields=$fields")

    /** Films tirés au hasard (réserve de l'accueil pour « Ce soir on regarde… »). */
    suspend fun filmsAuHasard(n: Int): List<Item> =
        get<ItemPage>("/Users/$uid/Items?IncludeItemTypes=Movie&Recursive=true&SortBy=Random&Limit=$n&ImageTypes=Primary&Fields=ProductionYear,Genres,Path").items
            .let { l -> if (session.enfant) l.filter { it.convientAuxPetits } else l }

    /** Titres retrouvés par leur identifiant (dans l'ordre demandé). */
    suspend fun parIds(ids: List<String>): List<Item> {
        if (ids.isEmpty()) return emptyList()
        val m = get<ItemPage>("/Users/$uid/Items?Ids=${ids.joinToString(",")}&Fields=ProductionYear,Genres,Path").items.associateBy { it.id }
        return ids.mapNotNull { m[it] }
    }

    suspend fun featured(): List<Item> =
        get<ItemPage>(
            "/Users/$uid/Items?IncludeItemTypes=Movie,Series&Recursive=true&SortBy=Random&Limit=8" +
                "&ImageTypes=Backdrop,Logo&MinCommunityRating=6.5&Fields=$fields"
        ).items

    /**
     * Rangées de l'accueil des profils enfants : films ou séries filtrés par genres et / ou studios (noms séparés
     * par « | »). Jellyfin n'y met déjà que ce que le profil a le droit de voir (tous publics).
     */
    /** Affiches et fonds pour illustrer le guide de démarrage : des films montrables à tous (dessins animés pour un profil enfant). */
    suspend fun affichesTuto(): List<Item> =
        get<ItemPage>(
            "/Users/$uid/Items?IncludeItemTypes=Movie&Recursive=true&SortBy=Random&Limit=80" +
                "&Fields=Genres,Path,OfficialRating,BackdropImageTags&ImageTypeLimit=1&EnableImageTypes=Primary,Backdrop"
        ).items.filter { it.imageTags.containsKey("Primary") && it.backdropTags.isNotEmpty() && (if (session.enfant) it.convientAuxPetits else it.toutPublic) }.take(16)

    suspend fun kidsItems(types: String, genres: String? = null, studios: String? = null, sort: String = "Random", limit: Int = 24): List<Item> {
        val enc = { v: String -> java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20") }
        return get<ItemPage>(
            "/Users/$uid/Items?IncludeItemTypes=$types&Recursive=true" +
                (genres?.let { "&Genres=" + enc(it) } ?: "") + (studios?.let { "&Studios=" + enc(it) } ?: "") +
                "&SortBy=$sort&SortOrder=Descending&Limit=$limit&Fields=$fields,Path&ImageTypeLimit=1"
        ).items.filter { it.convientAuxPetits }
    }

    /** Films en tendance : collection « 🔥 Tendances » remplie chaque matin par le NAS, dans l'ordre de popularité. */
    suspend fun trending() = dailyCollection("Tendances", "Tendances")

    /** Séries en tendance (« 🔥 Tendances séries ») et animation (« 🔥 Tendances animation », films et séries). */
    suspend fun trendingSeries() = dailyCollection("Tendances", "Tendances séries")
    suspend fun trendingAnimation() = dailyCollection("Tendances", "Tendances animation")

    /** Top 10 du serveur (Plex + Jellyfin), calculés chaque matin par le NAS. */
    suspend fun top10Movies() = dailyCollection("Top 10", "Top 10 films")
    suspend fun top10Series() = dailyCollection("Top 10", "Top 10 séries")
    suspend fun top10Animation() = dailyCollection("Top 10", "Top 10 animation")

    private var suggestionsCache: Triple<String, Long, List<Item>>? = null

    /**
     * « Vous pourriez aimer… » : titres proches de ce que le profil a regardé ces 90 derniers jours (films, et séries
     * des épisodes vus). Chaque titre regardé apporte ses titres similaires ; ceux qui reviennent souvent, et ceux
     * liés aux visionnages les plus récents, passent devant. Déjà vus et titres regardés écartés. Films et séries
     * mélangés : chaque rubrique garde les siens. Gardé 10 minutes.
     */
    suspend fun suggestions(): List<Item> = coroutineScope {
        val user = uid
        suggestionsCache?.let { (u, at, l) -> if (u == user && System.currentTimeMillis() - at < 600_000) return@coroutineScope l }
        val depuis = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            .format(java.util.Date(System.currentTimeMillis() - 90L * 86_400_000L))
        val vus = get<ItemPage>(
            "/Users/$user/Items?IncludeItemTypes=Movie,Episode&Recursive=true&Filters=IsPlayed&SortBy=DatePlayed&SortOrder=Descending&Limit=200&Fields=ProductionYear"
        ).items.filter { it.userData?.lastPlayed.orEmpty() >= depuis }
        val graines = vus.mapNotNull { if (it.isEpisode) it.seriesId else it.id }.distinct().take(12)
        if (graines.isEmpty()) return@coroutineScope emptyList<Item>()
        val listes = graines.map { g -> async { runCatching { similar(g, 20) }.getOrDefault(emptyList()) } }.awaitAll()
        val score = HashMap<String, Double>()
        val parId = HashMap<String, Item>()
        val ecartes = graines.toSet() + vus.map { it.id }
        listes.forEachIndexed { k, l ->
            val poids = 1.0 / (1 + k * 0.15) // visionnage récent : plus de poids
            l.forEachIndexed { rang, it ->
                if (it.id in ecartes || it.userData?.played == true) return@forEachIndexed
                parId[it.id] = it
                score[it.id] = (score[it.id] ?: 0.0) + poids * (1.0 - rang / 40.0)
            }
        }
        val out = score.entries.sortedByDescending { it.value }.mapNotNull { parId[it.key] }
        suggestionsCache = Triple(user, System.currentTimeMillis(), out)
        out
    }

    private suspend fun dailyCollection(search: String, name: String): List<Item> {
        val q = java.net.URLEncoder.encode(search, "UTF-8").replace("+", "%20")
        val col = get<ItemPage>("/Users/$uid/Items?IncludeItemTypes=BoxSet&Recursive=true&SearchTerm=$q")
            .items.firstOrNull { it.name.endsWith(name) } ?: return emptyList()
        return get<ItemPage>("/Users/$uid/Items?ParentId=${col.id}&Fields=$fields").items
    }

    /** Fiche complète, avec les pistes vidéo, audio et sous-titres. */
    suspend fun item(id: String): Item = get("/Users/$uid/Items/$id?Fields=$fields,MediaSources,MediaStreams,Path,People,RemoteTrailers")

    /** Plusieurs bibliothèques mélangées, triées par titre (Films = films + animation + anime…). */
    suspend fun browse(parentIds: List<String>): List<Item> {
        return parentIds.flatMap { library(it) }.distinctBy { it.id }
            // Un même titre présent dans deux dossiers (ou deux versions) : on garde la meilleure qualité
            // (sans identifiant TMDB ni année, on ne devine rien : deux titres de même nom restent séparés)
            .groupBy { (it.providerIds["Tmdb"]?.let { t -> "${it.type}|$t" }) ?: it.year?.let { y -> "${it.type}|${it.name.lowercase()}|$y" } ?: it.id }
            .values.map { v -> v.minByOrNull { it.rangQualite }!! }
            .let { l -> if (session.enfant) l.filter { it.convientAuxPetits } else l }
            .sortedWith { a, b -> cleTri(a.name).compareTo(cleTri(b.name)) }
    }

    suspend fun favorites(): List<Item> =
        get<ItemPage>("/Users/$uid/Items?Filters=IsFavorite&Recursive=true&IncludeItemTypes=Movie,Series&SortBy=DateCreated&SortOrder=Descending&Fields=ProductionYear,Genres,DateCreated,PremiereDate,Path").items.let { l -> if (session.enfant) l.filter { it.convientAuxPetits } else l }

    suspend fun search(query: String): List<Item> =
        get<ItemPage>(
            "/Users/$uid/Items?SearchTerm=${java.net.URLEncoder.encode(query, "UTF-8")}&Recursive=true&IncludeItemTypes=Movie,Series&Limit=60&Fields=ProductionYear,Genres,Path"
        ).items.let { l -> if (session.enfant) l.filter { it.convientAuxPetits } else l }

    private val bibliotheques = HashMap<String, Pair<Long, List<Item>>>()

    /** Toute une rubrique, gardée 10 minutes en mémoire (préchargée depuis l’accueil). Qualité : voir [chargerBibliotheque]. */
    suspend fun library(parentId: String): List<Item> {
        val cle = "$uid|$parentId"
        val connu = synchronized(bibliotheques) { bibliotheques[cle] }
        if (connu != null) {
            val age = System.currentTimeMillis() - connu.first
            if (age < 600_000) return connu.second
            // Liste un peu ancienne : affichée tout de suite, rafraîchie en arrière-plan pour la prochaine ouverture
            if (age < 6 * 3_600_000L) { rafraichir(cle, parentId); return connu.second }
        }
        return rafraichir(cle, parentId).await()
    }

    private val enCours = HashMap<String, kotlinx.coroutines.Deferred<List<Item>>>()

    /** Un seul chargement à la fois par rubrique : l'ouverture pendant le préchargement attend le même résultat. */
    private fun rafraichir(cle: String, parentId: String): kotlinx.coroutines.Deferred<List<Item>> = synchronized(enCours) {
        enCours[cle]?.takeIf { it.isActive } ?: kotlinx.coroutines.GlobalScope.async(kotlinx.coroutines.Dispatchers.IO) {
            try {
                chargerBibliotheque(parentId).also { l -> synchronized(bibliotheques) { bibliotheques[cle] = System.currentTimeMillis() to l } }
            } finally { synchronized(enCours) { enCours.remove(cle) } }
        }.also { enCours[cle] = it }
    }

    /**
     * La qualité (4K / 1080p) vient de deux petites requêtes de filtre du serveur (Is4K, IsHD) plutôt que des pistes de chaque
     * fichier, qui rendaient la réponse 4 fois plus lourde ; IMAX se lit dans le chemin. Séries : 0 (inconnue).
     */
    private suspend fun chargerBibliotheque(parentId: String): List<Item> = coroutineScope {
        val base = "/Users/$uid/Items?ParentId=$parentId&Recursive=true&EnableUserData=false"
        val q4k = async { runCatching { get<ItemPage>("$base&IncludeItemTypes=Movie&Is4K=true&EnableImages=false&Fields=").items.map { it.id }.toSet() }.getOrDefault(emptySet()) }
        val qHd = async { runCatching { get<ItemPage>("$base&IncludeItemTypes=Movie&IsHD=true&EnableImages=false&Fields=").items.map { it.id }.toSet() }.getOrDefault(emptySet()) }
        val all = get<ItemPage>(
            "$base&IncludeItemTypes=Movie,Series&SortBy=SortName&SortOrder=Ascending&Fields=ProductionYear,Genres,DateCreated,PremiereDate,Path,ProviderIds&EnableImageTypes=Primary,Backdrop&ImageTypeLimit=1"
        ).items
        val k = q4k.await(); val hd = qHd.await()
        all.map {
            val res = when { it.type != "Movie" -> 0; it.id in k -> Q_4K; it.id in hd -> Q_1080; else -> Q_AUTRE }
            it.copy(qualite = if (it.type == "Movie") res or (if (it.isImax) Q_IMAX else 0) else 0)
        }
    }

    suspend fun seasons(seriesId: String): List<Item> =
        get<ItemPage>("/Shows/$seriesId/Seasons?UserId=$uid&Fields=$fields").items

    suspend fun episodes(seriesId: String, seasonId: String): List<Item> =
        get<ItemPage>("/Shows/$seriesId/Episodes?UserId=$uid&SeasonId=$seasonId&Fields=$fields").items

    /**
     * Passages repérés par le plugin Intro Skipper du serveur : intro, récap, générique de fin (en millisecondes).
     * Liste vide si le serveur n'en a pas pour cette vidéo.
     */
    suspend fun segments(id: String): List<Segment> = runCatching {
        json.parseToJsonElement(call("GET", "/MediaSegments/$id")).jsonObject["Items"]?.jsonArray.orEmpty().mapNotNull { e ->
            val o = e.jsonObject
            val type = o["Type"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val kind = when (type) { "Intro", "5" -> Segment.Kind.Intro; "Recap", "3" -> Segment.Kind.Recap; "Outro", "4" -> Segment.Kind.Outro; else -> return@mapNotNull null }
            val start = o["StartTicks"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val end = o["EndTicks"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            if (end <= start) null else Segment(kind, start / 10_000L, end / 10_000L)
        }
    }.getOrDefault(emptyList())

    /** Épisode qui suit [ep] dans la série (saison suivante comprise, hors épisodes spéciaux), ou null. */
    suspend fun nextEpisode(ep: Item): Item? {
        val seriesId = ep.seriesId ?: return null
        return get<ItemPage>("/Shows/$seriesId/Episodes?UserId=$uid&StartItemId=${ep.id}&Limit=6&Fields=$fields").items
            .filter { it.id != ep.id }
            .firstOrNull { it.seasonNumber != 0 || ep.seasonNumber == 0 }
    }

    /** Épisode d'avant dans l'ordre de la série (saison précédente comprise, hors spéciaux sauf depuis un spécial). */
    suspend fun previousEpisode(ep: Item): Item? {
        val seriesId = ep.seriesId ?: return null
        val all = get<ItemPage>("/Shows/$seriesId/Episodes?UserId=$uid&Fields=$fields").items
            .filter { it.seasonNumber != 0 || ep.seasonNumber == 0 }
        val i = all.indexOfFirst { it.id == ep.id }
        return if (i > 0) all[i - 1] else null
    }

    /** Marque un film ou un épisode comme vu (l'épisode suivant passe alors dans « Continuer à regarder »). */
    suspend fun markPlayed(id: String) {
        call("POST", "/UserPlayedItems/$id?userId=$uid")
    }

    /** Retire un film ou un épisode commencé de « Continuer à regarder » (sa position revient au début). */
    suspend fun removeFromResume(id: String) {
        call("POST", "/UserItems/$id/UserData?userId=$uid", "{\"PlaybackPositionTicks\":0}")
    }

    /** Lecture aléatoire : un épisode au hasard de la série, toutes saisons confondues (hors spéciaux), autre que [exclude]. */
    suspend fun randomEpisode(seriesId: String, exclude: String? = null): Item? =
        get<ItemPage>("/Shows/$seriesId/Episodes?UserId=$uid&Fields=$fields").items
            .filter { it.seasonNumber != 0 && it.id != exclude }
            .randomOrNull()

    suspend fun similar(id: String, limit: Int = 16): List<Item> =
        get<ItemPage>("/Items/$id/Similar?UserId=$uid&Limit=$limit&Fields=$fields").items

    /** Change le mot de passe du compte connecté (l'ancien est demandé par Jellyfin). */
    suspend fun changePassword(current: String, new: String) {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("CurrentPw", kotlinx.serialization.json.JsonPrimitive(current))
            put("NewPw", kotlinx.serialization.json.JsonPrimitive(new))
        }
        try {
            call("POST", "/Users/$uid/Password", body.toString())
        } catch (e: IOException) {
            throw IOException(if (e.message?.contains("401") == true || e.message?.contains("refusés") == true || e.message?.contains("403") == true) "Le mot de passe actuel est incorrect." else (e.message ?: "Changement impossible"))
        }
    }

    suspend fun setFavorite(id: String, favorite: Boolean) {
        call(if (favorite) "POST" else "DELETE", "/Users/$uid/FavoriteItems/$id")
    }

    // --- Images ---

    fun image(id: String, type: String = "Primary", maxWidth: Int = 400): String =
        "${session.server}/Items/$id/Images/$type?maxWidth=$maxWidth&quality=85"

    /** Fond d'écran : celui de l'élément, sinon celui de la série. */
    fun backdrop(item: Item): String? = when {
        item.backdropTags.isNotEmpty() -> image(item.id, "Backdrop/0", TvCaps.imageWidth)
        item.parentBackdropItemId != null -> image(item.parentBackdropItemId, "Backdrop/0", TvCaps.imageWidth)
        else -> null
    }

    fun logo(item: Item): String? = when {
        item.imageTags.containsKey("Logo") -> image(item.id, "Logo", 800)
        item.parentLogoItemId != null -> image(item.parentLogoItemId, "Logo", 800)
        else -> null
    }

    fun poster(item: Item): String = when {
        item.isEpisode && item.seriesId != null -> image(item.seriesId, "Primary", 360)
        else -> image(item.id, "Primary", 360)
    }

    /** Vignette 16:9 : image de l'épisode, sinon vignette ou fond de la série. */
    fun thumb(item: Item): String = when {
        item.isEpisode && item.imageTags.containsKey("Primary") -> image(item.id, "Primary", 640)
        item.imageTags.containsKey("Thumb") -> image(item.id, "Thumb", 640)
        item.parentThumbItemId != null -> image(item.parentThumbItemId, "Thumb", 640)
        else -> backdrop(item)?.replace("maxWidth=${TvCaps.imageWidth}", "maxWidth=640") ?: image(item.id, "Primary", 640)
    }

    // --- Lecture ---

    fun directStreamUrl(id: String): String =
        "${session.server}/Videos/$id/stream?static=true&MediaSourceId=$id&DeviceId=${session.deviceId}&ApiKey=${session.token}"

    /**
     * Transcodage HLS. [maxHeight] limite la définition (1080 ou 720) ; null = au mieux, jusqu'à 40 Mb/s.
     * [audioIndex] : piste audio à garder (index Jellyfin), sinon celle par défaut.
     */
    fun transcodeUrl(id: String, playSessionId: String, maxHeight: Int? = null, audioIndex: Int? = null): String {
        val bitrate = when (maxHeight) { 1080 -> 20_000_000; 720 -> 8_000_000; else -> 40_000_000 }
        return "${session.server}/Videos/$id/master.m3u8?MediaSourceId=$id&DeviceId=${session.deviceId}" +
            "&PlaySessionId=$playSessionId&VideoCodec=h264,hevc&AudioCodec=aac,ac3,eac3&TranscodingMaxAudioChannels=6" +
            // VideoBitrate obligatoire avec Jellyfin 12 : sans lui, le serveur visait un débit nul et sortait du 416×234
            "&SegmentContainer=ts&MaxStreamingBitrate=$bitrate&VideoBitrate=${bitrate - 640_000}&AudioBitrate=640000" +
            (maxHeight?.let { "&MaxHeight=$it&MaxWidth=${it * 16 / 9}" } ?: "") +
            (audioIndex?.let { "&AudioStreamIndex=$it" } ?: "") +
            "&ApiKey=${session.token}"
    }

    suspend fun reportStart(id: String, ticks: Long, session: String, method: String) = runCatching {
        call("POST", "/Sessions/Playing", json.encodeToString(PlaybackReport(id, ticks, false, method, session)))
    }

    suspend fun reportProgress(id: String, ticks: Long, paused: Boolean, session: String, method: String) = runCatching {
        call("POST", "/Sessions/Playing/Progress", json.encodeToString(PlaybackReport(id, ticks, paused, method, session)))
    }

    suspend fun reportStop(id: String, ticks: Long, session: String, method: String) = runCatching {
        call("POST", "/Sessions/Playing/Stopped", json.encodeToString(PlaybackReport(id, ticks, false, method, session)))
    }
}

/** Durée lisible : « 1 h 59 », « 42 min ». */
fun formatMinutes(min: Int): String = if (min >= 60) "${min / 60} h ${"%02d".format(min % 60)}" else "$min min"

/** Passage d'un épisode ou d'un film, en millisecondes. */
data class Segment(val kind: Kind, val start: Long, val end: Long) {
    enum class Kind { Intro, Recap, Outro }
}

private val ACCENTS = Regex("\\p{M}+")
private val clesTri = java.util.concurrent.ConcurrentHashMap<String, String>()

/** Clé de tri d'un titre (sans accents ni majuscules), calculée une fois : le Collator est très lent sur Fire Stick. */
fun cleTri(titre: String): String = clesTri.getOrPut(titre) {
    java.text.Normalizer.normalize(titre, java.text.Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()
}
