package fr.benplex.flexin.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.tv.material3.Icon
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.ui.components.AnimatedBackdrop
import fr.benplex.flexin.ui.components.Dots
import fr.benplex.flexin.ui.components.FlexinLogo
import fr.benplex.flexin.ui.components.MetaRow
import fr.benplex.flexin.ui.components.PillButton
import fr.benplex.flexin.ui.components.PosterCard
import fr.benplex.flexin.ui.components.RankedPosterCard
import fr.benplex.flexin.ui.components.RowTitle
import fr.benplex.flexin.ui.components.Scrims
import fr.benplex.flexin.ui.components.Section
import fr.benplex.flexin.ui.components.TopBar
import fr.benplex.flexin.ui.components.ProfileAction
import fr.benplex.flexin.ui.components.TitleOrLogo
import fr.benplex.flexin.ui.components.WideCard
import fr.benplex.flexin.ui.components.episodeLabel
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.animateFloatAsState
import kotlinx.coroutines.launch

private const val CONTINUE = "Continuer à regarder"
internal const val SUGGESTIONS = "Vous pourriez aimer…"

data class HomeRow(val title: String, val items: List<Item>, val wide: Boolean, val ranked: Boolean = false)

/**
 * Rangées prêtes à afficher : un titre et une carte ne servent qu'une fois. Les listes de l'accueil sont rangées par
 * titre et par identifiant : un doublon renvoyé par le serveur (même film deux fois dans « Ajoutés récemment », deux
 * bibliothèques du même nom) faisait planter l'appli.
 */
private fun List<HomeRow>.propres() = distinctBy { it.title }.map { r -> r.copy(items = r.items.distinctBy { it.id }) }.filter { it.items.isNotEmpty() }

class HomeVm : ViewModel() {
    var featured by mutableStateOf<List<Item>>(emptyList())
    /** Vrai quand le carrousel montre les tendances (sinon : sélection au hasard). */
    var trending by mutableStateOf(false)
    var views by mutableStateOf<List<Item>>(emptyList())
    var rows by mutableStateOf<List<HomeRow>>(emptyList())
    var error by mutableStateOf<String?>(null)
    var loaded by mutableStateOf(false)

    /** Dernière carte sélectionnée, pour y revenir au retour d'une fiche. */
    var lastFocus: Pair<Int, Int>? = null

    /** Filet : une erreur imprévue dans une de ces tâches est notée au lieu de fermer l'appli. */
    private val filet = kotlinx.coroutines.CoroutineExceptionHandler { _, e -> android.util.Log.w("Flexin", "tâche interrompue", e) }
    private val filetErreur = kotlinx.coroutines.CoroutineExceptionHandler { _, e -> android.util.Log.w("Flexin", "chargement interrompu", e); error = e.message }

    init { load() }

    /**
     * « Continuer à regarder » : une seule carte par série, celle du dernier épisode regardé (en cours, ou le
     * suivant d'un épisode terminé), et le plus récent d'abord. Dates ISO : comparables comme du texte.
     */
    private fun continueRow(resume: List<Item>, nextUp: List<Item>): HomeRow? {
        val hidden = Flexin.api.session.hiddenNextUp
        val series = Flexin.api.session.hiddenSeries
        // Série retirée : cachée tant qu'aucun épisode n'a été regardé depuis le retrait
        val retiree = { it: Item -> it.seriesId?.let { s -> series[s] }?.let { d -> it.userData?.lastPlayed.orEmpty().take(19) <= d.take(19) } == true }
        val all = (resume + nextUp.filter { it.id !in hidden })
            .filterNot(retiree)
            .sortedByDescending { it.userData?.lastPlayed.orEmpty() }
            .distinctBy { it.seriesId ?: it.id }
        return all.takeIf { it.isNotEmpty() }?.let { HomeRow(CONTINUE, it, true) }
    }

