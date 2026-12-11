package fr.benplex.flexin.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import fr.benplex.flexin.BuildConfig
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Chaine
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.data.LiveTv
import fr.benplex.flexin.data.Updater
import fr.benplex.flexin.data.cleTri
import fr.benplex.flexin.data.formatMinutes
import fr.benplex.flexin.data.maintenant
import fr.benplex.flexin.ui.components.ProfileAction
import fr.benplex.flexin.ui.components.Section
import fr.benplex.flexin.ui.home.SectionVm
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val tri = listOf("A–Z", "Récents", "Année")

/** Films, Séries, Animation, Ma liste : grille d'affiches avec filtre par genre et choix de l'ordre. */
@Composable
fun PhoneSection(section: Section, openDetails: (String) -> Unit, onTab: (PTab) -> Unit, vm: SectionVm = viewModel(key = section.route)) {
    LaunchedEffect(section) { vm.load(section) }
    val tab = when (section) { Section.Films -> PTab.Films; Section.Series -> PTab.Series; Section.Animation -> PTab.Animation; else -> PTab.Plus }
    var genre by rememberSaveable(section.route) { mutableStateOf<String?>(null) }
    var ordre by rememberSaveable(section.route) { mutableIntStateOf(0) }
    PhoneShell(tab, onTab) {
        val items = vm.items
        when {
            vm.error != null -> PMessage("Erreur : ${vm.error}", "Réessayer") { vm.load(section, force = true) }
            items == null -> PMessage("Chargement…")
            items.isEmpty() -> PMessage(if (section == Section.MaListe) "Ta liste est vide. Ajoute des films ou des séries avec « Ma liste » sur leur fiche." else "Rien à afficher ici pour l’instant.")
            else -> {
                val genres = remember(items) { vm.genres(items).take(24).map { it.first } }
                val liste = remember(items, genre, ordre) {
                    val l = items.distinctBy { it.id }.filter { genre == null || genre in it.genres }
                    when (ordre) {
                        1 -> l.sortedByDescending { it.dateCreated ?: "" }
                        2 -> l.sortedByDescending { it.year ?: 0 }
                        else -> l.sortedBy { cleTri(it.name) }
                    }
                }
                Column(Modifier.fillMaxSize()) {
                    Text(section.label, color = Flex.Texte, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { PPuce("Trier : ${tri[ordre]}", true) { ordre = (ordre + 1) % tri.size } }
                        item { PPuce("Tout", genre == null) { genre = null } }
                        items(genres, key = { it }) { g -> PPuce(g, genre == g) { genre = if (genre == g) null else g } }
                    }
                    LazyVerticalGrid(
                        GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { items(liste, key = { it.id }) { PAffiche(it, { openDetails(it.id) }) } }
                }
            }
        }
    }
}

/** Recherche : le clavier du téléphone, résultats en grille. */
@Composable
fun PhoneSearch(openDetails: (String) -> Unit, onTab: (PTab) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var res by remember { mutableStateOf<List<Item>?>(null) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { res = null; return@LaunchedEffect }
        delay(350)
        res = runCatching { Flexin.api.search(q.trim()) }.getOrDefault(emptyList()).distinctBy { it.id }
    }
    PhoneShell(PTab.Recherche, onTab) {
        Column(Modifier.fillMaxSize()) {
            PChamp(q, { q = it }, "Rechercher un film, une série…", Modifier.padding(16.dp))
            val r = res
            when {
                r == null -> PMessage("Tape au moins 2 lettres.")
                r.isEmpty() -> PMessage("Aucun résultat pour « ${q.trim()} ».")
                else -> LazyVerticalGrid(
                    GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { items(r, key = { it.id }) { PAffiche(it, { openDetails(it.id) }) } }
            }
        }
    }
}

/** Champ de saisie (clavier du système). */
@Composable
fun PChamp(valeur: String, onChange: (String) -> Unit, indice: String, modifier: Modifier = Modifier, motDePasse: Boolean = false, clavier: KeyboardType = KeyboardType.Text) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Flex.Surface).border(1.dp, Flex.Separateur, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 13.dp)) {
        if (valeur.isEmpty()) Text(indice, color = Flex.TexteDiscret, fontSize = 15.sp)
        BasicTextField(
            valeur, onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(color = Flex.Texte, fontSize = 16.sp), cursorBrush = SolidColor(Flex.Accent),
            visualTransformation = if (motDePasse) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (motDePasse) KeyboardType.Password else clavier),
        )
    }
}

