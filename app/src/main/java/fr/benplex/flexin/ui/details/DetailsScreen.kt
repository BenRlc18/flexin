package fr.benplex.flexin.ui.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.foundation.layout.wrapContentWidth
import fr.benplex.flexin.data.AudioOption
import fr.benplex.flexin.data.PlaybackChoice
import fr.benplex.flexin.data.PlaybackChoices
import fr.benplex.flexin.data.audioOptions
import fr.benplex.flexin.data.isFrench
import fr.benplex.flexin.data.qualityOptions
import fr.benplex.flexin.data.TvCaps
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.data.formatMinutes
import fr.benplex.flexin.data.techBadges
import fr.benplex.flexin.data.techInfo
import fr.benplex.flexin.ui.components.AnimatedBackdrop
import fr.benplex.flexin.ui.components.MetaRow
import fr.benplex.flexin.ui.components.BackButton
import fr.benplex.flexin.ui.components.PillButton
import fr.benplex.flexin.ui.components.PosterCard
import fr.benplex.flexin.ui.components.RowTitle
import fr.benplex.flexin.ui.components.Scrims
import fr.benplex.flexin.ui.components.TechBadges
import fr.benplex.flexin.ui.components.TitleOrLogo
import fr.benplex.flexin.ui.components.WideCard
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DetailsScreen(id: String, openDetails: (String) -> Unit, play: (String, Boolean) -> Unit, onBack: () -> Unit, playShuffle: (String) -> Unit = {}) {
    val api = Flexin.api
    val scope = rememberCoroutineScope()
    var item by remember { mutableStateOf<Item?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var seasons by remember { mutableStateOf<List<Item>>(emptyList()) }
    var season by remember { mutableStateOf<Item?>(null) }
    var episodes by remember { mutableStateOf<List<Item>>(emptyList()) }
    var similar by remember { mutableStateOf<List<Item>>(emptyList()) }
    var nextEpisode by remember { mutableStateOf<Item?>(null) }
    val playFocus = remember { FocusRequester() }

    LaunchedEffect(id) {
        try {
            val it = api.item(id)
            item = it
            if (it.isSeries) {
                seasons = api.seasons(it.id).distinctBy { s -> s.id }
                season = seasons.firstOrNull { s -> (s.userData?.unplayedCount ?: 0) > 0 } ?: seasons.firstOrNull()
            }
            similar = runCatching { api.similar(id) }.getOrDefault(emptyList()).distinctBy { s -> s.id }.filter { s -> s.id != id }
        } catch (e: Exception) {
            error = e.message
        }
    }
    LaunchedEffect(season?.id) {
        val s = season ?: return@LaunchedEffect
        val series = item ?: return@LaunchedEffect
        episodes = runCatching { api.episodes(series.id, s.id) }.getOrDefault(emptyList()).distinctBy { it.id }
        nextEpisode = episodes.firstOrNull { (it.userData?.positionTicks ?: 0) > 0 } ?: episodes.firstOrNull { it.userData?.played != true }
            ?: episodes.firstOrNull()
    }
    LaunchedEffect(item != null) {
        if (item != null) { delay(80); runCatching { playFocus.requestFocus() } }
    }

    val it = item
    Box(Modifier.fillMaxSize()) {
        AnimatedBackdrop(it?.let { api.backdrop(it) }, Modifier.fillMaxSize())
        Scrims()
        if (error != null) Text("Erreur : $error", color = Color(0xFFFF9A9A), modifier = Modifier.padding(48.dp))
        if (it == null) return@Box

        // Défilement : rien ne bouge tant que l'élément choisi est déjà entièrement à l'écran (flèche ↔ Lecture) ;
        // plus bas, la rangée choisie remonte en haut. Les rangées gardent leur défilement horizontal habituel.
        val rowScroll = LocalBringIntoViewSpec.current
        val density = LocalDensity.current
        val pageScroll = remember(density) { scrollOnlyIfHidden(with(density) { 38.dp.toPx() }) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides pageScroll) {
        LazyColumn(
            contentPadding = PaddingValues(top = 14.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item { BackButton(onBack, Modifier.padding(start = 42.dp)) }
            item {
                Column(Modifier.padding(start = 48.dp).width(470.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TitleOrLogo(api.logo(it), it.name)
                    val end = it.minutes?.takeIf { m -> m > 0 && !it.isSeries }?.let { m ->
                        val left = m - (it.userData?.positionTicks ?: 0L) / 600_000_000L
                        val c = Calendar.getInstance().apply { add(Calendar.MINUTE, left.toInt()) }
                        "Fin à %02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
                    }
                    MetaRow(it, extra = end ?: it.childCount?.takeIf { _ -> it.isSeries }?.let { n -> "$n saison${if (n > 1) "s" else ""}" })
                    TechBadges(techBadges(it))
                    it.overview?.let { o ->
                        Text(o, style = MaterialTheme.typography.bodyLarge, color = Flex.TexteDoux, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(2.dp))
                    val target = if (it.isSeries) nextEpisode else it
                    // Pour une série, les pistes et la qualité sont celles de l'épisode à lancer (chargé à part)
                    var targetFull by remember { mutableStateOf<Item?>(null) }
                    LaunchedEffect(target?.id) {
                        targetFull = when {
                            target == null -> null
                            target.mediaSources.isNotEmpty() -> target
                            else -> runCatching { api.item(target.id) }.getOrNull()
                        }
                    }
                    val qualities = remember(targetFull) { targetFull?.let(::qualityOptions).orEmpty() }
                    val audios = remember(targetFull) { targetFull?.let(::audioOptions).orEmpty() }
                    // Choix de départ : les préférences des Paramètres
                    var qualityIdx by remember(qualities) {
                        val pref = if (api.session.qualityPref == "auto") TvCaps.autoMaxHeight(targetFull)?.toString() else api.session.qualityPref
                        mutableStateOf(qualities.indexOfFirst { q -> q.maxHeight?.toString() == pref }.coerceAtLeast(0))
                    }
                    var audioIdx by remember(audios) {
                        val streams = targetFull?.mediaSources?.firstOrNull()?.streams.orEmpty()
                        val lang = { o: AudioOption -> streams.firstOrNull { s -> s.index == o.index }?.language }
                        val pref = when (api.session.audioPref) {
                            "fr" -> audios.indexOfFirst { o -> isFrench(lang(o)) }
                            "en" -> audios.indexOfFirst { o -> lang(o)?.startsWith("en") == true }
                            else -> -1
                        }
                        val default = audios.indexOfFirst { o -> streams.firstOrNull { s -> s.index == o.index }?.isDefault == true }
                        mutableStateOf(if (pref >= 0) pref else default.coerceAtLeast(0))
                    }
                    fun launch(t: Item, resume: Boolean) {
                        // Qualité et piste choisies ici : valables pour cette lecture seulement
                        PlaybackChoices.pending = PlaybackChoice(
                            t.id, qualities.getOrNull(qualityIdx)?.maxHeight, audios.getOrNull(audioIdx),
                        ).takeIf { targetFull?.id == t.id }
                        play(t.id, resume)
                    }

                    // Lecture, puis les choix en un clic (chaque OK passe au choix suivant), puis les petits boutons
                    Row(
                        Modifier.wrapContentWidth(Alignment.Start, unbounded = true),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val pos = target?.userData?.positionTicks ?: 0L
                        val label = when {
                            it.isSeries && target != null -> (if (pos > 0) "Reprendre " else "Lecture ") +
                                "S${target.seasonNumber} · É${target.number}"
                            pos > 0 -> "Reprendre"
                            else -> "Lecture"
                        }
                        PillButton(
                            label, Icons.Filled.PlayArrow, { target?.let { t -> launch(t, true) } },
                            Modifier.focusRequester(playFocus), primary = true,
                        )
                        if (qualities.size > 1) {
                            PillButton("Qualité : ${qualities[qualityIdx].label}  ›", Icons.Filled.HighQuality, {
                                qualityIdx = (qualityIdx + 1) % qualities.size
                            })
                        }
                        if (audios.size > 1) {
                            PillButton("Audio : ${audios[audioIdx].label}  ›", Icons.AutoMirrored.Filled.VolumeUp, {
                                audioIdx = (audioIdx + 1) % audios.size
                            })
                        }
                        if (pos > 0 && target != null) {
                            PillButton(null, Icons.Filled.Replay, { launch(target, false) })
                        }
                        // Séries : un épisode au hasard, puis un autre au hasard à la fin, et ainsi de suite
                        if (it.isSeries) {
                            PillButton("Aléatoire", Icons.Filled.Shuffle, {
                                scope.launch { runCatching { api.randomEpisode(it.id) }.getOrNull()?.let { ep -> playShuffle(ep.id) } }
                            })
                        }
                        val trailer = it.remoteTrailers.firstNotNullOfOrNull { t -> t.url?.takeIf { u -> u.startsWith("http") } }
                        if (trailer != null) {
                            val ctx = androidx.compose.ui.platform.LocalContext.current
                            PillButton("Bande-annonce", Icons.Filled.PlayArrow, {
                                runCatching {
                                    ctx.startActivity(
                                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(trailer))
                                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            })
                        }
                        var fav by remember(it.id) { mutableStateOf(it.userData?.isFavorite == true) }
                        PillButton(null, if (fav) Icons.Filled.Check else Icons.Filled.Add, {
                            fav = !fav
                            scope.launch { runCatching { api.setFavorite(it.id, fav) } }
                        })
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }

            if (it.isSeries && seasons.isNotEmpty()) {
                item {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides rowScroll) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 48.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.focusRestorer(),
                    ) {
                        items(seasons, key = { s -> s.id }) { s ->
                            val sel = s.id == season?.id
                            Surface(
                                onClick = { season = s },
                                shape = ClickableSurfaceDefaults.shape(CircleShape),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = if (sel) Color(0x33FFFFFF) else Color(0x14FFFFFF),
                                    contentColor = if (sel) Color.White else Flex.TexteDoux,
                                    focusedContainerColor = Color.White,
                                    focusedContentColor = Flex.Fond,
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
                            ) {
                                Text(
                                    s.name, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                    }
                }
                item {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides rowScroll) {
                    // Rangée recréée à chaque saison : sa mémoire de sélection ne doit pas viser un épisode d'une autre saison
                    androidx.compose.runtime.key(season?.id) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.focusRestorer(),
                    ) {
                        items(episodes, key = { e -> e.id }) { e ->
                            WideCard(
                                url = api.thumb(e),
                                title = "${e.number ?: ""}. ${e.name}",
                                subtitle = listOfNotNull(e.minutes?.let { m -> formatMinutes(m) }, if (e.userData?.played == true) "Vu" else null)
                                    .joinToString(" · ").ifEmpty { null },
                                progress = e.userData?.playedPercentage?.let { p -> (p / 100).toFloat() },
                                onClick = { play(e.id, true) },
                                onFocus = {},
                            )
                        }
                    }
                    }
                    }
                }
            }

            techInfo(it)?.let { info ->
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        RowTitle("Infos techniques")
                        // Carte focalisable : sans elle, la télécommande ne pourrait pas faire défiler jusqu'ici
                        Surface(
                            onClick = {},
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color(0x14FFFFFF), focusedContainerColor = Color(0x26FFFFFF),
                                contentColor = Color.White, focusedContentColor = Color.White,
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                            modifier = Modifier.padding(horizontal = 48.dp).width(470.dp),
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                info.video?.let { v -> InfoLine("Vidéo", v) }
                                info.audio?.let { a -> InfoLine("Audio", a) }
                                InfoLine("Sous-titres", info.subtitles ?: "Aucun")
                                info.file?.let { f -> InfoLine("Fichier", f) }
                            }
                        }
                    }
                }
            }

            // Distribution : réalisation puis acteurs, photo ronde, nom et rôle
            val cast = (it.people.filter { p -> p.type == "Director" }.take(2) + it.people.filter { p -> p.type == "Actor" }.take(30))
                .distinctBy { p -> p.type + p.id + p.role }
            if (cast.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        RowTitle("Distribution")
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowScroll) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.focusRestorer(),
                        ) {
                            items(cast.distinctBy { p -> p.type + p.id + p.role }, key = { p -> p.type + p.id + p.role }) { p ->
                                PersonCard(
                                    name = p.name,
                                    role = if (p.type == "Director") "Réalisation" else p.role,
                                    photo = p.imageTag?.let { _ -> api.image(p.id, "Primary", 240) },
                                )
                            }
                        }
                        }
                    }
                }
            }
            if (similar.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        RowTitle("Dans le même genre")
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowScroll) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                            modifier = Modifier.focusRestorer(),
                        ) {
                            items(similar.distinctBy { s -> s.id }, key = { s -> s.id }) { s ->
                                PosterCard(api.poster(s), s.name, onClick = { openDetails(s.id) }, onFocus = {})
                            }
                        }
                        }
                    }
                }
            }

        }
        }
    }
}

