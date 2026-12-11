package fr.benplex.flexin.ui.phone

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.ui.components.Section
import fr.benplex.flexin.ui.components.episodeLabel
import fr.benplex.flexin.ui.home.HomeVm
import fr.benplex.flexin.ui.theme.Flex

/** Barre du bas : les rubriques, plus un menu « Plus » (liste, TV en direct, profils, compte). */
enum class PTab(val label: String, val icon: ImageVector, val section: Section?) {
    Accueil("Accueil", Icons.Filled.Home, Section.Accueil),
    Films("Films", Icons.Filled.Movie, Section.Films),
    Series("Séries", Icons.Filled.Tv, Section.Series),
    Animation("Animation", Icons.Filled.Theaters, Section.Animation),
    Recherche("Recherche", Icons.Filled.Search, Section.Recherche),
    Plus("Plus", Icons.Filled.Menu, null),
}

/** Image réseau, fond de la couleur des cartes tant qu'elle n'est pas là. */
@Composable
fun Img(url: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).build(),
        contentDescription = null, contentScale = scale, modifier = modifier.background(Flex.Surface),
    )
}

/** Écran avec la barre du bas ; le contenu reste dans les zones sûres (encoche, barre de navigation). */
@Composable
fun PhoneShell(selected: PTab, onTab: (PTab) -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(Flex.Fond).safeDrawingPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        Row(Modifier.fillMaxWidth().background(Flex.Surface).height(56.dp)) {
            PTab.entries.forEach { t ->
                val on = t == selected
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable { onTab(t) },
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(t.icon, t.label, tint = if (on) Flex.Accent else Flex.TexteDiscret, modifier = Modifier.size(22.dp))
                    Text(t.label, color = if (on) Flex.Accent else Flex.TexteDiscret, fontSize = 10.sp, maxLines = 1, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
fun PTitre(texte: String, modifier: Modifier = Modifier) =
    Text(texte, color = Flex.Texte, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp))

@Composable
fun PMessage(texte: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(texte, color = Flex.TexteDoux, fontSize = 15.sp)
        if (action != null) { Spacer(Modifier.height(14.dp)); PBouton(action, onAction, primaire = true) }
    }
}

@Composable
fun PBouton(texte: String, onClick: () -> Unit, modifier: Modifier = Modifier, primaire: Boolean = false, icone: ImageVector? = null) {
    Row(
        modifier.clip(RoundedCornerShape(24.dp)).background(if (primaire) Flex.Accent else Flex.Verre).clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icone != null) { Icon(icone, null, tint = if (primaire) Flex.Fond else Color.White, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(texte, color = if (primaire) Flex.Fond else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Pastille de filtre (genre, tri). */
@Composable
fun PPuce(texte: String, actif: Boolean, onClick: () -> Unit) {
    Text(
        texte, color = if (actif) Flex.Fond else Color.White, fontSize = 13.sp, maxLines = 1, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (actif) Flex.Accent else Flex.Verre).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** Affiche (2:3) ou vignette (16:9, avec la barre de progression) d'un film, d'une série ou d'un épisode. */
@Composable
fun PAffiche(item: Item, onClick: () -> Unit, modifier: Modifier = Modifier, large: Boolean = false) {
    val api = Flexin.api
    Column(modifier.clickable(onClick = onClick)) {
        Box {
            Img(
                if (large) api.thumb(item) else api.poster(item),
                Modifier.fillMaxWidth().aspectRatio(if (large) 16f / 9f else 2f / 3f).clip(RoundedCornerShape(8.dp)),
            )
            val p = item.userData?.playedPercentage
            if (large && p != null && p > 0 && p < 100) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66000000))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((p / 100).toFloat()).background(Flex.Accent))
                }
            }
        }
        Text(
            item.seriesName ?: item.name, color = Flex.Texte, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp),
        )
        if (large) episodeLabel(item)?.let { Text(it, color = Flex.TexteDiscret, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Accueil : carrousel des tendances, puis les rangées (reprises, tops, ajouts récents…), toutes défilantes au doigt. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhoneHome(openDetails: (String) -> Unit, play: (String, Boolean) -> Unit, onTab: (PTab) -> Unit, vm: HomeVm = viewModel()) {
    PhoneShell(PTab.Accueil, onTab) {
        val err = vm.error
        when {
            err != null && vm.rows.isEmpty() -> PMessage("Erreur : $err", "Réessayer") { vm.load() }
            !vm.loaded && vm.rows.isEmpty() -> PMessage("Chargement…")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                val vedettes = vm.featured.filter { Flexin.api.backdrop(it) != null }.take(6)
                if (vedettes.isNotEmpty()) item(key = "hero") {
                    val pager = rememberPagerState { vedettes.size }
                    HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(16f / 10f)) { i ->
                        val it = vedettes[i]
                        Box(Modifier.fillMaxSize().clickable { openDetails(it.id) }) {
                            Img(Flexin.api.backdrop(it), Modifier.fillMaxSize())
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Flex.Fond)))
                            Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                                Text(it.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(8.dp))
                                PBouton("Voir la fiche", { openDetails(it.id) }, primaire = true, icone = Icons.Filled.PlayArrow)
                            }
                        }
                    }
                }
                items(vm.rows, key = { it.title }) { row ->
                    PTitre(row.title)
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(row.items, key = { it.id }) { it ->
                            val l: Dp = if (row.wide) 200.dp else 104.dp
                            PAffiche(it, { if (row.wide) play(it.id, true) else openDetails(it.id) }, Modifier.width(l), large = row.wide)
                        }
                    }
                }
            }
        }
    }
}
