package fr.benplex.flexin.ui.player

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import fr.benplex.flexin.ui.components.BoutonDialogue
import fr.benplex.flexin.ui.components.ConfirmDialog
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.data.PlaybackChoices
import fr.benplex.flexin.data.TvCaps
import fr.benplex.flexin.data.MediaStream
import fr.benplex.flexin.data.audioLabel
import fr.benplex.flexin.data.channelsLabel
import fr.benplex.flexin.data.isFrench
import fr.benplex.flexin.data.Segment
import fr.benplex.flexin.data.languageName
import fr.benplex.flexin.data.sortedForDisplay
import fr.benplex.flexin.data.techBadges
import fr.benplex.flexin.data.techInfo
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.UUID

private enum class Panel { Audio, Subtitles, Quality, Info }

/** Une ligne de choix dans un panneau (piste audio, sous-titres…). */
private class Option(val label: String, val detail: String?, val selected: Boolean, val select: () -> Unit)

/**
 * Lecteur Flexin, sur le modèle du lecteur Jellyfin TV :
 * titre en haut, barre de progression + heure de fin en bas, boutons Audio / Sous-titres.
 * Lecture directe d'abord (aucune charge pour le NAS), transcodage HLS de Jellyfin si la TV ne sait pas lire
 * le fichier ou si une qualité réduite est choisie dans le profil. Position envoyée au serveur toutes les 10 s.
 */