/** Pas de défilement si l'élément est déjà visible en entier ; sinon il vient en haut, titre de rangée compris. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun scrollOnlyIfHidden(titleSpace: Float) = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (offset >= 0f && offset + size <= containerSize) 0f else offset - titleSpace
}

/** Une personne de la distribution : photo ronde (ou initiales), nom, rôle. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PersonCard(name: String, role: String?, photo: String?) {
    var on by remember { mutableStateOf(false) }
    Column(
        Modifier.width(96.dp).onFocusChanged { f -> on = f.hasFocus },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            onClick = {},
            modifier = Modifier.size(82.dp),
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            colors = ClickableSurfaceDefaults.colors(containerColor = Flex.Surface, focusedContainerColor = Flex.Surface),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), inset = (-1).dp, shape = CircleShape)
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    name.split(" ").filter { w -> w.isNotEmpty() }.take(2).joinToString("") { w -> w.take(1) }.uppercase(),
                    color = Flex.TexteDiscret, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                )
                if (photo != null) {
                    coil.compose.AsyncImage(model = photo, contentDescription = name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
        Text(
            name, color = if (on) Color.White else Flex.TexteDoux, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        role?.takeIf { r -> r.isNotBlank() }?.let { r ->
            Text(
                r, color = Flex.TexteDiscret, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, color = Flex.TexteDiscret, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(62.dp))
        Text(value, color = Flex.TexteDoux, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
