package fr.benplex.flexin.ui.home

import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import fr.benplex.flexin.ui.components.RankedPosterCard
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.data.Q_1080
import fr.benplex.flexin.data.Q_4K
import fr.benplex.flexin.data.Q_IMAX
import fr.benplex.flexin.data.masqueQualite
import fr.benplex.flexin.ui.components.AnimatedBackdrop
import fr.benplex.flexin.ui.components.Choix
import fr.benplex.flexin.ui.components.Dropdown
import fr.benplex.flexin.ui.components.DropdownMulti
import fr.benplex.flexin.ui.components.PosterCard
import fr.benplex.flexin.ui.components.ProfileAction
import fr.benplex.flexin.ui.components.RowTitle
import fr.benplex.flexin.ui.components.Scrims
import fr.benplex.flexin.ui.components.Section
import fr.benplex.flexin.ui.components.TopBar
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

private fun isAnimation(view: Item) = view.name.contains("anim", ignoreCase = true)

/** Ordres proposés dans le menu « Trier par » ([court] = texte de la pilule fermée). */
enum class Tri(val libelle: String, val court: String) {
    Titre("Titre (A → Z)", "Titre"),
    Ajout("Date d’ajout (plus récents d’abord)", "Date d’ajout"),
    SortieRecente("Date de sortie (plus récents d’abord)", "Sortie récente"),
    SortieAncienne("Date de sortie (plus anciens d’abord)", "Sortie ancienne"),
    Note("Note (meilleures d’abord)", "Note"),
}

/** Une rangée de la section : un titre et ses affiches ([classee] : numérotée, pour les tops). */
data class Rayon(val titre: String, val items: List<Item>, val classee: Boolean = false)

private val collator: Collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }

/** Date de sortie comparable en texte (ISO), avec l'année de production en secours. */
private fun Item.sortie(): String? = premiereDate ?: year?.let { "%04d".format(it) }

/** Nombre de titres maximum dans les rangées « Ajoutés récemment », « Pas encore vus », « Les mieux notés ». */
private const val TETE = 30
/** Un genre n'a sa rangée (vue « Tout ») qu'à partir de ce nombre de titres. */
private const val MIN_GENRE = 4
/** Titres par rangée dans la vue « Tous les films ». */
private const val PAR_RANGEE = 10

class SectionVm : ViewModel() {
    var items by mutableStateOf<List<Item>?>(null)
    var error by mutableStateOf<String?>(null)
    /** Genre choisi (null = tout) et ordre : gardés ici pour les retrouver au retour d'une fiche. */
    var genre by mutableStateOf<String?>(null)
    var tri by mutableStateOf(Tri.Titre)
    /** Qualités cochées (IMAX, 4K, 1080p), indépendantes : un titre sort s'il a l'une d'elles. Vide = tout. */
    var qualites by mutableStateOf(0)
    /** Pastille « Tous les films » : toute la rubrique d'un seul tenant, par rangées de {@link PAR_RANGEE} titres. */
    var toute by mutableStateOf(false)
    val libelleToute get() = when (section) { Section.Series -> "Toutes les séries"; Section.Animation -> "Toute l’animation"; Section.MaListe -> "Toute ma liste"; else -> "Tous les films" }
    /** Dernière affiche ouverte (titre de la rangée, position), pour y revenir au retour d'une fiche. */
    var lastFocus: Pair<String, Int>? = null
    private var section: Section? = null
    /** Carrousel des tendances de la rubrique, et rangées du haut (top 10, « Vous pourriez aimer… ») sur « Tout ». */
    var hero by mutableStateOf<List<Item>>(emptyList())
    var extras by mutableStateOf<List<Rayon>>(emptyList())

