package fr.benplex.flexin.data

import android.content.Context
import android.os.Build
import fr.benplex.flexin.BuildConfig
import fr.benplex.flexin.Flexin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Journal de plantages : quand l'appli plante, l'erreur est écrite dans un fichier (rien ne part à ce moment-là),
 * puis envoyée au serveur au lancement suivant. Elle apparaît dans la section « Plantages » du Dashboard.
 * Rien d'autre que l'erreur, la version, l'appareil et l'écran affiché n'est envoyé.
 */
object Plantages {
    /** Écran affiché (route de navigation), noté dans le rapport. */
    @Volatile var ecran: String? = null

    private fun fichier(c: Context) = File(c.filesDir, "plantage.json")

    fun installer(c: Context) {
        val contexte = c.applicationContext
        val ancien = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val trace = android.util.Log.getStackTraceString(e).take(2800)
                val o = JSONObject()
                    .put("trace", trace).put("version", BuildConfig.VERSION_NAME).put("android", Build.VERSION.RELEASE)
                    .put("appareil", "${Build.MANUFACTURER} ${Build.MODEL}").put("ecran", ecran ?: "")
                    .put("quand", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date()))
                fichier(contexte).writeText(o.toString())
            }
            ancien?.uncaughtException(t, e)
        }
    }

    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()

    /** Envoie le rapport laissé par le dernier plantage, s'il y en a un (puis l'efface). Silencieux en cas d'échec : il sera renvoyé plus tard. */
    suspend fun envoyerSiBesoin() = withContext(Dispatchers.IO) {
        runCatching {
            val f = fichier(Flexin.app)
            if (!f.exists()) return@runCatching
            val body = f.readText()
            val req = Request.Builder()
                .url(BuildConfig.REGISTER_URL.substringBeforeLast("/") + "/admin/plantage")
                .header("Authorization", Flexin.api.authHeader)
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { if (it.isSuccessful || it.code in 400..499) f.delete() }
        }
    }
}
