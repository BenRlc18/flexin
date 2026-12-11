package fr.benplex.flexin.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import fr.benplex.flexin.BuildConfig
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Envoi reçu du NAS : une lecture depuis Flexin web (titre, position en ms, profil de l'expéditeur), ou une commande
 * du Dashboard des admins ([type] « message » avec [texte], ou « arret » : la lecture en cours s'arrête).
 */
@Serializable
data class Envoi(
    val item: String = "", val position: Long = 0, val profil: String = "", val de: String? = null,
    val type: String = "lecture", val texte: String? = null,
) {
    @kotlinx.serialization.Transient val recuA: Long = System.currentTimeMillis()
}

/**
 * « Caster sur ma TV » : la TV attend les lectures envoyées depuis Flexin web (même compte) par le service du NAS.
 * L'attente tourne dans un service de premier plan, même appli fermée : à l'arrivée d'un envoi, l'appli s'ouvre
 * (Android 10 et plus : seulement avec l'autorisation « Superposition », sinon au prochain lancement dans les 2 min),
 * passe sur le profil de l'expéditeur et reprend au même moment.
 */
object Cast {
    /** Envoi à lancer par l'écran (MainActivity), null sinon. */
    val envoi = MutableStateFlow<Envoi?>(null)
    /** Vrai pendant qu'un envoi est lancé (changement de profil, ouverture du lecteur). */
    @Volatile var enCours = false
    /** L'appli est affichée : l'envoi se lance directement, sans rouvrir l'activité. */
    @Volatile var auPremierPlan = false

    /** Envoi encore valable (reçu il y a moins de 2 min : passé ce délai, on ne relance plus un film tout seul). */
    fun frais(e: Envoi) = System.currentTimeMillis() - e.recuA < 120_000

    fun actif(): Boolean {
        val s = Flexin.api.session
        return s.castActif && s.isLoggedIn && s.isDefaultServer
    }

    fun demarrer(context: Context) {
        Flexin.init(context)
        if (!actif()) return
        val i = Intent(context, CastService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }
    }

    fun arreter(context: Context) {
        runCatching { context.stopService(Intent(context, CastService::class.java)) }
    }

    /** Android 10 et plus : l'appli ne peut s'ouvrir toute seule qu'avec l'autorisation « Superposition ». */
    fun ouvertureAutorisee(context: Context) = Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(context)

    /** Nom de la TV montré sur le téléphone (« Fire TV du salon »), sinon son modèle. */
    fun nomAppareil(context: Context): String =
        (if (Build.VERSION.SDK_INT >= 25) runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull() else null)
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    /** Message du Dashboard à afficher (« de », texte), null sinon. */
    val message = MutableStateFlow<Pair<String, String>?>(null)
    /** Demande d'arrêt de la lecture en cours (compteur : chaque demande l'augmente). */
    val arret = MutableStateFlow(0)

    internal fun recu(context: Context, e: Envoi) {
        // Commandes du Dashboard : seulement si l'appli est affichée (sinon personne ne regarde Flexin)
        if (e.type != "lecture") {
            if (!auPremierPlan) return
            when (e.type) {
                "message" -> e.texte?.takeIf { it.isNotBlank() }?.let { message.value = (e.de ?: "Flexin") to it }
                "arret" -> arret.value += 1
            }
            return
        }
        envoi.value = e
        if (!auPremierPlan) runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        }
    }
}

class CastService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var boucle: Job? = null
    private val json = Json { ignoreUnknownKeys = true }
    // Attente longue : le NAS répond au plus tard au bout de 25 s
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Flexin.init(this)
        val n = notification()
        runCatching {
            ServiceCompat.startForeground(
                this, 7, n,
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
        }.onFailure { stopSelf() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (boucle?.isActive != true) boucle = scope.launch { ecouter() }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun ecouter() {
        var pause = 5_000L
        val url = BuildConfig.REGISTER_URL.substringBeforeLast("/") + "/cast/ecoute"
        while (scope.isActive) {
            if (!Cast.actif()) { stopSelf(); return }
            val api = Flexin.api
            val req = Request.Builder()
                .url(url.toHttpUrl().newBuilder()
                    .addQueryParameter("appareil", api.session.deviceId)
                    .addQueryParameter("nom", Cast.nomAppareil(this))
                    .build())
                .header("Authorization", api.authHeader)
                .header("Accept", "application/json")
                .build()
            val attente = runCatching {
                http.newCall(req).execute().use { r ->
                    when (r.code) {
                        200 -> {
                            val e = json.decodeFromString<Envoi>(r.body?.string().orEmpty())
                            withContext(Dispatchers.Main) { Cast.recu(this@CastService, e) }
                            0L
                        }
                        204 -> 0L
                        401 -> 60_000L // jeton refusé (déconnexion en cours) : on réessaie plus tard
                        else -> 15_000L
                    }
                }
            }.getOrElse { -1L }
            // Réseau coupé : on réessaie de plus en plus doucement (5 s → 1 min)
            if (attente < 0) { delay(pause); pause = (pause * 2).coerceAtMost(60_000L) }
            else { pause = 5_000L; if (attente > 0) delay(attente) }
        }
    }

    private fun notification(): Notification {
        val canal = "cast"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(canal, "Caster sur la TV", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) }
            )
        }
        return NotificationCompat.Builder(this, canal)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Flexin")
            .setContentText("Prêt à recevoir les lectures envoyées depuis le téléphone")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
    }
}

/** Démarrage de la TV : l'attente des envois reprend sans ouvrir l'appli. */
class CastDemarrage : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Cast.demarrer(context)
    }
}