    /** Retour sur l'accueil (après une lecture) : « Continuer à regarder » est relu sur le serveur. */
    fun refreshContinue() = viewModelScope.launch(filet) {
        if (!loaded) return@launch
        val api = Flexin.api
        // Laisse le temps à l'arrêt de la lecture d'arriver au serveur
        delay(1_500)
        val resume = runCatching { api.resume() }.getOrNull() ?: return@launch
        val nextUp = runCatching { api.nextUp() }.getOrDefault(emptyList())
        val row = continueRow(resume, nextUp)
        val old = rows.firstOrNull { it.title == CONTINUE }
        if (row?.items?.map { it.id } == old?.items?.map { it.id }) return@launch
        val others = rows.filterNot { it.title == CONTINUE }
        rows = (if (row != null) listOf(row) + others else others).propres()
        // La carte sélectionnée a pu disparaître (épisode fini) : on se recale sur une carte qui existe
        val lf = lastFocus
        if (lf != null) {
            lastFocus = if (row == null) null
            else if (old != null && lf.first == 0) 0 to lf.second.coerceAtMost(row.items.size - 1)
            else if (old == null) (lf.first + 1) to lf.second
            else lf
        }
        refocus++
    }

    /** Augmente quand « Continuer à regarder » a changé : l'accueil remet le focus sur [lastFocus]. */
    var refocus by mutableStateOf(0)