@OptIn(UnstableApi::class, ExperimentalTvMaterial3Api::class)
@Composable
fun PlayerScreen(id: String, resume: Boolean, onExit: () -> Unit, onNext: (String, Boolean) -> Unit = { _, _ -> }, shuffle: Boolean = false, startMs: Long = -1L) {
    val api = Flexin.api
    val session = api.session
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Cette lecture prend la main sur le mode d'affichage dès son ouverture (avant la fermeture du lecteur précédent)
    val playSession = remember { UUID.randomUUID().toString().replace("-", "").also { TvCaps.proprietaire = it } }
    // Choix faits sur la fiche (qualité, piste audio) pour cette lecture ; sinon les Paramètres
    val choice = remember { PlaybackChoices.take(id) }
    // Qualité : choix de la fiche, sinon Paramètres ; « Auto » est décidé une fois la vidéo connue (selon la TV)
    var maxHeight by remember { mutableStateOf(if (choice != null) choice.maxHeight else session.qualityPref.toIntOrNull()) }
    val activity = context as? android.app.Activity
    // Piste audio choisie sur la fiche, appliquée dès que les pistes du fichier sont connues (lecture directe)
    var pendingAudio by remember { mutableStateOf(choice?.audio) }
    var method by remember { mutableStateOf(if (maxHeight != null) "Transcode" else "DirectPlay") }
    var item by remember { mutableStateOf<Item?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    var overlay by remember { mutableStateOf(true) }
    // « Laisser défiler le générique » choisi : plus d'épisode suivant automatique, le lecteur va au bout du fichier
    var generiqueLaisse by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var interaction by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var transcodeAudio by remember { mutableStateOf<Int?>(null) }
    // Séries : épisode suivant (bouton + enchaînement à la fin) ; intro / récap / générique repérés par le serveur
    var next by remember { mutableStateOf<Item?>(null) }
    // Lecture aléatoire : activable à tout moment, reste active d'un épisode à l'autre jusqu'à sa désactivation
    var shuffleOn by remember { mutableStateOf(shuffle) }
    var previous by remember { mutableStateOf<Item?>(null) }
    var segments by remember { mutableStateOf<List<Segment>>(emptyList()) }
    // Son coupé après un saut, jusqu'à la première image : sinon on entend le son avant de voir l'image
    var muted by remember { mutableStateOf(false) }
    // Chargement (démarrage, saut dans le film) : roue à la place du bouton pause
    var buffering by remember { mutableStateOf(true) }
    // Reprises après une coupure réseau (remises à zéro dès que la lecture repart)
    var reprises by remember { mutableIntStateOf(0) }
    // Apparence des sous-titres, réglée dans le panneau Sous-titres et appliquée tout de suite
    var subFond by remember { mutableIntStateOf(session.subFond.coerceIn(0, 2)) }
    var subCouleur by remember { mutableIntStateOf(session.subCouleur.coerceIn(0, SUB_COULEURS.lastIndex)) }
    var subTaille by remember { mutableIntStateOf(session.subTaille.coerceIn(SUB_TAILLE_MIN, SUB_TAILLE_MAX)) }

    val player = remember {
        val renderers = DefaultRenderersFactory(context)
            // Décodeur FFmpeg en secours pour les sons que la TV ne gère pas (DTS, TrueHD…)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(hardwareVideoFirst)
        val selector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters().apply {
                    when (session.audioPref) {
                        "fr" -> setPreferredAudioLanguage("fr")
                        "en" -> setPreferredAudioLanguage("en")
                        else -> setPreferredAudioLanguage(null) // piste marquée par défaut dans le fichier
                    }
                    when (session.subtitlePref) {
                        "fr" -> setPreferredTextLanguage("fr")
                        "off" -> setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        else -> setPreferredTextLanguage(null) // seulement les sous-titres forcés ou par défaut
                    }
                    setSelectUndeterminedTextLanguage(false)
                }
            )
        }
        selector.setParameters(
            // Lecture « tunnel » : la TV cale elle-même l'image sur le son, plus fluide en 4K HDR
            // (activée seulement si la TV la gère pour la vidéo et le son choisis)
            selector.buildUponParameters().setTunnelingEnabled(true)
        )
        // Mémoire tampon plus large : 30 s minimum, jusqu'à 2 min d'avance
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 120_000, 2_500, 5_000)
            .build()
        // Jeton Jellyfin envoyé dans l'en-tête de chaque requête (playlist, morceaux, fichier) : Jellyfin 12
        // n'accepte plus partout l'ancien « api_key » dans l'adresse (erreur ERROR_CODE_IO_BAD_HTTP_STATUS)
        val http = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(mapOf("Authorization" to api.authHeader))
            .setAllowCrossProtocolRedirects(true)
        ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .build()
            .apply {
                // Le mode d'affichage (définition + fréquence) est choisi par TvCaps avant la lecture :
                // Media3 ne demande pas de changement de fréquence de son côté
                videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
                // Images perdues dans le journal de la TV (adb logcat -s Flexin) pour repérer les saccades
                addAnalyticsListener(object : AnalyticsListener {
                    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                        Log.w("Flexin", "images perdues : $droppedFrames en $elapsedMs ms")
                    }
                    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                        Log.i("Flexin", "décodeur vidéo : $decoderName")
                    }
                    override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                        Log.i("Flexin", "décodeur audio : $decoderName")
                    }
                })
            }
    }

    fun ticks() = player.currentPosition * 10_000L
    fun show() { overlay = true; interaction++ }
    /**
     * Saut dans la vidéo : on vise une image clé (avant pour reculer, après pour avancer) pour que l'image
     * arrive tout de suite, et le son reste coupé jusqu'à la première image affichée (2,5 s au plus).
     */
    fun jump(target: Long, mode: SeekParameters = SeekParameters.CLOSEST_SYNC) {
        val t = target.coerceIn(0L, if (player.duration > 0) player.duration else Long.MAX_VALUE)
        player.setSeekParameters(mode)
        muted = true
        player.volume = 0f
        player.seekTo(t)
        position = t
        scope.launch { delay(2_500); if (muted) { muted = false; player.volume = 1f } }
    }
    fun seekBy(ms: Long) {
        jump(player.currentPosition + ms, if (ms < 0) SeekParameters.PREVIOUS_SYNC else SeekParameters.NEXT_SYNC)
        show()
    }
    // Le lecteur est arrêté avant d'ouvrir l'autre épisode : il libère le décodeur vidéo matériel, que les petits
    // appareils (Fire TV Stick) n'ont souvent qu'en un exemplaire. Le nouvel épisode restait sinon sur un écran noir.
    fun switchTo(other: Item?) { other?.let { player.stop(); onNext(it.id, shuffleOn) } }
    fun playNext() = switchTo(next)
    // Effet immédiat : le « suivant » est retiré au sort (ou redevient l'épisode suivant) sans toucher à la lecture
    fun toggleShuffle() {
        shuffleOn = !shuffleOn
        val cur = item
        if (cur?.isEpisode == true) scope.launch {
            next = runCatching { if (shuffleOn) cur.seriesId?.let { s -> api.randomEpisode(s, cur.id) } else api.nextEpisode(cur) }.getOrNull()
        }
        show()
    }
    fun playPrevious() = switchTo(previous)
    fun togglePlay() { if (player.isPlaying) player.pause() else player.play(); show() }
    fun transcode(at: Long, audioIndex: Int? = transcodeAudio) {
        method = "Transcode"
        transcodeAudio = audioIndex
        player.setMediaItem(
            MediaItem.Builder().setUri(api.transcodeUrl(id, playSession, maxHeight, audioIndex)).setMimeType(MimeTypes.APPLICATION_M3U8).build(),
            at,
        )
        player.prepare()
        player.playWhenReady = true
    }
    /** Qualité choisie dans le lecteur : null = fichier d'origine (lecture directe), sinon 1080 ou 720. */
    fun setQuality(h: Int?) {
        val at = player.currentPosition
        maxHeight = h
        if (h == null) {
            method = "DirectPlay"
            player.setMediaItem(MediaItem.fromUri(api.directStreamUrl(id)), at)
            player.prepare()
            player.playWhenReady = true
        } else transcode(at)
    }

    LaunchedEffect(id) {
        val it = runCatching { api.item(id) }.getOrNull()
        item = it
        if (choice == null && session.qualityPref == "auto") {
            maxHeight = TvCaps.autoMaxHeight(it)
            method = if (maxHeight != null) "Transcode" else "DirectPlay"
        }
        // Écran dans le mode de la vidéo : 2160p pour la 4K, fréquence calée sur le film (24, 25, 30, 60 images/s)
        val v = it?.mediaSources?.firstOrNull()?.streams?.firstOrNull { s -> s.type == "Video" }
        if (activity != null && v?.height != null) {
            val wanted = TvCaps.applyMode(activity, minOf(v.height, maxHeight ?: v.height), v.frameRate)
            // On attend que la TV ait fini de changer de mode (jusqu'à 5 s) : démarrer pendant la bascule
            // décale l'image et le son, et le lecteur perd des images le temps de se recaler
            if (wanted != null) {
                withTimeoutOrNull(5_000) { while (!TvCaps.isModeActive(activity, wanted)) delay(100) }
                delay(400)
            }
        }
        val start = when {
            startMs >= 0 -> startMs // cast : le moment exact où en était le téléphone
            resume -> (it?.userData?.positionTicks ?: 0L) / 10_000L
            else -> 0L
        }
        if (method == "Transcode") {
            // Qualité réduite : piste audio choisie selon la préférence, puisque le flux transcodé n'en garde qu'une
            val audios = it?.mediaSources?.firstOrNull()?.streams.orEmpty().filter { s -> s.type == "Audio" }
            val chosen = choice?.audio?.let { a -> audios.firstOrNull { s -> s.index == a.index } }
            val wanted = chosen ?: when (session.audioPref) {
                "fr" -> audios.firstOrNull { s -> isFrench(s.language) }
                "en" -> audios.firstOrNull { s -> s.language?.startsWith("en") == true }
                else -> null
            } ?: audios.firstOrNull { s -> s.isDefault }
            transcode(start, wanted?.index)
        } else {
            player.setMediaItem(MediaItem.fromUri(api.directStreamUrl(id)), start)
            player.prepare()
            player.playWhenReady = true
        }
        api.reportStart(id, start * 10_000L, playSession, method)
        segments = api.segments(id)
        // Lecture aléatoire : le « suivant » est un autre épisode au hasard de la série
        if (it?.isEpisode == true) next = runCatching {
            if (shuffleOn) it.seriesId?.let { s -> api.randomEpisode(s, it.id) } else api.nextEpisode(it)
        }.getOrNull()
        // Épisode précédent (pas en lecture aléatoire, où il n'y a pas d'ordre)
        if (it?.isEpisode == true) previous = runCatching { api.previousEpisode(it) }.getOrNull()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                // Coupure passagère (Wi-Fi, serveur occupé) : on reprend au même endroit, 3 essais espacés, avant de
                // conclure que le fichier n'est pas lisible. Avant, un simple raté réseau arrêtait la lecture.
                val passagere = e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                    e.errorCode == PlaybackException.ERROR_CODE_TIMEOUT ||
                    (method == "Transcode" && e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
                if (passagere && reprises < 3) {
                    reprises++
                    Log.w("Flexin", "lecture coupée (${e.errorCodeName}), reprise n° $reprises")
                    scope.launch { delay(2_000L * reprises); player.prepare(); player.playWhenReady = true }
                    return
                }
                if (method == "DirectPlay") transcode(player.currentPosition) // le fichier n'est pas lisible tel quel
                else error = "Lecture impossible : ${e.errorCodeName}"
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) { reprises = 0; error = null }
                // Fin de l'épisode : on enchaîne sur le suivant, sinon retour à la fiche
                if (state == Player.STATE_ENDED) { if (next != null) playNext() else onExit() }
            }
            override fun onRenderedFirstFrame() { if (muted) { muted = false; player.volume = 1f } }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; if (!isPlaying) overlay = true }
            override fun onTracksChanged(t: Tracks) {
                tracks = t
                val want = pendingAudio
                if (want != null && method == "DirectPlay") {
                    val groups = t.groups.filter { g -> g.type == C.TRACK_TYPE_AUDIO }
                    groups.getOrNull(want.ordinal)?.let { g ->
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0))
                            .build()
                    }
                    if (groups.isNotEmpty()) pendingAudio = null
                }
            }
        }
        player.addListener(listener)
        onDispose {
            activity?.let { a -> TvCaps.resetMode(a, playSession) }
            val pos = ticks()
            // Hors de l'écran du lecteur, qui disparaît : sinon l'arrêt n'est jamais envoyé et la position est perdue
            // Arrêt pendant le générique de fin (le bouton « Passer le générique » est apparu) : l'épisode compte comme vu,
            // et « Continuer à regarder » proposera le suivant
            val outro = segments.firstOrNull { sg -> sg.kind == Segment.Kind.Outro }
            val seen = outro != null && pos / 10_000L >= outro.start
            kotlinx.coroutines.GlobalScope.launch {
                api.reportStop(id, pos, playSession, method)
                if (seen) runCatching { api.markPlayed(id) }
            }
            player.removeListener(listener)
            player.release()
        }
    }

    // Position et durée pour la barre, rafraîchies deux fois par seconde
    LaunchedEffect(Unit) {
        var bloque = 0
        var figee = 0
        var derniere = -1L
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0L)
            // Durée du serveur : sert quand le lecteur n'en annonce aucune (flux transcodé) ou une durée fausse
            val runtime = (item?.runTimeTicks ?: 0L) / 10_000L
            buffered = player.bufferedPosition
            // Fin de fichier jamais signalée (durée annoncée un peu plus longue que la vidéo) : le lecteur attendait
            // indéfiniment sur un écran noir. Bloqué à moins de 2 s de la fin pendant 4 s : c'est fini.
            // Même chose quand le lecteur dépasse la durée annoncée (écran noir, compteur à 0:00 et secondes qui continuent)
            val auBout = duration > 0 && (position >= duration + 1_000 || (position >= duration - 2_000 && player.playbackState == Player.STATE_BUFFERING))
            val auBout2 = auBout || (runtime > 0 && position >= runtime + 3_000)
            bloque = if (auBout2) bloque + 1 else 0
            // Position figée près de la fin alors que la lecture est « en cours » : plus rien ne vient, c'est fini
            val proche = (duration > 0 && position >= duration - 15_000) || (runtime > 0 && position >= runtime - 15_000)
            val fige = proche && player.playWhenReady && position == derniere && player.playbackState != Player.STATE_IDLE
            figee = if (fige) figee + 1 else 0
            derniere = position
            if (figee == 16) { figee = 0; if (next != null) playNext() else onExit() }
            if (bloque == 6) { bloque = 0; if (next != null) playNext() else onExit() }
            delay(500)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            if (player.playbackState == Player.STATE_READY) api.reportProgress(id, ticks(), !player.isPlaying, playSession, method)
        }
    }
    // Les commandes disparaissent après 5 s sans toucher la télécommande (seulement pendant la lecture)
    LaunchedEffect(overlay, interaction, playing, panel) {
        if (overlay && playing && panel == null) { delay(5_000); overlay = false }
    }

    // Bouton « Passer l'intro / le récap / le générique » : visible les 15 premières secondes du passage
    // Calculé à part : l'écran entier n'est plus redessiné à chaque rafraîchissement de la position (2 fois par seconde)
    val skip by remember { derivedStateOf { segments.firstOrNull { sg -> position >= sg.start && position < sg.end - 1_000 && position < sg.start + 15_000 } } }
    val skipLabel = when (skip?.kind) {
        Segment.Kind.Intro -> "Passer l'intro"
        Segment.Kind.Recap -> "Passer le récap"
        Segment.Kind.Outro -> if (next != null) "Épisode suivant" else "Passer le générique"
        null -> null
    }
    fun doSkip() {
        val sg = skip ?: return
        if (sg.kind == Segment.Kind.Outro && next != null) playNext() else jump(sg.end)
    }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val skipFocus = remember { FocusRequester() }
    LaunchedEffect(overlay, panel) {
        delay(50)
        runCatching {
            if (!overlay) (if (skipLabel != null) skipFocus else rootFocus).requestFocus()
            else if (panel == null) playFocus.requestFocus()
        }
    }
    // Le bouton prend le curseur dès qu'il apparaît : un OK suffit
    LaunchedEffect(skip?.start, skip?.kind) {
        if (skip == null) return@LaunchedEffect
        delay(150)
        if (panel == null) runCatching { skipFocus.requestFocus() }
    }
    // Épisode suivant façon Netflix : le bouton se remplit en 10 s, puis l'épisode suivant démarre tout seul
    val enchaine = skip?.kind == Segment.Kind.Outro && next != null && !generiqueLaisse
    val laisserFocus = remember { FocusRequester() }
    var decompte by remember { mutableIntStateOf(0) }
    LaunchedEffect(skip?.start, enchaine) {
        decompte = 0
        if (!enchaine) return@LaunchedEffect
        while (decompte < 10_000) {
            delay(100)
            if (playing && panel == null) decompte += 100
        }
        playNext()
    }
    BackHandler(enabled = panel != null || (overlay && playing)) {
        if (panel != null) panel = null else overlay = false
    }
    // Retour traité ici, au relâchement : sinon Compose prend le premier appui pour faire sortir le focus du groupe de
    // boutons et il fallait appuyer deux fois. Ferme le panneau, sinon cache les commandes, sinon quitte le lecteur.
    var backDown by remember { mutableStateOf(false) }
    // Quitter le lecteur se confirme : un Retour de trop n'interrompt plus le film
    var arreter by remember { mutableStateOf(false) }
    fun back() {
        when {
            panel != null -> panel = null
            overlay && playing -> overlay = false
            else -> arreter = true
        }
    }
    if (arreter) {
        ConfirmDialog(
            "Arrêter la lecture ?", "Vous pourrez reprendre plus tard là où vous en êtes.",
            listOf(
                BoutonDialogue("Continuer la lecture", Icons.Filled.PlayArrow, primary = true) { arreter = false },
                BoutonDialogue("Arrêter", Icons.Filled.Stop) { arreter = false; onExit() },
            ),
            onDismiss = { arreter = false },
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Écran tactile (téléphone) : un appui affiche/masque les commandes, double appui à gauche/droite = -10 s / +30 s
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (panel == null) { if (overlay) overlay = false else show() } },
                    onDoubleTap = { o -> if (o.x < size.width / 2) seekBy(-10_000) else seekBy(30_000) },
                )
            }
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Back) {
                    // Seulement un appui commencé ici (pas le relâchement de l'appui qui a ouvert le lecteur)
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) backDown = true
                    else if (e.type == KeyEventType.KeyUp && backDown) { backDown = false; back() }
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.MediaPlayPause -> { togglePlay(); true }
                    Key.MediaPlay -> { player.play(); show(); true }
                    Key.MediaPause -> { player.pause(); show(); true }
                    Key.MediaFastForward -> { seekBy(30_000); true }
                    Key.MediaRewind -> { seekBy(-10_000); true }
                    else -> { interaction++; false }
                }
            }
            .focusRequester(rootFocus)
            .onKeyEvent { e ->
                // Commandes cachées : OK = pause, gauche/droite = -10 s / +30 s, haut/bas = afficher les commandes
                if (overlay || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (skip != null) doSkip() else togglePlay(); true }
                    Key.DirectionLeft -> { if (enchaine) runCatching { laisserFocus.requestFocus() } else seekBy(-10_000); true }
                    Key.DirectionRight -> { seekBy(30_000); true }
                    Key.DirectionUp, Key.DirectionDown -> { show(); true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                    useController = false // les commandes sont dessinées en Compose par-dessus
                    keepScreenOn = true
                    isFocusable = false
                }
            },
            update = { v -> v.subtitleView?.let { appliquerStyle(it, subFond, subCouleur, subTaille) } },
            modifier = Modifier.fillMaxSize(),
        )

        AnimatedVisibility(overlay, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                TopInfo(item, Modifier.align(Alignment.TopStart))
                Controls(
                    position = position, duration = duration, buffered = buffered, playing = playing, loading = buffering,
                    playFocus = playFocus,
                    onSeek = ::seekBy, onTogglePlay = ::togglePlay,
                    onSeekTo = { t -> jump(t); show() }, onActivity = ::show,
                    onAudio = { panel = Panel.Audio }, onSubtitles = { panel = Panel.Subtitles }, onInfo = { panel = Panel.Info },
                    onQuality = { panel = Panel.Quality }, onNext = if (next != null) ::playNext else null,
                    shuffle = shuffleOn, onShuffle = if (item?.isEpisode == true) ::toggleShuffle else null,
                    onPrevious = if (previous != null && !shuffleOn) ::playPrevious else null,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
        }

        AnimatedVisibility(
            panel != null,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            val p = panel ?: return@AnimatedVisibility
            when (p) {
                Panel.Audio -> OptionsPanel("Audio", audioOptions(player, tracks, item, method, transcodeAudio) { idx -> transcode(player.currentPosition, idx) }) { panel = null }
                Panel.Subtitles -> SubtitlesPanel(
                    subtitleOptions(player, tracks, method), subFond, subCouleur, subTaille,
                    onFond = { subFond = it; session.subFond = it },
                    onCouleur = { subCouleur = it; session.subCouleur = it },
                    onTaille = { subTaille = it; session.subTaille = it },
                ) { panel = null }
                Panel.Quality -> OptionsPanel("Qualité", qualityOptions(item, if (method == "DirectPlay") null else maxHeight, ::setQuality)) { panel = null }
                Panel.Info -> InfoPanel(item, player, method)
            }
        }

        // Façon Netflix : bouton en bas à droite ; OK le déclenche même quand les commandes sont cachées
        AnimatedVisibility(
            skipLabel != null && panel == null,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = if (overlay) 150.dp else 48.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                // À gauche de « Épisode suivant » : annule l'enchaînement, le lecteur va au bout de l'épisode ou du film
                if (enchaine) {
                    SkipButton(
                        "Laisser défiler le générique", null,
                        Modifier.focusRequester(laisserFocus).onPreviewKeyEvent { e ->
                            if (e.key == Key.DirectionRight && e.type == KeyEventType.KeyDown) { runCatching { skipFocus.requestFocus() }; true } else false
                        },
                        icon = false,
                    ) { generiqueLaisse = true; overlay = false; runCatching { skipFocus.requestFocus() } }
                }
                SkipButton(skipLabel ?: "", if (enchaine) decompte / 10_000f else null, Modifier.focusRequester(skipFocus), onClick = ::doSkip)
            }
        }

        error?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center)) }
    }
}

