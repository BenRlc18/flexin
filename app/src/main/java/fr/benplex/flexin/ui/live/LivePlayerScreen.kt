package fr.benplex.flexin.ui.live

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.benplex.flexin.data.LiveTv
import fr.benplex.flexin.data.ensuite
import fr.benplex.flexin.data.maintenant
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Lecteur de TV en direct : flux HLS relayé par le NAS.
 * Haut/bas (ou Chaîne +/-) change de chaîne dans la catégorie ouverte, les chiffres vont à un numéro,
 * OK affiche le bandeau (chaîne, émission en cours, suivante), Retour revient à la liste.
 */
@OptIn(UnstableApi::class)
@Composable
fun LivePlayerScreen(startId: Int, onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var id by remember { mutableStateOf(startId) }
    val zap = remember { LiveTv.zapping.ifEmpty { LiveTv.chaines?.chaines.orEmpty() } }
    val chaine = zap.firstOrNull { it.id == id } ?: LiveTv.chaines?.chaines?.firstOrNull { it.id == id }
    var banner by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var buffering by remember { mutableStateOf(true) }
    var tick by remember { mutableIntStateOf(0) }
    var digits by remember { mutableStateOf("") }
    var retries by remember { mutableIntStateOf(0) }

    // En-têtes HTTP du flux (lecture directe : User-Agent, Referer demandés par la source), changés à chaque chaîne
    val http = remember { androidx.media3.datasource.DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true) }
    val player = remember {
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, http))
            )
            .build()
    }

    fun show() { banner = true; interaction++ }
    fun zapBy(d: Int) {
        if (zap.isEmpty()) return
        val i = zap.indexOfFirst { it.id == id }.coerceAtLeast(0)
        id = zap[(i + d + zap.size) % zap.size].id
    }

    // Nouvelle chaîne : on demande un flux au NAS et on le lance
    LaunchedEffect(id) {
        LiveTv.derniere = id
        error = null
        buffering = true
        retries = 0
        show()
        try {
            val flux = LiveTv.stream(id)
            http.setDefaultRequestProperties(flux.headers)
            player.setMediaItem(MediaItem.Builder().setUri(flux.url).setMimeType(MimeTypes.APPLICATION_M3U8).build())
            player.prepare()
            player.playWhenReady = true
        } catch (e: Exception) {
            error = e.message ?: "Chaîne indisponible pour le moment."
        }
        runCatching { LiveTv.loadGuide(listOf(id)) }
        tick++
    }
    LaunchedEffect(Unit) { while (true) { delay(60_000); runCatching { LiveTv.loadGuide(listOf(id)) }; tick++ } }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                // Trop de retard sur le direct, ou coupure : on relance au direct (3 essais)
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition()
                    player.prepare()
                } else if (retries < 3) {
                    // Essais espacés (1 s, 2 s, 3 s) : relancer tout de suite échouait de la même façon
                    retries++
                    val n = retries
                    scope.launch { delay(1_000L * n); player.seekToDefaultPosition(); player.prepare() }
                } else {
                    error = "Chaîne indisponible pour le moment."
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) retries = 0
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }

    // Bandeau masqué après 5 s
    LaunchedEffect(banner, interaction) { if (banner) { delay(5_000); banner = false } }
    // Numéro tapé à la télécommande : on y va 1,5 s après le dernier chiffre
    LaunchedEffect(digits) {
        if (digits.isEmpty()) return@LaunchedEffect
        delay(1_500)
        val n = digits.toIntOrNull()
        zap.firstOrNull { it.num == n }?.let { id = it.id } ?: LiveTv.chaines?.chaines?.firstOrNull { it.num == n }?.let { id = it.id }
        digits = ""
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(50); runCatching { focus.requestFocus() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val digit = when (e.key) {
                    Key.Zero, Key.NumPad0 -> 0; Key.One, Key.NumPad1 -> 1; Key.Two, Key.NumPad2 -> 2
                    Key.Three, Key.NumPad3 -> 3; Key.Four, Key.NumPad4 -> 4; Key.Five, Key.NumPad5 -> 5
                    Key.Six, Key.NumPad6 -> 6; Key.Seven, Key.NumPad7 -> 7; Key.Eight, Key.NumPad8 -> 8
                    Key.Nine, Key.NumPad9 -> 9; else -> null
                }
                if (digit != null) { if (digits.length < 4) digits += digit; show(); return@onKeyEvent true }
                when (e.key) {
                    Key.DirectionUp, Key.ChannelUp -> { zapBy(1); true }
                    Key.DirectionDown, Key.ChannelDown -> { zapBy(-1); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionLeft, Key.DirectionRight, Key.Info -> {
                        if (banner && (e.key == Key.DirectionCenter || e.key == Key.Enter)) banner = false else show()
                        true
                    }
                    Key.MediaPlayPause -> { if (player.isPlaying) player.pause() else { player.seekToDefaultPosition(); player.play() }; show(); true }
                    Key.Back, Key.Escape -> { onExit(); true }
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
                    useController = false
                    keepScreenOn = true
                    isFocusable = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (digits.isNotEmpty()) {
            Text(
                digits, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(36.dp).background(Color(0xAA000000), RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        if (buffering && error == null) {
            Text("Chargement…", color = Flex.TexteDoux, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
        }
        error?.let {
            Text(it, color = Color.White, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center).background(Color(0xCC070B14), RoundedCornerShape(10.dp)).padding(horizontal = 18.dp, vertical = 10.dp))
        }

        AnimatedVisibility(banner && chaine != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomStart)) {
            val c = chaine ?: return@AnimatedVisibility
            val g = remember(c.id, tick) { LiveTv.guideOf(c.id) }
            val now = g.maintenant()
            val next = g.ensuite()
            Box(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                    .padding(start = 48.dp, end = 48.dp, top = 60.dp, bottom = 30.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.size(64.dp).background(Color(0x22FFFFFF), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Text(c.name.take(2), color = Flex.TexteDiscret, fontSize = 14.sp)
                        c.logo?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.dp)) }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            c.num?.let { Text("$it", color = Flex.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                            Text(c.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("● EN DIRECT", color = Color(0xFFFF6B6B), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        if (now != null) {
                            Text("${heure(now.debut)} – ${heure(now.fin)} · ${now.titre}", color = Flex.Texte, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            ProgressLine(now.avancement, Modifier.width(420.dp))
                        }
                        next?.let { Text("Ensuite ${heure(it.debut)} · ${it.titre}", color = Flex.TexteDiscret, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    Text("▲ ▼  changer de chaîne", color = Flex.Separateur, fontSize = 10.sp)
                }
            }
        }
    }
}
