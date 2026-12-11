package fr.benplex.flexin.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import fr.benplex.flexin.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Mises à jour de l'appli depuis les releases publiques (les mêmes que le code Downloader) :
 * vérifie la dernière version publiée, télécharge l'APK adapté à l'appareil et lance l'installation par-dessus.
 */
object Updater {
    private const val REPO = "https://github.com/OWNER/flexin-apk/releases"
    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Dernière version publiée (« 0.14.6 »), null tant qu'on ne sait pas. */
    var latest by mutableStateOf<String?>(null)
        private set
    /** Avancement du téléchargement (0..1), null hors téléchargement. */
    var progress by mutableStateOf<Float?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** La fenêtre « mise à jour disponible » n'est proposée qu'une fois par ouverture de l'appli. */
    var proposee = false

    private var lastCheck = 0L

    val available get() = latest?.let { newer(it, BuildConfig.VERSION_NAME) } == true

    /** Vérifie la dernière release (au plus une fois par heure, sauf [force]). */
    suspend fun check(force: Boolean = false) {
        if (!force && System.currentTimeMillis() - lastCheck < 3600_000L) return
        lastCheck = System.currentTimeMillis()
        // La page « latest » redirige vers …/tag/vX.Y.Z : pas besoin de l'API GitHub (limitée en nombre d'appels)
        val tag = withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url("$REPO/latest").head().build()).execute().use { r ->
                    r.header("Location")?.substringAfterLast("/tag/", "")?.removePrefix("v")?.takeIf { it.isNotBlank() }
                }
            }.getOrNull()
        }
        if (tag != null) latest = tag
    }

    /**
     * Télécharge la dernière version et ouvre l'installation (Android demande confirmation). Toujours la toute
     * dernière release : la version connue pouvait dater de la vérification précédente (jusqu’à 1 h) et installer
     * une version déjà dépassée.
     */
    fun install(context: Context) {
        if (latest == null || progress != null) return
        // Android 8+ : il faut avoir autorisé Flexin à installer des applis ; sinon on ouvre le réglage
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            error = "Autorise Flexin à installer des applis, puis appuie de nouveau sur Mise à jour."
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return
        }
        error = null
        progress = 0f
        scope.launch {
            try {
                check(force = true)
                val file = withContext(Dispatchers.IO) { download(context, "$REPO/latest/download/${assetName()}") }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
                context.startActivity(
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
                error = "Téléchargement impossible. Réessaie plus tard."
            }
            progress = null
        }
    }

    /** APK le plus léger adapté au processeur de l'appareil. */
    private fun assetName(): String = when (Build.SUPPORTED_ABIS.firstOrNull()) {
        "arm64-v8a" -> "flexin-tv-arm64.apk"
        "armeabi-v7a" -> "flexin-tv-arm.apk"
        "x86_64" -> "flexin-emulateur-x86_64.apk"
        else -> "flexin-universel.apk"
    }

    private fun download(context: Context, url: String): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "flexin.apk")
        val client = http.newBuilder().followRedirects(true).build()
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
            val body = r.body ?: throw IllegalStateException("vide")
            val total = body.contentLength().takeIf { it > 0 }
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total != null) scope.launch { progress = done.toFloat() / total }
                    }
                }
            }
        }
        return out
    }

    /** Vrai si la version [a] est plus récente que [b] (« 0.14.10 » > « 0.14.9 »). */
    private fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }
}