// --- Haut : titre, épisode, heure ---

@Composable
private fun TopInfo(item: Item?, modifier: Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
            .padding(horizontal = 48.dp, vertical = 28.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            if (item?.isEpisode == true) {
                Text(item.seriesName ?: "", color = Flex.TexteDoux, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "S${item.seasonNumber ?: "?"} · É${item.number ?: "?"} — ${item.name}",
                    color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(item?.name ?: "", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                item?.year?.let { Text("$it", color = Flex.TexteDoux, fontSize = 12.sp) }
            }
        }
        val now = Calendar.getInstance()
        Text("%02d:%02d".format(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE)), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

// --- Bas : barre de progression, temps, heure de fin et boutons ---

@Composable
private fun Controls(
    position: Long, duration: Long, buffered: Long, playing: Boolean, loading: Boolean,
    playFocus: FocusRequester,
    onSeek: (Long) -> Unit, onSeekTo: (Long) -> Unit, onActivity: () -> Unit, onTogglePlay: () -> Unit,
    onAudio: () -> Unit, onSubtitles: () -> Unit, onInfo: () -> Unit,
    onQuality: () -> Unit, onNext: (() -> Unit)?, onPrevious: (() -> Unit)?,
    shuffle: Boolean, onShuffle: (() -> Unit)?,
    modifier: Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
            .padding(start = 48.dp, end = 48.dp, top = 60.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SeekBar(position, duration, buffered, onSeek, onSeekTo, onActivity)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatTime(position), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (duration > 0) {
                val end = Calendar.getInstance().apply { add(Calendar.MILLISECOND, (duration - position).toInt()) }
                Text(
                    "−${formatTime(duration - position)}  ·  Fin à %02d:%02d".format(end.get(Calendar.HOUR_OF_DAY), end.get(Calendar.MINUTE)),
                    color = Flex.TexteDoux, fontSize = 12.sp,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Filled.Replay10, { onSeek(-10_000) })
            RoundButton(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, onTogglePlay, Modifier.focusRequester(playFocus), big = true, loading = loading)
            RoundButton(Icons.Filled.Forward30, { onSeek(30_000) })
            onPrevious?.let { ChipButton("Précédent", Icons.Filled.SkipPrevious, it) }
            onNext?.let { ChipButton("Suivant", Icons.Filled.SkipNext, it) }
            onShuffle?.let { ChipButton("Aléatoire", Icons.Filled.Shuffle, it, active = shuffle) }
            Spacer(Modifier.weight(1f))
            ChipButton("Audio", Icons.Filled.MusicNote, onAudio)
            ChipButton("Sous-titres", Icons.Filled.Subtitles, onSubtitles)
            ChipButton("Qualité", Icons.Filled.HighQuality, onQuality)
        }
    }
}

/** Temps pour parcourir tout le film en gardant la flèche appuyée, une fois lancé à pleine vitesse. */
private const val SCRUB_FILM_MS = 8_000L
/** Temps d'appui avant d'atteindre la pleine vitesse (démarrage doux pour viser précisément). */
private const val SCRUB_RAMP_MS = 2_500L
/** Vitesse minimale : 30 s de film par seconde d'appui. */
private const val SCRUB_MIN_RATE = 30L
/** Le film saute à la position visée après ce délai sans appui (ou tout de suite avec OK). */
private const val SCRUB_COMMIT_MS = 700L

/**
 * Barre de progression façon YouTube : un point qu'on déplace, la vidéo ne saute qu'une fois le point posé.
 * - Un appui : le point avance de 30 s ou recule de 10 s ; plusieurs appuis rapides s'additionnent.
 * - Flèche maintenue : le point file, d'abord doucement puis jusqu'à traverser tout le film en 8 s (quelle que soit
 *   sa durée : un film de 3 h se parcourt aussi vite qu'un épisode).
 * - Le film saute 0,7 s après le dernier appui, ou tout de suite avec OK. Bulle avec l'heure visée et l'écart.
 */
@Composable
private fun SeekBar(
    position: Long, duration: Long, buffered: Long,
    onSeek: (Long) -> Unit, onSeekTo: (Long) -> Unit, onActivity: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Long?>(null) }   // position du point, tant que le saut n'est pas fait
    var dir by remember { mutableIntStateOf(0) }
    var holding by remember { mutableStateOf(false) }
    var holdStart by remember { mutableLongStateOf(0L) }
    var last by remember { mutableLongStateOf(0L) }
    var release by remember { mutableIntStateOf(0) }
    fun commit() { scrub?.let { onSeekTo(it) }; scrub = null; holding = false }
    LaunchedEffect(release) { if (release > 0 && scrub != null) { delay(SCRUB_COMMIT_MS); commit() } }

    val shown = scrub ?: position
    val frac = if (duration > 0) (shown.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val played = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val buf = if (duration > 0) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Bulle « 1:02:35 · +4:10 » au-dessus du point
        BoxWithConstraints(Modifier.fillMaxWidth().height(24.dp)) {
            val s = scrub
            if (s != null) {
                val x = (maxWidth * frac - 60.dp).coerceIn(0.dp, maxWidth - 120.dp)
                val ecart = s - position
                Box(
                    Modifier.offset(x = x).width(120.dp).height(24.dp).background(Color(0xF2FFFFFF), RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (if (holding) (if (dir > 0) "▶▶ " else "◀◀ ") else "") + formatTime(s) + "  " + (if (ecart >= 0) "+" else "−") + formatTime(kotlin.math.abs(ecart)),
                        color = Flex.Fond, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                // Écran tactile : toucher ou faire glisser la barre déplace le point, le film saute au lever du doigt
                .pointerInput(duration) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        fun at(x: Float) { if (duration > 0) { scrub = (x / size.width * duration).toLong().coerceIn(0L, duration); onActivity() } }
                        at(down.position.x)
                        do {
                            val ev = awaitPointerEvent()
                            ev.changes.firstOrNull()?.let { c -> if (c.pressed) { at(c.position.x); c.consume() } }
                        } while (ev.changes.any { it.pressed })
                        commit()
                    }
                }
                .onFocusChanged { focused = it.isFocused; if (!it.isFocused && scrub != null) commit() }
                .onKeyEvent { e ->
                    val ne = e.nativeKeyEvent
                    if (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter) {
                        // OK : saut immédiat à la position du point
                        if (scrub == null) return@onKeyEvent false
                        if (e.type == KeyEventType.KeyDown) commit()
                        return@onKeyEvent true
                    }
                    val d = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
                    if (d == 0 || duration <= 0) return@onKeyEvent d != 0
                    when (e.type) {
                        KeyEventType.KeyDown -> {
                            if (ne.repeatCount == 0 || d != dir) {
                                dir = d; holdStart = ne.eventTime; last = ne.eventTime; holding = false
                                scrub = ((scrub ?: position) + if (d > 0) 30_000L else -10_000L).coerceIn(0L, duration)
                            } else {
                                // Flèche maintenue : vitesse qui monte doucement, puis tout le film en SCRUB_FILM_MS
                                holding = true
                                val dt = (ne.eventTime - last).coerceIn(0L, 250L)
                                last = ne.eventTime
                                val r = ((ne.eventTime - holdStart).toFloat() / SCRUB_RAMP_MS).coerceIn(0f, 1f)
                                val rate = maxOf(SCRUB_MIN_RATE.toFloat(), duration.toFloat() / SCRUB_FILM_MS * r * r)
                                scrub = ((scrub ?: position) + (d * rate * dt).toLong()).coerceIn(0L, duration)
                            }
                            onActivity()
                            true
                        }
                        KeyEventType.KeyUp -> { holding = false; release++; true }
                        else -> false
                    }
                }
                .focusable(),
            contentAlignment = Alignment.CenterStart,
        ) {
            val h = if (focused) 6.dp else 4.dp
            Box(Modifier.fillMaxWidth().height(h).background(Color(0x40FFFFFF), RoundedCornerShape(4.dp)))
            Box(Modifier.fillMaxWidth(buf).height(h).background(Color(0x66FFFFFF), RoundedCornerShape(4.dp)))
            Box(Modifier.fillMaxWidth(played).height(h).background(Flex.Accent, RoundedCornerShape(4.dp)))
            // Le point : visible quand la barre a le focus, plus gros pendant le déplacement
            if (focused) {
                val d = if (scrub != null) 18.dp else 14.dp
                Box(
                    Modifier
                        .offset(x = (maxWidth * frac - d / 2).coerceIn(0.dp, maxWidth - d))
                        .size(d)
                        .background(Color.White, CircleShape)
                        .border(3.dp, Color(0x55000000), CircleShape),
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun RoundButton(icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, big: Boolean = false, loading: Boolean = false) {
    // Translucide comme les autres boutons : seul le bouton sous le curseur devient blanc
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x29FFFFFF),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Flex.Fond,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.12f),
        modifier = modifier.size(if (big) 46.dp else 36.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loading) Spinner(Modifier.size(if (big) 22.dp else 18.dp))
            else Icon(icon, contentDescription = null, modifier = Modifier.size(if (big) 24.dp else 19.dp))
        }
    }
}

/** Roue de chargement, de la couleur du contenu du bouton (blanc, ou sombre quand le bouton a le focus). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Spinner(modifier: Modifier) {
    val color = androidx.tv.material3.LocalContentColor.current
    val angle by rememberInfiniteTransition(label = "chargement").animateFloat(
        0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "angle",
    )
    Canvas(modifier.rotate(angle)) {
        drawArc(color.copy(alpha = 0.25f), 0f, 360f, false, style = Stroke(size.minDimension / 9f))
        drawArc(color, 0f, 100f, false, style = Stroke(size.minDimension / 9f, cap = StrokeCap.Round))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChipButton(label: String, icon: ImageVector, onClick: () -> Unit, active: Boolean = false) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (active) Flex.Accent else Color(0x29FFFFFF), contentColor = if (active) Flex.Fond else Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}

// --- Panneaux de droite ---

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun OptionsPanel(title: String, options: List<Option>, close: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(options.size) { delay(80); runCatching { focus.requestFocus() } }
    PanelFrame(title) {
        if (options.isEmpty()) {
            Text("Aucune piste disponible", color = Flex.TexteDiscret, fontSize = 12.sp)
            return@PanelFrame
        }
        val first = options.indexOfFirst { it.selected }.coerceAtLeast(0)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(options) { i, o ->
                Surface(
                    onClick = { o.select(); close() },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (o.selected) Color(0x26FFFFFF) else Color.Transparent, contentColor = Color.White,
                        focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                    modifier = Modifier.fillMaxWidth().then(if (i == first) Modifier.focusRequester(focus) else Modifier),
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(o.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            o.detail?.let { Text(it, fontSize = 10.sp) }
                        }
                        if (o.selected) Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

// --- Sous-titres : pistes + apparence (fond, couleur, taille), visible tout de suite derrière le panneau ---

private val SUB_COULEURS = listOf("Blanc" to Color.White, "Jaune" to Color(0xFFFFE14D), "Cyan" to Color(0xFF7FE6FF), "Vert" to Color(0xFF9CFF8A))
private val SUB_FONDS = listOf("Sans fond", "Fond léger", "Fond noir")
private const val SUB_TAILLE_MIN = 50
private const val SUB_TAILLE_MAX = 200

@OptIn(UnstableApi::class)
private fun appliquerStyle(v: SubtitleView, fond: Int, couleur: Int, taille: Int) {
    val fg = SUB_COULEURS.getOrElse(couleur) { SUB_COULEURS[0] }.second.toArgb()
    val bg = when (fond) { 2 -> 0xFF000000.toInt(); 1 -> 0x99000000.toInt(); else -> 0 }
    // Sans fond : contour noir pour rester lisible sur une image claire
    v.setStyle(CaptionStyleCompat(fg, bg, 0, if (fond == 0) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE, 0xFF000000.toInt(), null))
    v.setApplyEmbeddedFontSizes(false)
    v.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * taille / 100f)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SubtitlesPanel(
    options: List<Option>, fond: Int, couleur: Int, taille: Int,
    onFond: (Int) -> Unit, onCouleur: (Int) -> Unit, onTaille: (Int) -> Unit, close: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { focus.requestFocus() } }
    val first = options.indexOfFirst { it.selected }.coerceAtLeast(0)
    PanelFrame("Sous-titres") {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(options) { i, o ->
                PanelRow(o.label, o.detail, o.selected, { o.select(); close() }, if (i == first) Modifier.focusRequester(focus) else Modifier)
            }
            item { Text("Apparence", color = Flex.TexteDiscret, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, start = 4.dp)) }
            item { PanelRow(SUB_FONDS[fond], "Appuie pour changer", false, { onFond((fond + 1) % SUB_FONDS.size) }) }
            item {
                PanelRow(SUB_COULEURS[couleur].first, "Couleur du texte · appuie pour changer", false, { onCouleur((couleur + 1) % SUB_COULEURS.size) }) {
                    Box(Modifier.size(16.dp).background(SUB_COULEURS[couleur].second, CircleShape).border(1.dp, Color(0x66000000), CircleShape))
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallKey("−", taille > SUB_TAILLE_MIN) { onTaille((taille - 10).coerceAtLeast(SUB_TAILLE_MIN)) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Taille $taille %", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("− / + : effet immédiat", color = Flex.TexteDiscret, fontSize = 10.sp)
                    }
                    SmallKey("+", taille < SUB_TAILLE_MAX) { onTaille((taille + 10).coerceAtMost(SUB_TAILLE_MAX)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PanelRow(label: String, detail: String?, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color(0x26FFFFFF) else Color.Transparent, contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        modifier = Modifier.fillMaxWidth().then(modifier),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                detail?.let { Text(it, fontSize = 10.sp) }
            }
            trailing?.invoke()
            if (selected) Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SmallKey(label: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        // Jamais désactivé (le focus sauterait ailleurs) : juste estompé à la taille mini / maxi
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x29FFFFFF), contentColor = if (enabled) Color.White else Color(0x66FFFFFF),
            focusedContainerColor = Color.White, focusedContentColor = if (enabled) Flex.Fond else Color(0x66101626),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        modifier = Modifier.size(42.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
    }
}

@OptIn(UnstableApi::class, ExperimentalTvMaterial3Api::class)
@Composable
private fun InfoPanel(item: Item?, player: ExoPlayer, method: String) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { focus.requestFocus() } }
    val info = item?.let(::techInfo)
    val v = player.videoFormat
    val a = player.audioFormat
    PanelFrame("Infos") {
        // Carte focalisable pour garder la télécommande dans le panneau (Retour le ferme)
        Surface(
            onClick = {},
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent, focusedContainerColor = Color(0x14FFFFFF),
                contentColor = Color.White, focusedContentColor = Color.White,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        ) {
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InfoRow("Lecture", if (method == "DirectPlay") "Directe : fichier d'origine" else "Transcodage par le serveur")
                item?.let { InfoRow("Qualité", techBadges(it).joinToString(" · ").ifEmpty { "—" }) }
                InfoRow("Vidéo lue", v?.let { f -> listOfNotNull(
                    if (f.width > 0) "${f.width}×${f.height}" else null,
                    mimeLabel(f.sampleMimeType),
                    f.frameRate.takeIf { r -> r > 0 }?.let { r -> "%.3g i/s".format(r) },
                ).joinToString(" · ") } ?: "—")
                InfoRow("Audio lu", a?.let { f -> formatAudio(f) } ?: "—")
                info?.video?.let { InfoRow("Fichier vidéo", it) }
                info?.file?.let { InfoRow("Fichier", it) }
            }
        }
    }
}

@Composable
private fun PanelFrame(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxHeight()
            .width(380.dp)
            .background(Color(0xF0101626))
            .padding(horizontal = 22.dp, vertical = 30.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column {
        Text(label, color = Flex.TexteDiscret, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = Flex.Texte, fontSize = 12.sp)
    }
}

// --- Pistes ---

@OptIn(UnstableApi::class)
private fun audioOptions(player: ExoPlayer, tracks: Tracks, item: Item?, method: String, transcodeAudio: Int?, reloadWith: (Int) -> Unit): List<Option> {
    if (method == "Transcode") {
        // Le flux transcodé ne contient qu'une piste : changer de piste = relancer le transcodage avec la bonne
        val streams = item?.mediaSources?.firstOrNull()?.streams.orEmpty().filter { it.type == "Audio" }.sortedForDisplay()
        val current = transcodeAudio ?: streams.firstOrNull { it.isDefault }?.index
        return streams.map { s: MediaStream -> Option(audioLabel(s), null, s.index == current) { reloadWith(s.index) } }
    }
    val opts = mutableListOf<Pair<Format, Option>>()
    for (g in tracks.groups) {
        if (g.type != C.TRACK_TYPE_AUDIO) continue
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            opts += f to Option(trackTitle(f), formatAudio(f), g.isTrackSelected(i)) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
            }
        }
    }
    return opts.sortedWith(compareBy({ !isFrench(it.first.language) }, { !it.second.selected })).map { it.second }
}

@OptIn(UnstableApi::class)
private fun subtitleOptions(player: ExoPlayer, tracks: Tracks, method: String): List<Option> {
    val off = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    val list = mutableListOf<Pair<Format, Option>>()
    for (g in tracks.groups) {
        if (g.type != C.TRACK_TYPE_TEXT) continue
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            val forced = (f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0 || f.label?.contains("forc", true) == true
            list += f to Option(trackTitle(f), listOfNotNull("Forcés".takeIf { forced }, mimeLabel(f.sampleMimeType)).joinToString(" · ").ifEmpty { null }, !off && g.isTrackSelected(i)) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
            }
        }
    }
    val none = Option("Désactivés", if (method == "Transcode" && list.isEmpty()) "Pas de sous-titres en mode transcodage" else null, off || list.none { it.second.selected }) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
    }
    return listOf(none) + list.sortedWith(compareBy({ !isFrench(it.first.language) }, { it.second.label })).map { it.second }
}

/** Qualités proposées : fichier d'origine, puis 1080p / 720p transcodés (seulement si plus petites que l'origine). */
private fun qualityOptions(item: Item?, current: Int?, select: (Int?) -> Unit): List<Option> {
    val h = item?.mediaSources?.firstOrNull()?.streams?.firstOrNull { it.type == "Video" }?.height
    val origin = when { h == null -> "Fichier d'origine"; h >= 2000 -> "4K"; h >= 1000 -> "1080p"; h >= 700 -> "720p"; else -> "${h}p" }
    return listOf(Option("Originale", "$origin · lecture directe, meilleure qualité", current == null) { select(null) }) +
        listOf(1080 to "Full HD · transcodée par le serveur", 720 to "HD · pour une connexion lente")
            .filter { (q, _) -> h == null || q < h }
            .map { (q, d) -> Option("${q}p", d, current == q) { select(q) } }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SkipButton(label: String, progression: Float?, modifier: Modifier, icon: Boolean = true, onClick: () -> Unit) {
    val forme = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(forme),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
        // Transparent au repos (simple liseré), blanc quand on est dessus
        border = ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xB3FFFFFF)), shape = forme),
            focusedBorder = androidx.tv.material3.Border.None,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        Box {
            // Remplissage du compte à rebours avant l'épisode suivant
            if (progression != null) {
                Box(Modifier.matchParentSize()) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth(progression.coerceIn(0f, 1f))
                            .background(Flex.Accent.copy(alpha = 0.5f))
                    )
                }
            }
            Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (icon) Icon(Icons.Filled.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Titre d'une piste : nom de la piste dans le fichier s'il existe, sinon la langue. */
private fun trackTitle(f: Format): String {
    val lang = languageName(f.language)
    val label = f.label?.takeIf { it.isNotBlank() }
    return if (label == null) lang else if (label.contains(lang, true)) label else "$lang — $label"
}

@OptIn(UnstableApi::class)
private fun formatAudio(f: Format): String = listOfNotNull(
    mimeLabel(f.sampleMimeType),
    channelsLabel(f.channelCount.takeIf { it > 0 }),
    f.sampleRate.takeIf { it > 0 }?.let { "${it / 1000} kHz" },
).joinToString(" · ")

private fun mimeLabel(mime: String?): String? = when (mime) {
    null -> null
    MimeTypes.VIDEO_H265 -> "HEVC"
    MimeTypes.VIDEO_H264 -> "H.264"
    MimeTypes.VIDEO_AV1 -> "AV1"
    MimeTypes.VIDEO_VP9 -> "VP9"
    MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
    MimeTypes.AUDIO_TRUEHD -> "TrueHD"
    MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital+ Atmos"
    MimeTypes.AUDIO_E_AC3 -> "Dolby Digital+"
    MimeTypes.AUDIO_AC3 -> "Dolby Digital"
    MimeTypes.AUDIO_DTS -> "DTS"
    MimeTypes.AUDIO_DTS_HD -> "DTS-HD"
    MimeTypes.AUDIO_DTS_X -> "DTS:X"
    MimeTypes.AUDIO_AAC -> "AAC"
    MimeTypes.AUDIO_FLAC -> "FLAC"
    MimeTypes.AUDIO_OPUS -> "Opus"
    MimeTypes.TEXT_SSA -> "ASS"
    MimeTypes.APPLICATION_SUBRIP -> "SRT"
    MimeTypes.APPLICATION_PGS -> "PGS"
    MimeTypes.APPLICATION_VOBSUB -> "VobSub"
    MimeTypes.TEXT_VTT -> "WebVTT"
    else -> mime.substringAfter('/').uppercase()
}

private fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * Décodeurs vidéo matériels seulement, quand la TV en a un.
 * Les IMAX plein cadre ont une hauteur inhabituelle (3840×2024, 2020, 2072…) : le décodeur matériel de la TV
 * la déclare souvent « non gérée » alors qu'il la lit très bien, et Media3 passait alors le décodeur logiciel
 * devant — trop lent pour de la 4K HDR, d'où les saccades. Le son garde le choix habituel (FFmpeg compris).
 */
@OptIn(UnstableApi::class)
private val hardwareVideoFirst = MediaCodecSelector { mime, secure, tunneling ->
    val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
    if (!MimeTypes.isVideo(mime)) return@MediaCodecSelector all
    val hardware = all.filter { it.hardwareAccelerated && !it.softwareOnly }
    hardware.ifEmpty { all }
}
