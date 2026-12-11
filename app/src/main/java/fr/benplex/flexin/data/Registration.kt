package fr.benplex.flexin.data

import fr.benplex.flexin.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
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

/** Service d'inscription du NAS (code d'invitation → compte Jellyfin). Aucune clé dans l'appli. */
object Registration {
    @Serializable
    private data class Body(val code: String, val username: String, val password: String)

    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun register(code: String, username: String, password: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(BuildConfig.REGISTER_URL)
            .post(json.encodeToString(Body(code, username, password)).toRequestBody("application/json".toMediaType()))
            .build()
        val res = try {
            http.newCall(req).execute()
        } catch (e: IOException) {
            throw IOException("Le service d’inscription ne répond pas. Réessaie plus tard.")
        }
        res.use { r ->
            if (r.isSuccessful) return@withContext
            // Le service renvoie un message clair en français (code invalide, nom pris…)
            val msg = runCatching {
                json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject["error"]?.jsonPrimitive?.content
            }.getOrNull()
            throw IOException(msg ?: "Création du compte impossible (erreur ${r.code})")
        }
    }

    @Serializable
    private data class Fonds(val ids: List<String> = emptyList())

    /**
     * Fonds de l'écran de connexion à la première ouverture (aucun compte encore) : les films « à la une »
     * fournis par le même service, en images du serveur benplex (lisibles sans connexion).
     */
    suspend fun firstBackdrops(): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(BuildConfig.REGISTER_URL.substringBeforeLast("/") + "/fonds").get().build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use emptyList()
                json.decodeFromString<Fonds>(r.body?.string().orEmpty()).ids.map { id ->
                    "${BuildConfig.DEFAULT_SERVER}/Items/$id/Images/Backdrop/0?maxWidth=${TvCaps.imageWidth}&quality=85"
                }
            }
        }.getOrDefault(emptyList())
    }
}