/** Fiche d'un film ou d'une série : image, lecture / reprise, liste, saisons et épisodes, titres proches. */
@Composable
fun PhoneDetails(id: String, openDetails: (String) -> Unit, play: (String, Boolean) -> Unit, playShuffle: (String) -> Unit, onBack: () -> Unit) {
    val api = Flexin.api
    val scope = rememberCoroutineScope()
    var item by remember { mutableStateOf<Item?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var saisons by remember { mutableStateOf<List<Item>>(emptyList()) }
    var saison by remember { mutableStateOf<Item?>(null) }
    var episodes by remember { mutableStateOf<List<Item>>(emptyList()) }
    var proches by remember { mutableStateOf<List<Item>>(emptyList()) }
    var cible by remember { mutableStateOf<Item?>(null) }
    var favori by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        try {
            val it = api.item(id)
            item = it
            favori = it.userData?.isFavorite == true
            if (it.isSeries) {
                saisons = api.seasons(it.id).distinctBy { s -> s.id }
                saison = saisons.firstOrNull { s -> (s.userData?.unplayedCount ?: 0) > 0 } ?: saisons.firstOrNull()
            }
            proches = runCatching { api.similar(id) }.getOrDefault(emptyList()).distinctBy { s -> s.id }.filter { s -> s.id != id }
        } catch (e: Exception) { erreur = e.message }
    }
    LaunchedEffect(saison?.id) {
        val s = saison ?: return@LaunchedEffect
        val serie = item ?: return@LaunchedEffect
        episodes = runCatching { api.episodes(serie.id, s.id) }.getOrDefault(emptyList()).distinctBy { it.id }
        cible = episodes.firstOrNull { (it.userData?.positionTicks ?: 0) > 0 } ?: episodes.firstOrNull { it.userData?.played != true } ?: episodes.firstOrNull()
    }
    Box(Modifier.fillMaxSize().background(Flex.Fond)) {
        val it = item
        when {
            erreur != null -> PMessage("Erreur : $erreur", "Retour", onBack)
            it == null -> PMessage("Chargement…")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "tete") {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f)) {
                        Img(api.backdrop(it) ?: api.thumb(it), Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Flex.Fond)))
                    }
                }
                item(key = "infos") {
                    Column(Modifier.padding(horizontal = 16.dp).padding(top = 0.dp)) {
                        Text(it.name, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                        val meta = listOfNotNull(
                            it.year?.toString(), it.rating?.let { r -> "★ " + "%.1f".format(r).replace('.', ',') },
                            it.minutes?.let { m -> formatMinutes(m) }, it.officialRating,
                        ).joinToString("  ·  ")
                        if (meta.isNotEmpty()) Text(meta, color = Flex.TexteDoux, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                        if (it.genres.isNotEmpty()) Text(it.genres.take(4).joinToString(", "), color = Flex.TexteDiscret, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                        Spacer(Modifier.height(14.dp))
                        val c = cible
                        val pos = (if (it.isSeries) c else it)?.userData?.positionTicks ?: 0L
                        val libelle = when {
                            it.isSeries && c != null -> (if (pos > 0) "Reprendre " else "Lecture ") + "S${c.seasonNumber} · É${c.number}"
                            pos > 0 -> "Reprendre"
                            else -> "Lecture"
                        }
                        PBouton(libelle, { (if (it.isSeries) c?.id else it.id)?.let { t -> play(t, true) } }, Modifier.fillMaxWidth(), primaire = true, icone = Icons.Filled.PlayArrow)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            PBouton(if (favori) "Dans ma liste" else "Ma liste", {
                                favori = !favori
                                scope.launch { runCatching { api.setFavorite(it.id, favori) } }
                            }, Modifier.weight(1f), icone = if (favori) Icons.Filled.Check else Icons.Filled.Add)
                            if (it.isSeries) PBouton("Aléatoire", { playShuffle(it.id) }, Modifier.weight(1f), icone = Icons.Filled.Shuffle)
                        }
                        it.overview?.takeIf { o -> o.isNotBlank() }?.let { o ->
                            Text(o, color = Flex.TexteDoux, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 14.dp))
                        }
                    }
                }
                if (it.isSeries && saisons.isNotEmpty()) {
                    item(key = "saisons") {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(saisons, key = { s -> s.id }) { s -> PPuce(s.name, s.id == saison?.id) { saison = s } }
                        }
                    }
                    items(episodes, key = { e -> e.id }) { e ->
                        Row(Modifier.fillMaxWidth().clickable { play(e.id, true) }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                Img(api.thumb(e), Modifier.width(128.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)))
                                val p = e.userData?.playedPercentage
                                if (p != null && p > 0 && p < 100) Box(Modifier.align(Alignment.BottomStart).width((128 * p / 100).dp).height(3.dp).background(Flex.Accent))
                            }
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text("${e.number ?: ""}. ${e.name}", color = Flex.Texte, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                Text(listOfNotNull(e.minutes?.let { m -> formatMinutes(m) }, if (e.userData?.played == true) "Vu" else null).joinToString(" · "), color = Flex.TexteDiscret, fontSize = 12.sp)
                            }
                        }
                    }
                }
                if (proches.isNotEmpty()) item(key = "proches") {
                    Column(Modifier.padding(top = 16.dp)) {
                        PTitre("Dans le même genre")
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(proches, key = { s -> s.id }) { s -> PAffiche(s, { openDetails(s.id) }, Modifier.width(104.dp)) }
                        }
                    }
                }
            }
        }
        // Retour : par-dessus l'image
        Box(Modifier.statusBarsPadding().padding(10.dp).size(40.dp).clip(RoundedCornerShape(20.dp)).background(Color(0x99000000)).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

/** « Plus » : ma liste, TV en direct, profils, mise à jour, déconnexion. */
@Composable
fun PhoneMore(openSection: (Section) -> Unit, onLive: () -> Unit, onProfile: (ProfileAction) -> Unit, onTab: (PTab) -> Unit) {
    val ctx = LocalContext.current
    val s = Flexin.api.session
    LaunchedEffect(Unit) {
        if (LiveTv.etat == null) LiveTv.refresh()
        runCatching { Updater.check() }
    }
    PhoneShell(PTab.Plus, onTab) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(s.userName ?: "Mon compte", color = Flex.Texte, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(bottom = 6.dp))
            Ligne("Ma liste", Icons.Filled.Favorite) { openSection(Section.MaListe) }
            if (LiveTv.etat?.visible == true) Ligne("TV en direct", Icons.Filled.LiveTv, onLive)
            if (s.isDefaultServer) Ligne("Changer de profil", Icons.Filled.People) { onProfile(ProfileAction.Profils) }
            if (Updater.available) Ligne("Mettre à jour vers la v${Updater.latest}", Icons.Filled.SystemUpdate) { Updater.install(ctx) }
            Ligne("Se déconnecter", Icons.AutoMirrored.Filled.ExitToApp) { onProfile(ProfileAction.Deconnexion) }
            Spacer(Modifier.weight(1f))
            Text("Flexin ${BuildConfig.VERSION_NAME}", color = Flex.TexteDiscret, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Ligne(texte: String, icone: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Flex.Surface).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icone, null, tint = Flex.Accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(texte, color = Flex.Texte, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * TV en direct sur téléphone : seulement si la chaîne est lue par la connexion (l'IP) de l'appareil, jamais relayée par le NAS.
 * Sinon la rubrique l'explique et ne lit rien.
 */
@Composable
fun PhoneLive(onPlay: (Int) -> Unit, onTab: (PTab) -> Unit) {
    var chaines by remember { mutableStateOf<List<Chaine>?>(null) }
    var cats by remember { mutableStateOf<List<fr.benplex.flexin.data.LiveCategorie>>(emptyList()) }
    var cat by rememberSaveable { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        try {
            val c = LiveTv.loadChaines()
            if (c.chaines.isEmpty()) { message = "Aucune chaîne pour le moment."; return@LaunchedEffect }
            if (!LiveTv.lectureParAppareil(c.chaines.first().id)) {
                message = "La TV en direct n'est pas disponible sur téléphone : cette source passe par le serveur et non par la connexion de ton appareil."
                return@LaunchedEffect
            }
            cats = c.categories; chaines = c.chaines
            cat = cat ?: c.categories.firstOrNull()?.id
        } catch (e: Exception) { message = e.message ?: "TV indisponible." }
    }
    val liste = remember(chaines, cat) { chaines.orEmpty().filter { cat == null || it.cat == cat }.distinctBy { it.id }.take(300) }
    LaunchedEffect(liste) {
        while (true) {
            runCatching { LiveTv.loadGuide(liste.take(60).map { it.id }) }
            tick++
            delay(60_000)
        }
    }
    PhoneShell(PTab.Plus, onTab) {
        val m = message
        when {
            m != null -> PMessage(m)
            chaines == null -> PMessage("Chargement…")
            else -> Column(Modifier.fillMaxSize()) {
                Text("TV en direct", color = Flex.Texte, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(cats, key = { it.id }) { c -> PPuce(c.name, cat == c.id) { cat = c.id } }
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(liste, key = { it.id }) { ch ->
                        val prog = remember(tick, ch.id) { LiveTv.guideOf(ch.id).maintenant() }
                        Row(Modifier.fillMaxWidth().clickable { onPlay(ch.id) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Img(ch.logo, Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)), ContentScale.Fit)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(ch.name, color = Flex.Texte, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (prog != null) {
                                    Text(prog.titre, color = Flex.TexteDiscret, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).background(Flex.Verre)) { Box(Modifier.fillMaxWidth(prog.avancement).height(3.dp).background(Flex.Accent)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