    /** Genres présents dans la section, du plus fourni au moins fourni. */
    fun genres(all: List<Item>): List<Pair<String, Int>> =
        all.flatMap { it.genres.distinct() }
            .groupingBy { it }.eachCount()
            .toList()
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenComparator { a, b -> collator.compare(a.first, b.first) })

    private fun trie(list: List<Item>): List<Item> {
        val parTitre = Comparator<Item> { a, b -> collator.compare(a.name, b.name) }
        return when (tri) {
            Tri.Titre -> list.sortedWith(parTitre)
            Tri.Ajout -> list.sortedWith(compareBy<Item, String?>(nullsLast(reverseOrder())) { it.dateCreated }.then(parTitre))
            Tri.SortieRecente -> list.sortedWith(compareBy<Item, String?>(nullsLast(reverseOrder())) { it.sortie() }.then(parTitre))
            Tri.SortieAncienne -> list.sortedWith(compareBy<Item, String?>(nullsLast(naturalOrder())) { it.sortie() }.then(parTitre))
            Tri.Note -> list.sortedWith(compareBy<Item, Double?>(nullsLast(reverseOrder())) { it.rating }.then(parTitre))
        }
    }

    /**
     * Les rangées affichées. En tête : récents, pas encore vus, mieux notés. Ensuite, sur « Tout » : une rangée par genre ;
     * sur un genre : une rangée par décennie. Les sections qui mélangent films et séries ont aussi une rangée de chaque.
     * Le menu « Trier par » range les affiches dans les rangées de genre, de décennie, de films et de séries.
     */
    fun rayons(tous: List<Item>): List<Rayon> {
        val q = qualites
        val all = if (q == 0) tous else tous.filter { it.masqueQualite and q != 0 }
        val extras = if (q == 0) extras else tous.associateBy { it.id }.let { parId -> extras.map { r -> r.copy(items = r.items.mapNotNull { parId[it.id] }.filter { it.masqueQualite and q != 0 }) } }.filter { it.items.isNotEmpty() }
        val g = genre
        val base = if (g == null) all else all.filter { g in it.genres }
        if (base.isEmpty()) return emptyList()
        if (toute) {
            val tout = trie(all)
            return tout.chunked(PAR_RANGEE).mapIndexed { i, l ->
                Rayon(if (i == 0) "$libelleToute (${tout.size})" else "${i * PAR_RANGEE + 1} – ${i * PAR_RANGEE + l.size}", l)
            }
        }
        val out = mutableListOf<Rayon>()
        fun add(titre: String, list: List<Item>) { if (list.isNotEmpty() && out.none { it.titre == titre }) out += Rayon(titre, list) }
        // Sur « Tout » : le top 10 puis « Vous pourriez aimer… » en premier
        if (g == null) out += extras

        if (section == Section.MaListe) add("Dans ma liste", base) // déjà dans l'ordre d'ajout
        else add("Ajoutés récemment", base.sortedWith(compareBy<Item, String?>(nullsLast(reverseOrder())) { it.dateCreated }).take(TETE))
        // « Pas encore vus » : d'autres titres que les récents, mélangés (le même ordre toute la journée)
        val recents = out.firstOrNull { it.titre == "Ajoutés récemment" }?.items?.mapTo(HashSet()) { it.id }.orEmpty()
        val nonVus = base.filter { it.userData?.played != true && it.id !in recents }
        add("Pas encore vus", nonVus.shuffled(kotlin.random.Random((System.currentTimeMillis() / 86_400_000L) + (g?.hashCode() ?: 0))).take(TETE))
        add("Les mieux notés", base.filter { it.rating != null }.sortedByDescending { it.rating }.take(TETE))

        val films = base.filter { !it.isSeries }
        val series = base.filter { it.isSeries }
        if (films.isNotEmpty() && series.isNotEmpty()) { add("Films", trie(films)); add("Séries", trie(series)) }

        if (g == null) {
            genres(base).filter { it.second >= MIN_GENRE }.forEach { (genre, _) -> add(genre, trie(base.filter { genre in it.genres })) }
        } else {
            base.groupBy { it.year?.let { y -> if (y < 1970) 0 else y / 10 * 10 } }
                .toList()
                .sortedWith(compareByDescending<Pair<Int?, List<Item>>> { it.first ?: -1 })
                .forEach { (d, list) ->
                    val titre = when (d) { null -> "Année inconnue"; 0 -> "Classiques (avant 1970)"; else -> "Années $d" }
                    add(titre, trie(list))
                }
        }
        return out
    }

    /**
     * Tendances et top 10 de la rubrique, chargés en même temps que les affiches : ils s'affichent d'emblée en haut
     * (arrivés après, la liste restait calée sur « Ajoutés récemment » et le carrousel était caché au-dessus).
     * Chacun est réduit aux titres de la rubrique (Films : que des films, Séries : que des séries…).
     */
    private suspend fun tendancesEtTop(section: Section): Pair<List<Item>, List<Item>> = kotlinx.coroutines.coroutineScope {
        val api = Flexin.api
        val (tendD, topD) = when (section) {
            Section.Films -> async { runCatching { api.trending() } } to async { runCatching { api.top10Movies() } }
            Section.Series -> async { runCatching { api.trendingSeries() } } to async { runCatching { api.top10Series() } }
            Section.Animation -> async { runCatching { api.trendingAnimation() } } to async { runCatching { api.top10Animation() } }
            else -> return@coroutineScope emptyList<Item>() to emptyList()
        }
        tendD.await().getOrDefault(emptyList()) to topD.await().getOrDefault(emptyList())
    }

    private fun titreTop(section: Section) = when (section) {
        Section.Films -> "Top 10 des films"; Section.Series -> "Top 10 des séries"; else -> "Top 10 animation"
    }

    fun load(section: Section, force: Boolean = false) {
        if (this.section == section && !force) return
        this.section = section
        error = null
        // Ma liste garde son ordre habituel (derniers ajoutés d'abord)
        if (section == Section.MaListe) tri = Tri.Ajout
        viewModelScope.launch(kotlinx.coroutines.CoroutineExceptionHandler { _, e -> android.util.Log.w("Flexin", "chargement interrompu", e); error = e.message }) {
            val api = Flexin.api
            val extrasD: kotlinx.coroutines.Deferred<Pair<List<Item>, List<Item>>>? =
                if (section != Section.MaListe) async { tendancesEtTop(section) } else null
            // Les suggestions (plus longues à calculer) arrivent après, sous le top 10
            val suggD: kotlinx.coroutines.Deferred<List<Item>>? =
                if (section != Section.MaListe) async { runCatching { api.suggestions() }.getOrDefault(emptyList()) } else null
            val liste = try {
                if (section == Section.MaListe) {
                    api.favorites()
                } else {
                    val views = api.views()
                    val ids = views.filter { v ->
                        when (section) {
                            // Films : toutes les bibliothèques de films, animation et anime compris
                            Section.Films -> v.collectionType == "movies"
                            Section.Series -> v.collectionType == "tvshows"
                            // Animation : tout ce qui est animé, films et séries
                            Section.Animation -> v.collectionType in setOf("movies", "tvshows") && isAnimation(v)
                            else -> false
                        }
                    }.map { it.id }
                    api.browse(ids)
                }.distinctBy { it.id }
            } catch (e: Exception) {
                error = e.message
                extrasD?.cancel(); suggD?.cancel()
                return@launch
            }
            val ids = liste.mapTo(HashSet()) { it.id }
            // Le carrousel et le top 10 ont 1,5 s pour arriver : au-delà, la rubrique s'affiche sans eux et ils s'ajoutent ensuite
            suspend fun appliquerTop() {
                if (extrasD == null) return
                val (tend, t) = extrasD.await()
                hero = tend.filter { it.id in ids }.distinctBy { it.id }
                val top = t.filter { it.id in ids }.distinctBy { it.id }
                extras = if (top.isNotEmpty()) listOf(Rayon(titreTop(section), top, classee = true)) else emptyList()
            }
            val topPret = extrasD == null || kotlinx.coroutines.withTimeoutOrNull(1_500) { extrasD.await() } != null
            if (topPret) appliquerTop()
            items = liste
            if (!topPret) appliquerTop()
            val sugg = suggD?.await().orEmpty().filter { it.id in ids }.take(20)
            if (sugg.size >= 3) extras = extras + Rayon(SUGGESTIONS, sugg)
            if (section != Section.MaListe) CeSoir.selection(section, liste)?.let { extras = extras + it }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SectionScreen(
    section: Section,
    openSection: (Section) -> Unit,
    openDetails: (String) -> Unit,
    onProfile: (ProfileAction) -> Unit,
    vm: SectionVm = viewModel(key = section.route),
) {
    val api = Flexin.api
    var focused by remember { mutableStateOf<Item?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val restore = remember { FocusRequester() }
    LaunchedEffect(section) { vm.load(section) }
    Box(Modifier.fillMaxSize()) {
        AnimatedBackdrop(focused?.let { api.backdrop(it) }, Modifier.fillMaxSize())
        Scrims()
        Column(Modifier.fillMaxSize()) {
            TopBar(section, openSection, onProfile)
            val items = vm.items
            when {
                vm.error != null -> Row(
                    Modifier.padding(start = 48.dp, top = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text("Erreur : ${vm.error}", color = Color(0xFFFF9A9A), fontSize = 13.sp)
                    fr.benplex.flexin.ui.components.PillButton("Réessayer", null, { vm.load(section, force = true) }, primary = true)
                }
                items == null -> Message("Chargement…")
                items.isEmpty() && section == Section.MaListe ->
                    Message("Ta liste est vide. Ajoute des films ou des séries avec le bouton « + » de leur fiche.")
                items.isEmpty() -> Message("Rien à afficher ici pour l’instant.")
                else -> {
                    val genres = remember(items) { vm.genres(items) }
                    // Calculées hors du thread principal (tri et regroupement de ~1000 titres) ; l'ancien affichage reste en place
                    // le temps du calcul. Jamais deux fois la même affiche dans une rangée (clé en double = plantage au défilement)
                    val rayonsCalcules by produceState<List<Rayon>?>(null, items, vm.genre, vm.toute, vm.tri, vm.extras, vm.qualites) {
                        value = withContext(Dispatchers.Default) { vm.rayons(items).map { r -> r.copy(items = r.items.distinctBy { it.id }) } }
                    }
                    val rayons = rayonsCalcules.orEmpty()
                    fun choisir(action: () -> Unit) {
                        action()
                        vm.lastFocus = null
                        scope.launch { listState.scrollToItem(0) }
                    }

                    // Retour d'une fiche : on revient sur l'affiche ouverte
                    LaunchedEffect(rayons) {
                        val (titre, _) = vm.lastFocus ?: return@LaunchedEffect
                        val row = rayons.indexOfFirst { it.titre == titre }
                        if (row < 0) return@LaunchedEffect
                        // Le carrousel des tendances occupe la première place de la liste
                        listState.scrollToItem(row + if (vm.genre == null && !vm.toute && vm.qualites == 0 && vm.hero.isNotEmpty()) 1 else 0)
                        delay(60)
                        runCatching { restore.requestFocus() }
                    }

                    // Genres en pastilles + menu « Trier par »
                    Row(
                        Modifier.fillMaxWidth().padding(end = 48.dp, top = 2.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LazyRow(
                            contentPadding = PaddingValues(start = 48.dp, end = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f).focusRestorer(),
                        ) {
                            item(key = TOUS) {
                                GenreChip("Tout", vm.genre == null && !vm.toute) { choisir { vm.genre = null; vm.toute = false } }
                            }
                            item(key = TOUTE) {
                                GenreChip(vm.libelleToute, vm.toute) { choisir { vm.genre = null; vm.toute = true } }
                            }
                        }
                        Dropdown(
                            titre = "Genre",
                            choix = listOf(Choix("", "Tous les genres", "Genre")) + genres.map { (g, n) -> Choix(g, g, g, n) },
                            selectionId = if (vm.toute) "" else vm.genre.orEmpty(),
                            onSelect = { c -> choisir { vm.genre = c.id.ifEmpty { null }; vm.toute = false } },
                            largeurListe = 280.dp,
                        )
                        // Qualité : des fichiers vidéo à lire, donc films seulement (ni séries ni Ma liste)
                        if (section == Section.Films || section == Section.Animation) {
                            DropdownMulti(
                                titre = "Qualité",
                                choix = listOf(Choix(Q_IMAX.toString(), "IMAX"), Choix(Q_4K.toString(), "4K"), Choix(Q_1080.toString(), "1080p")),
                                coches = listOf(Q_IMAX, Q_4K, Q_1080).filter { vm.qualites and it != 0 }.map { it.toString() }.toSet(),
                                toutLibelle = "Toutes",
                                onToggle = { c -> choisir { vm.qualites = vm.qualites xor c.id.toInt() } },
                            )
                        }
                        Dropdown(
                            titre = "Trier par",
                            choix = Tri.entries.map { Choix(it.name, it.libelle, it.court) },
                            selectionId = vm.tri.name,
                            onSelect = { c -> choisir { vm.tri = Tri.valueOf(c.id) } },
                            largeurListe = 280.dp,
                        )
                    }

                    if (rayonsCalcules == null) {
                        Message("Chargement…")
                    } else if (rayons.isEmpty()) {
                        Message("Aucun titre dans ce genre.")
                    } else {
                        // Comme sur l'accueil : la rangée sélectionnée se cale en haut, sous les pastilles
                        val rowScroll = LocalBringIntoViewSpec.current
                        val density = LocalDensity.current
                        val rowAtTop = remember(density) { rowAtTop(with(density) { 38.dp.toPx() }) }
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowAtTop) {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(top = 8.dp, bottom = 60.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                // Carrousel des tendances de la rubrique, sur « Tout »
                                if (vm.genre == null && !vm.toute && vm.qualites == 0 && vm.hero.isNotEmpty()) {
                                    item(key = "\u0000tendances") {
                                        SectionHero(vm.hero, onOpen = { id -> vm.lastFocus = null; openDetails(id) }, onShow = { focused = it })
                                    }
                                }
                                items(rayons, key = { "${vm.genre}|${vm.toute}|${vm.tri}|${it.titre}" }) { rayon ->
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        RowTitle(rayon.titre)
                                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowScroll) {
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                modifier = Modifier.focusRestorer(),
                                            ) {
                                                itemsIndexed(rayon.items, key = { _, it -> it.id }) { i, item ->
                                                    val isLast = vm.lastFocus == rayon.titre to i
                                                    val m = if (isLast) Modifier.focusRequester(restore) else Modifier
                                                    if (rayon.classee) Box(m) {
                                                        RankedPosterCard(
                                                            rank = i + 1, url = api.poster(item), title = item.name,
                                                            onClick = { vm.lastFocus = rayon.titre to i; openDetails(item.id) },
                                                            onFocus = { focused = item },
                                                        )
                                                    } else PosterWithTitle(
                                                        item = item,
                                                        url = api.poster(item),
                                                        modifier = m,
                                                        onClick = { vm.lastFocus = rayon.titre to i; openDetails(item.id) },
                                                        onFocus = { focused = item },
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

/** Affiche dont le titre n'apparaît dessous que lorsqu'elle est sélectionnée. */
@Composable
private fun PosterWithTitle(item: Item, url: String, modifier: Modifier, onClick: () -> Unit, onFocus: () -> Unit) {
    var on by remember { mutableStateOf(false) }
    Column(
        modifier.width(100.dp).onFocusChanged { on = it.hasFocus },
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        PosterCard(url, item.name, onClick, onFocus)
        Text(
            item.name, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(14.dp).alpha(if (on) 1f else 0f),
        )
    }
}

/** Pastille de genre : blanche quand elle est choisie, OK pour la choisir. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun GenreChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.height(30.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(15.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color.White else Color(0x1AFFFFFF),
            contentColor = if (selected) Flex.Fond else Flex.TexteDoux,
            focusedContainerColor = if (selected) Color.White else Color(0x40FFFFFF),
            focusedContentColor = if (selected) Flex.Fond else Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), inset = (-1).dp)
        ),
    ) {
        Box(Modifier.padding(horizontal = 14.dp).height(30.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Clé de la pastille « Tout » (aucun genre Jellyfin ne porte ce nom). */
private const val TOUS = "\u0000tous"
private const val TOUTE = "\u0000toute"

@Composable
internal fun Message(text: String, color: Color = Flex.TexteDiscret) {
    Text(text, color = color, fontSize = 13.sp, modifier = Modifier.padding(start = 48.dp, top = 24.dp))
}
