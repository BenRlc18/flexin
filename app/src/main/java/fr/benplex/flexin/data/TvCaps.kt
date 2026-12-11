package fr.benplex.flexin.data

import android.app.Activity
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Ce que la TV sait faire : définitions et fréquences d'affichage, décodeurs vidéo.
 * Sert à lire la 4K quand la TV la gère, à basculer l'écran dans le bon mode pendant la lecture,
 * et à charger les images à la taille de l'écran.
 */
object TvCaps {
    /** Plus grande définition d'affichage de la TV (2160 pour une TV 4K, 1080 sinon). */
    var maxDisplayHeight = 1080
        private set

    /**
     * Largeur des fonds d'écran à demander au serveur : celle de l'interface (1920 sur une Fire Stick 4K,
     * dont l'interface reste en 1080p ; 3840 seulement si l'interface est vraiment en 4K).
     * Une image plus grande que l'interface est téléchargée et décodée pour rien.
     */
    var imageWidth = 1920
        private set

    /**
     * Appareil à petite mémoire (Fire Stick, sticks d'entrée de gamme) : fonds d'écran moins grands et immobiles,
     * images en 16 bits. Un fond 1920 px pèse 8 Mo en mémoire, et il y en a deux pendant chaque fondu.
     */
    var leger = false
        private set

    fun petiteMemoire(context: android.content.Context): Boolean {
        val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return false
        return am.isLowRamDevice || am.memoryClass < 192
    }

    private var modes: List<Display.Mode> = emptyList()

    fun init(activity: Activity) {
        val uiWidth = activity.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) }
        leger = petiteMemoire(activity)
        imageWidth = if (leger) 1280 else if (uiWidth > 2600) 3840 else 1920
        val display = display(activity) ?: return
        modes = display.supportedModes.toList()
        maxDisplayHeight = modes.maxOfOrNull { minOf(it.physicalWidth, it.physicalHeight) } ?: 1080
    }

    @Suppress("DEPRECATION")
    private fun display(activity: Activity): Display? =
        if (Build.VERSION.SDK_INT >= 30) activity.display else activity.windowManager.defaultDisplay

    private fun mime(codec: String?) = when (codec?.lowercase()) {
        "hevc", "h265" -> "video/hevc"
        "h264", "avc" -> "video/avc"
        "av1" -> "video/av01"
        "vp9" -> "video/x-vnd.on2.vp9"
        "mpeg2video" -> "video/mpeg2"
        else -> null
    }

    private fun hasDecoder(mime: String, w: Int, h: Int): Boolean =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            !info.isEncoder && info.supportedTypes.any { it.equals(mime, true) } && runCatching {
                info.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(w, h) ?: true
            }.getOrDefault(false)
        }

    /** Vrai si la TV sait décoder cette vidéo telle quelle (le Dolby Vision profil 5 demande un décodeur Dolby Vision). */
    fun canDecode(v: MediaStream): Boolean {
        val w = v.width ?: return true
        val h = v.height ?: return true
        if (v.dvProfile == 5) return hasDecoder("video/dolby-vision", w, h)
        val m = mime(v.codec) ?: return true // codec inconnu ici : on laisse la lecture directe essayer
        return hasDecoder(m, w, h)
    }

    /**
     * Qualité « Auto » : null = le fichier d'origine si la TV sait le décoder ;
     * sinon la plus grande définition que l'écran affiche (1080p, ou 720p).
     */
    fun autoMaxHeight(item: Item?): Int? {
        val v = item?.mediaSources?.firstOrNull()?.streams?.firstOrNull { it.type == "Video" } ?: return null
        if (canDecode(v)) return null
        return if (maxDisplayHeight >= 1000) 1080 else 720
    }

    /**
     * Mode d'affichage pour une vidéo : la plus petite définition de l'écran qui la contient (ou la plus grande
     * disponible), et une fréquence multiple exacte de ses images par seconde (23,976 → 23,976 Hz, 24 → 24 Hz,
     * 25 → 50 Hz…). Sans fréquence exacte, on se rabat sur la plus proche (24 Hz pour un film en 23,976).
     */
    private fun pickMode(videoHeight: Int, fps: Float?): Display.Mode? {
        if (modes.isEmpty()) return null
        val heights = modes.map { minOf(it.physicalWidth, it.physicalHeight) }.distinct().sorted()
        val target = heights.firstOrNull { it >= videoHeight - 40 } ?: heights.last()
        val same = modes.filter { minOf(it.physicalWidth, it.physicalHeight) == target }
        if (fps == null || fps <= 0f) return same.maxByOrNull { it.refreshRate }
        fun error(m: Display.Mode): Float {
            val ratio = m.refreshRate / fps
            return if (ratio < 0.99f) Float.MAX_VALUE else abs(ratio - ratio.roundToInt()) / ratio.roundToInt()
        }
        // 23,976 et 24 ne diffèrent que de 0,1 % : on exige moins de 0,05 % pour les distinguer
        same.filter { error(it) < 0.0005f }.minByOrNull { it.refreshRate }?.let { return it }
        return same.filter { error(it) < 0.01f }.minWithOrNull(compareBy<Display.Mode> { error(it) }.thenBy { it.refreshRate })
            ?: same.maxByOrNull { it.refreshRate }
    }

    /**
     * Bascule l'écran dans le mode adapté à la vidéo (définition + fréquence).
     * Renvoie l'identifiant du mode demandé s'il faut attendre que la TV change de mode, sinon null.
     */
    fun applyMode(activity: Activity, videoHeight: Int, fps: Float?): Int? {
        val mode = pickMode(videoHeight, fps) ?: return null
        if (display(activity)?.mode?.modeId == mode.modeId) return null
        val lp = activity.window.attributes
        lp.preferredDisplayModeId = mode.modeId
        activity.window.attributes = lp
        return mode.modeId
    }

    /** Vrai quand l'écran est passé dans le mode demandé. */
    fun isModeActive(activity: Activity, modeId: Int): Boolean = display(activity)?.mode?.modeId == modeId

    /**
     * Lecture qui a la main sur le mode d'affichage. À l'épisode suivant, le nouveau lecteur démarre avant que
     * l'ancien soit fermé : l'ancien ne doit pas remettre l'écran dans son mode habituel en pleine lecture du nouveau
     * (la TV se recalait, écran noir au début de l'épisode suivant).
     */
    var proprietaire: String? = null

    /** Rend la main au système (mode d'affichage habituel de la TV), si [lecture] est encore celle en cours. */
    fun resetMode(activity: Activity, lecture: String) {
        if (proprietaire != lecture) return
        proprietaire = null
        val lp = activity.window.attributes
        if (lp.preferredDisplayModeId == 0) return
        lp.preferredDisplayModeId = 0
        activity.window.attributes = lp
    }
}