    /**
     * Retire une carte de « Continuer à regarder » : un film ou épisode commencé revient au début sur le serveur ;
     * l'épisode suivant d'une série (pas commencé) est masqué sur cet appareil.
     */
    fun removeFromContinue(item: Item) = viewModelScope.launch(filet) {
        val api = Flexin.api
        val started = (item.userData?.positionTicks ?: 0L) > 0
        if (started) runCatching { api.removeFromResume(item.id) }
        else api.session.hiddenNextUp = api.session.hiddenNextUp + item.id
        // Épisode : toute la série sort de la rangée (jusqu'au prochain épisode regardé)
        item.seriesId?.let { s ->
            val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())
            api.session.hiddenSeries = api.session.hiddenSeries + (s to now)
        }
        val gone = { it: Item -> it.id == item.id || (item.seriesId != null && it.seriesId == item.seriesId) }
        val ri = rows.indexOfFirst { r -> r.wide && r.items.any { it.id == item.id } }
        val i = rows.getOrNull(ri)?.items?.indexOfFirst { it.id == item.id } ?: -1
        rows = rows.map { r -> if (r.wide) r.copy(items = r.items.filterNot(gone)) else r }.filter { it.items.isNotEmpty() }
        // Sélection sur la carte voisine ; rangée vidée : sur la première carte de la rangée qui remonte
        if (ri >= 0) {
            val reste = rows.getOrNull(ri)?.takeIf { it.wide }?.items?.size ?: 0
            lastFocus = if (reste > 0) ri to (i - 1).coerceIn(0, reste - 1) else ri to 0
            refocus++
        }
    }

    /**
     * Accueil d'un profil enfant : les dessins animés et les héros des petits en avant (Pat' Patrouille, Nemo,
     * Toy Story…), rangés par studio. Jellyfin ne renvoie que ce qui est tous publics pour ce profil.
     */
    private suspend fun loadKids() = coroutineScope {
        val api = Flexin.api
        try {
            error = null
            val anim = "Animation|Kids|Children"
            val resumeD = async { runCatching { api.resume() }.getOrDefault(emptyList()) }
            val nextD = async { runCatching { api.nextUp() }.getOrDefault(emptyList()) }
            val heros = async { runCatching { api.kidsItems("Series", genres = "$anim|Familial|Family") }.getOrDefault(emptyList()) }
            val dessins = async { runCatching { api.kidsItems("Movie", genres = anim, sort = "CommunityRating", limit = 30) }.getOrDefault(emptyList()) }
            val pixar = async { runCatching { api.kidsItems("Movie", studios = "Pixar", sort = "PremiereDate", limit = 30) }.getOrDefault(emptyList()) }
            val disney = async { runCatching { api.kidsItems("Movie", studios = "Walt Disney Animation Studios|Walt Disney Pictures", sort = "PremiereDate", limit = 30) }.getOrDefault(emptyList()) }
            val autres = async { runCatching { api.kidsItems("Movie", studios = "DreamWorks Animation|Illumination|Illumination Entertainment|Nickelodeon Movies|Sony Pictures Animation", sort = "PremiereDate", limit = 30) }.getOrDefault(emptyList()) }
            val famille = async { runCatching { api.kidsItems("Movie", genres = "Familial|Family", limit = 40) }.getOrDefault(emptyList()) }
            val nouveaux = async { runCatching { api.kidsItems("Movie,Series", genres = "$anim|Familial|Family", sort = "DateCreated", limit = 20) }.getOrDefault(emptyList()) }
            val list = mutableListOf<HomeRow>()
            continueRow(resumeD.await(), nextD.await())?.let { list += it }
            fun add(title: String, items: List<Item>) { if (items.size >= 3) list += HomeRow(title, items, false) }
            add("Les héros des petits", heros.await())
            add("Dessins animés préférés", dessins.await())
            add("Pixar", pixar.await())
            add("Disney", disney.await())
            add("DreamWorks, Illumination et compagnie", autres.await())
            add("En famille", famille.await().filterNot { it.genres.any { g -> g == "Animation" } })
            add("Nouveautés pour les petits", nouveaux.await())
            views = runCatching { api.views() }.getOrDefault(emptyList()).filter { it.collectionType in setOf("movies", "tvshows", null) }
            trending = false
            featured = dessins.await().shuffled().take(8)
            rows = list.propres()
        } catch (e: Exception) {
            error = e.message ?: "Impossible de joindre le serveur"
        }
        loaded = true
    }

    fun load() = viewModelScope.launch(filetErreur) {
        val api = Flexin.api
        loaded = false
        if (api.session.enfant) { loadKids(); return@launch }
        try {
            error = null
            val viewsD = async { api.views() }
            val resumeD = async { runCatching { api.resume() }.getOrDefault(emptyList()) }
            val nextD = async { runCatching { api.nextUp() }.getOrDefault(emptyList()) }
            val topMoviesD = async { runCatching { api.top10Movies() }.getOrDefault(emptyList()) }
            val topSeriesD = async { runCatching { api.top10Series() }.getOrDefault(emptyList()) }
            val trendD = async { runCatching { api.trending() }.getOrDefault(emptyList()) }
            val featD = async { runCatching { api.featured() }.getOrDefault(emptyList()) }
            val suggD = async { runCatching { api.suggestions() }.getOrDefault(emptyList()) }
            val soirD = async { runCatching { CeSoir.accueil() }.getOrNull() }
            val v = viewsD.await().filter { it.collectionType in setOf("movies", "tvshows", "homevideos", null) }
            // Ordre des rubriques « Ajoutés récemment » : Films, Séries, Films Animations, Anime, puis le reste
            val order = listOf("Films", "Séries", "Films Animations", "Anime", "Dessin Animé", "Films Anime")
            val rank = { name: String -> order.indexOfFirst { it.equals(name, ignoreCase = true) }.let { if (it < 0) order.size else it } }
            val latest = v.sortedBy { rank(it.name) }.map { view -> view to async { runCatching { api.latest(view.id) }.getOrDefault(emptyList()) } }
            val list = mutableListOf<HomeRow>()
            // « Continuer à regarder » : ce qui est commencé, puis l'épisode suivant des séries en cours
            // (une série n'apparaît qu'une fois)
            continueRow(resumeD.await(), nextD.await())?.let { list += it }
            topMoviesD.await().takeIf { it.isNotEmpty() }?.let { list += HomeRow("Top 10 des films", it, false, ranked = true) }
            topSeriesD.await().takeIf { it.isNotEmpty() }?.let { list += HomeRow("Top 10 des séries", it, false, ranked = true) }
            // Juste sous les tops : films et séries mélangés, d'après les visionnages des 90 derniers jours
            suggD.await().take(20).takeIf { it.size >= 3 }?.let { list += HomeRow(SUGGESTIONS, it, false) }
            // Puis « Ce soir on regarde… » : 20 films du jour, renouvelés à 9 h
            soirD.await()?.let { list += HomeRow(CE_SOIR, it.items, false) }
            latest.forEach { (view, d) ->
                d.await().takeIf { it.isNotEmpty() }?.let { list += HomeRow("Ajoutés récemment dans ${view.name}", it, false) }
            }
            views = v
            val trend = trendD.await()
            trending = trend.isNotEmpty()
            featured = trend.ifEmpty { featD.await() }
            featured.mapNotNull { api.backdrop(it) }.take(6).takeIf { it.isNotEmpty() }?.let { api.session.loginBackdrops = it }
            rows = list.propres()
        } catch (e: Exception) {
            error = e.message ?: "Impossible de joindre le serveur"
        }
        loaded = true
        // Les rubriques sont préchargées en silence, une à la fois : à l’ouverture de Films ou Séries, la liste est déjà là
        delay(1_500)
        views.filter { it.collectionType in setOf("movies", "tvshows") }.forEach { runCatching { Flexin.api.library(it.id) } }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    openDetails: (String) -> Unit,
    play: (String, Boolean) -> Unit,
    openSection: (Section) -> Unit,
    onProfile: (ProfileAction) -> Unit,
    vm: HomeVm = viewModel(),
) {
    val api = Flexin.api
    var heroIndex by remember { mutableIntStateOf(0) }
    var heroDir by remember { mutableIntStateOf(1) }
    var heroFocused by remember { mutableStateOf(true) }
    var shown by remember { mutableStateOf<Item?>(null) }
    // Carte sous le curseur ; le fond et les infos du haut ne la suivent qu'après 220 ms d'arrêt : en
    // parcourant une rangée vite, on ne lance pas un fondu et un téléchargement d'image par carte survolée
    var survol by remember { mutableStateOf<Item?>(null) }
    LaunchedEffect(survol) { if (survol != null) { delay(220); shown = survol } }
    // Appui long sur une carte de « Continuer à regarder » : petit menu pour la retirer de la liste
    var menuFor by remember { mutableStateOf<Item?>(null) }
    var partants by remember { mutableStateOf(setOf<String>()) }
    val animScope = rememberCoroutineScope()
    menuFor?.let { m ->
        ContinueMenu(
            item = m,
            onRemove = {
                menuFor = null
                // Animation : la carte s'efface et rétrécit (et la rangée se replie si c'était la dernière),
                // puis elle est vraiment retirée de la liste
                partants = partants + m.id
                animScope.launch { delay(480); vm.removeFromContinue(m).join(); partants = partants - m.id }
            },
            onDetails = { menuFor = null; openDetails(m.seriesId ?: m.id) },
            onDismiss = { menuFor = null },
        )
    }
    // Chaque retour sur l'accueil (fin d'une lecture…) remet « Continuer à regarder » à jour
    LaunchedEffect(Unit) { vm.refreshContinue() }
    val featured = vm.featured
    val hero = featured.getOrNull(heroIndex)
    val current = if (heroFocused) hero else shown ?: hero
    val heroFocus = remember { FocusRequester() }
    // Grand carrousel quand on est dessus ; il se réduit quand on descend dans les rangées pour leur laisser la place
    val heroHeight by animateDpAsState(if (heroFocused) 330.dp else 205.dp, tween(450), label = "hauteur")
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val restore = remember { FocusRequester() }

    fun go(delta: Int) {
        if (featured.size < 2) return
        heroDir = delta
        heroIndex = (heroIndex + delta + featured.size) % featured.size
    }
    // Retour sur le carrousel : les rangées reviennent à leur place de départ (Reprendre coupé en bas)
    LaunchedEffect(heroFocused) {
        if (heroFocused && listState.firstVisibleItemIndex + listState.firstVisibleItemScrollOffset > 0) {
            listState.animateScrollToItem(0)
        }
    }
    // Le carrousel avance tout seul toutes les 10 s quand on est dessus ; le compte repart à chaque navigation
    LaunchedEffect(featured, heroFocused, heroIndex) {
        if (heroFocused && featured.size > 1) {
            delay(10_000)
            go(1)
        }
    }
    LaunchedEffect(vm.refocus) {
        if (vm.refocus == 0 || vm.lastFocus == null) return@LaunchedEffect
        delay(80)
        runCatching { restore.requestFocus() }
    }
    // Focus de départ : la dernière carte ouverte, sinon le carrousel
    LaunchedEffect(vm.loaded, featured.isNotEmpty()) {
        if (!vm.loaded) return@LaunchedEffect
        val last = vm.lastFocus
        if (last != null) {
            listState.scrollToItem(last.first)
            delay(60)
            runCatching { restore.requestFocus() }
        } else if (featured.isNotEmpty()) {
            delay(60)
            runCatching { heroFocus.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AnimatedBackdrop(url = current?.let { api.backdrop(it) }, modifier = Modifier.fillMaxSize(), settleMs = 0)
        // Voiles : l'image reste visible au centre, le haut (menu) et le bas (rangées) s'assombrissent
        Box(Modifier.fillMaxSize().background(Flex.Fond.copy(alpha = 0.38f)))
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Flex.Fond.copy(alpha = 0.7f), 0.16f to Color.Transparent, 0.42f to Color.Transparent,
                    0.62f to Flex.Fond.copy(alpha = 0.88f), 0.85f to Flex.Fond,
                )
            )
        )

        Column(Modifier.fillMaxSize()) {
            TopBar(Section.Accueil, openSection, onProfile)

            // --- Carrousel : un seul bloc centré. ← → changent de film, OK ouvre la fiche, ↓ descend aux rangées ---
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(heroHeight)
                    .focusRequester(heroFocus)
                    .onFocusChanged { heroFocused = it.isFocused }
                    .onPreviewKeyEvent { e ->
                        when (e.key) {
                            Key.DirectionLeft -> { if (e.type == KeyEventType.KeyDown) go(-1); true }
                            Key.DirectionRight -> { if (e.type == KeyEventType.KeyDown) go(1); true }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                if (e.type == KeyEventType.KeyUp) hero?.let { openDetails(it.id) }
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable(),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = current,
                    transitionSpec = {
                        if (heroFocused) {
                            // Navigation dans le carrousel : glissement dans le sens de la flèche
                            (slideInHorizontally(tween(500)) { w -> heroDir * w / 5 } + fadeIn(tween(450))) togetherWith
                                (slideOutHorizontally(tween(350)) { w -> -heroDir * w / 5 } + fadeOut(tween(250)))
                        } else {
                            fadeIn(tween(450)) togetherWith fadeOut(tween(250))
                        }
                    },
                    contentKey = { it?.id },
                    label = "infos",
                ) { item ->
                    if (item != null) {
                        Column(
                            Modifier.width(620.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            if (heroFocused && vm.trending && item.id == hero?.id) TrendBadge(heroIndex + 1)
                            TitleOrLogo(
                                api.logo(item), item.seriesName ?: item.name, centered = true,
                                maxWidth = if (heroFocused) 380.dp else 300.dp, height = if (heroFocused) 95.dp else 66.dp,
                            )
                            episodeLabel(item)?.let {
                                Text(it, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            MetaRow(item)
                            item.overview?.let {
                                Text(
                                    it, style = MaterialTheme.typography.bodyLarge, color = Flex.TexteDoux,
                                    maxLines = if (heroFocused) 3 else 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
                // Flèches de côté, points et aide : visibles quand le carrousel est sélectionné
                if (heroFocused && featured.size > 1) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Film précédent", tint = Color.White,
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 40.dp).size(34.dp),
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Film suivant", tint = Color.White,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 40.dp).size(34.dp),
                    )
                }
            }
            if (heroFocused && featured.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Dots(featured.size, heroIndex)
                    Spacer(Modifier.width(14.dp))
                    Text("OK pour voir la fiche", color = Flex.TexteDiscret, fontSize = 10.sp)
                }
            }

            when {
                // Serveur injoignable à l'ouverture (Wi-Fi pas encore prêt…) : on peut réessayer sans relancer l'appli
                vm.error != null -> Row(
                    Modifier.padding(start = 48.dp, top = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text("Erreur : ${vm.error}", color = Color(0xFFFF9A9A))
                    PillButton("Réessayer", null, { vm.load() }, primary = true)
                }
                !vm.loaded -> Text("Chargement…", color = Flex.TexteDiscret, modifier = Modifier.padding(start = 48.dp, top = 24.dp))
            }

            // --- Rangées ---
            // La rangée sélectionnée se cale toujours en haut de la zone : la rangée précédente sort
            // entièrement de l'écran au lieu de dépasser derrière le carrousel. Les rangées gardent
            // le défilement horizontal habituel.
            val rowScroll = LocalBringIntoViewSpec.current
            val density = LocalDensity.current
            val rowAtTop = remember(density) { rowAtTop(with(density) { 38.dp.toPx() }) }
            CompositionLocalProvider(LocalBringIntoViewSpec provides rowAtTop) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 10.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(vm.rows, key = { i, r -> "$i|${r.title}" }, contentType = { _, r -> if (r.wide) 0 else if (r.ranked) 1 else 2 }) { rowIndex, row ->
                    val repliee = row.wide && row.items.isNotEmpty() && row.items.all { it.id in partants }
                    Column(Modifier.repli(repliee), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (row.wide) {
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                RowTitle(row.title)
                                Text("Maintiens OK sur une carte pour la retirer", color = Flex.TexteDiscret, fontSize = 10.sp)
                            }
                        } else RowTitle(row.title)
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowScroll) {
                        // Rangée recréée quand ses cartes changent : la mémoire de sélection (focusRestorer) ne doit
                        // jamais viser une carte retirée, ce qui faisait planter l'appli au retour d'un épisode
                        androidx.compose.runtime.key(row.items.joinToString(",") { it.id }) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (row.wide) 14.dp else 11.dp),
                            modifier = Modifier.focusRestorer(),
                        ) {
                            itemsIndexed(row.items.distinctBy { it.id }, key = { _, it -> it.id }, contentType = { _, _ -> if (row.wide) 0 else if (row.ranked) 1 else 2 }) { i, item ->
                                val isLast = vm.lastFocus == rowIndex to i
                                val onFocus = { survol = item; heroFocused = false }
                                val m = if (isLast) Modifier.focusRequester(restore) else Modifier
                                Box(m.fondre(row.wide && item.id in partants)) {
                                    if (row.wide) {
                                        WideCard(
                                            url = api.thumb(item),
                                            title = item.seriesName ?: item.name,
                                            subtitle = episodeLabel(item) ?: item.minutes?.let { m ->
                                                val left = m - (item.userData?.positionTicks ?: 0L) / 600_000_000L
                                                if (left in 1 until m) "Reste ${fr.benplex.flexin.data.formatMinutes(left.toInt())}" else null
                                            },
                                            progress = item.userData?.playedPercentage?.let { (it / 100).toFloat() },
                                            onClick = { vm.lastFocus = rowIndex to i; play(item.id, true) },
                                            onFocus = onFocus,
                                            onLongClick = { menuFor = item },
                                        )
                                    } else if (row.ranked) {
                                        RankedPosterCard(
                                            rank = i + 1,
                                            url = api.poster(item),
                                            title = item.name,
                                            onClick = { vm.lastFocus = rowIndex to i; openDetails(item.id) },
                                            onFocus = onFocus,
                                        )
                                    } else {
                                        PosterCard(
                                            url = api.poster(item),
                                            title = item.name,
                                            onClick = { vm.lastFocus = rowIndex to i; openDetails(item.id) },
                                            onFocus = onFocus,
                                        )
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
        }
    }
}


/** Étiquette « Tendance n° X » au-dessus du logo. */
@Composable
internal fun TrendBadge(rank: Int) {
    Row(
        Modifier
            .background(Color(0x26FFB86B), androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        androidx.tv.material3.Icon(
            Icons.Filled.LocalFireDepartment, contentDescription = null, tint = Color(0xFFFFB86B),
            modifier = Modifier.size(13.dp),
        )
        Text("TENDANCE N° $rank", color = Color(0xFFFFD2A1), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
    }
}

/**
 * Défilement vertical des rangées : la carte sélectionnée est calée en haut de la zone,
 * en laissant au-dessus la place du titre de sa rangée (titleSpace, en pixels).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun rowAtTop(titleSpace: Float) = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - titleSpace
}

/** Menu de l'appui long sur une carte de « Continuer à regarder ». */
@Composable
private fun ContinueMenu(item: Item, onRemove: () -> Unit, onDetails: () -> Unit, onDismiss: () -> Unit) {
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    // Le menu s'ouvre pendant que OK est encore enfoncé : on ignore ce bouton tant qu'il n'a pas été relâché,
    // sinon son relâchement déclencherait « Retirer de la liste » tout seul
    var armed by remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .onPreviewKeyEvent { e ->
                    if (armed) return@onPreviewKeyEvent false
                    val ne = e.nativeKeyEvent
                    when {
                        e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp -> { armed = true; true }
                        // Nouvel appui (le précédent a donc été relâché) : on le laisse passer
                        e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && ne.repeatCount == 0 -> { armed = true; false }
                        else -> true
                    }
                }
                .width(340.dp)
                .background(Flex.Surface, androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(item.seriesName ?: item.name, color = Color.White, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1)
            episodeLabel(item)?.let { Text(it, color = Flex.TexteDoux, fontSize = 12.sp) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fr.benplex.flexin.ui.components.PillButton("Retirer de la liste", androidx.compose.material.icons.Icons.Filled.Close, onRemove, Modifier.focusRequester(first), primary = true)
                fr.benplex.flexin.ui.components.PillButton("Voir la fiche", androidx.compose.material.icons.Icons.Filled.Info, onDetails)
                fr.benplex.flexin.ui.components.PillButton("Annuler", null, onDismiss)
            }
        }
    }
}

/** Retrait d'une carte : fondu + léger rétrécissement (0,2 s), puis sa largeur se referme (0,26 s). */
@Composable
private fun Modifier.fondre(on: Boolean): Modifier {
    val a by animateFloatAsState(if (on) 0f else 1f, tween(200), label = "fondu")
    val w by animateFloatAsState(if (on) 0f else 1f, tween(260, delayMillis = if (on) 200 else 0), label = "largeur")
    if (!on && a == 1f && w == 1f) return this
    return this
        .layout { measurable, c ->
            val p = measurable.measure(c)
            layout((p.width * w).roundToInt(), p.height) { p.place(0, 0) }
        }
        .clipToBounds()
        .graphicsLayer { alpha = a; scaleX = 0.86f + 0.14f * a; scaleY = 0.86f + 0.14f * a }
}

/** Rangée vidée : elle se replie en hauteur et s'efface (0,32 s, après le retrait de sa dernière carte). */
@Composable
private fun Modifier.repli(on: Boolean): Modifier {
    val f by animateFloatAsState(if (on) 0f else 1f, tween(320, delayMillis = if (on) 200 else 0), label = "repli")
    if (!on && f == 1f) return this
    return this
        .layout { measurable, c ->
            val p = measurable.measure(c)
            layout(p.width, (p.height * f).roundToInt()) { p.place(0, 0) }
        }
        .clipToBounds()
        .graphicsLayer { alpha = f }
}
