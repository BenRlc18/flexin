package fr.benplex.flexin.ui.live

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Chaine
import fr.benplex.flexin.data.LiveTv
import fr.benplex.flexin.data.LiveEtat
import androidx.compose.runtime.mutableStateMapOf
import fr.benplex.flexin.data.ensuite
import fr.benplex.flexin.data.maintenant
import fr.benplex.flexin.ui.components.PillButton
import fr.benplex.flexin.ui.components.ProfileAction
import fr.benplex.flexin.ui.components.Section
import fr.benplex.flexin.ui.components.TopBar
import fr.benplex.flexin.ui.home.GenreChip
import fr.benplex.flexin.ui.home.Message
import fr.benplex.flexin.ui.login.Field
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val FAVORIS = "\u0000favoris"
private const val TOUTES = "\u0000toutes"
private const val FRANCAIS = "\u0000francais"

internal fun heure(ms: Long): String = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(ms))

/** « 14:32 » aujourd'hui, sinon « 7 déc. 14:32 ». */
private fun quand(ms: Long): String {
    val jour = SimpleDateFormat("yyyyMMdd", Locale.FRANCE)
    return if (jour.format(Date(ms)) == jour.format(Date())) heure(ms) else SimpleDateFormat("d MMM HH:mm", Locale.FRANCE).format(Date(ms))
}

/** TV en direct : code à entrer la première fois, puis les chaînes par catégorie avec le programme en cours. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun LiveScreen(openSection: (Section) -> Unit, onProfile: (ProfileAction) -> Unit, play: (Int) -> Unit) {
    val etat = LiveTv.etat
    // « Mes codes » : gérer ses codes utilisateur (un par serveur TV)
    var codes by remember { mutableStateOf(LiveTv.ouvrirCodes.also { LiveTv.ouvrirCodes = false }) }
    LaunchedEffect(Unit) { LiveTv.refresh() }
    Box(Modifier.fillMaxSize().background(Flex.Fond)) {
        LiveBackground(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            TopBar(Section.Direct, openSection, onProfile)
            when {
                etat == null -> Message("Chargement…")
                !etat.visible -> Message("La TV en direct n’est pas disponible sur ce compte.")
                etat.code == null -> CodeEntry(etat)
                codes -> CodeEntry(etat, onClose = { codes = false })
                else -> Channels(etat.code, play, onCodes = { codes = true })
            }
        }
    }
}

/**
 * Codes utilisateur du compte : un par serveur TV. Pour chaque serveur, le code enregistré (Retirer) ou un champ
 * pour l'entrer. [onClose] : retour à la liste des chaînes (absent tant qu'aucun code n'est enregistré).
 */
@Composable
private fun CodeEntry(etat: LiveEtat, onClose: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val saisies = remember { mutableStateMapOf<String, String>() }
    val motsDePasse = remember { mutableStateMapOf<String, String>() }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<Pair<String, String>?>(null) }
    val first = remember { FocusRequester() }
    val serveurs = etat.serveurs
    val premierChamp = serveurs.firstOrNull { it.code == null }?.id
    LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }
    fun submit(id: String) {
        val code = saisies[id].orEmpty()
        val sv = serveurs.firstOrNull { it.id == id }
        val pass = motsDePasse[id].orEmpty()
        if (busy != null || code.isBlank() || (sv?.motDePasse == true && pass.isBlank())) return
        busy = id
        error = null
        scope.launch {
            try { LiveTv.saveCode(code, id, pass.takeIf { sv?.motDePasse == true }); LiveTv.updateNowSafe() } catch (e: Exception) { error = id to (e.message ?: "Code refusé.") }
            busy = null
        }
    }
    fun forget(id: String) {
        if (busy != null) return
        busy = id
        scope.launch {
            try { LiveTv.forgetCode(id) } catch (e: Exception) { error = id to (e.message ?: "Erreur") }
            busy = null
        }
    }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 96.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.width(560.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (serveurs.size > 1) "Tes codes utilisateur" else "TV en direct", color = Flex.Texte, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (serveurs.size > 1) "Un code par serveur TV : entre ceux qu’on t’a donnés." else "Entre le code utilisateur qu’on t’a donné. Tu ne le tapes qu’une fois.",
                    color = Flex.TexteDoux, fontSize = 12.sp,
                )
            }
        }
        items(serveurs, key = { it.id }) { sv ->
            Column(Modifier.width(380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sv.code != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(sv.nom, color = Flex.Texte, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("Code ${sv.code}", color = Flex.TexteDiscret, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        PillButton(if (busy == sv.id) "…" else "Retirer", null, { forget(sv.id) })
                    }
                } else {
                    val m = if (sv.id == premierChamp) Modifier.focusRequester(first) else Modifier
                    Field(
                        if (serveurs.size > 1) "Code utilisateur · ${sv.nom}" else "Code utilisateur",
                        saisies[sv.id].orEmpty(), { v -> saisies[sv.id] = v.filter { c -> !c.isWhitespace() }.take(64) },
                        KeyboardType.Ascii, m, onDone = if (sv.motDePasse) null else ({ submit(sv.id) }),
                    )
                    // Xtream standard : identifiant + mot de passe de la ligne (sauf mot de passe commun réglé par les admins)
                    if (sv.motDePasse) {
                        Field(
                            "Mot de passe", motsDePasse[sv.id].orEmpty(), { v -> motsDePasse[sv.id] = v.take(128) },
                            KeyboardType.Password, hidden = true, onDone = { submit(sv.id) },
                        )
                    }
                    PillButton(if (busy == sv.id) "Vérification…" else "Valider", Icons.Filled.Check, { submit(sv.id) }, primary = true)
                }
                error?.takeIf { it.first == sv.id }?.let { Text(it.second, color = Color(0xFFFF9A9A), fontSize = 12.sp) }
            }
        }
        onClose?.let { close -> item { PillButton("Retour aux chaînes", null, close) } }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Channels(code: String, play: (Int) -> Unit, onCodes: () -> Unit) {
    val session = Flexin.api.session
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf(LiveTv.chaines) }
    var error by remember { mutableStateOf<String?>(null) }
    var favs by remember { mutableStateOf(session.liveFavoris) }
    var tick by remember { mutableIntStateOf(0) } // relit le guide quand il arrive
    var updating by remember { mutableStateOf(false) }
    var updateMsg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (data == null) try { data = LiveTv.loadChaines() } catch (e: Exception) { error = e.message } }

    val d = data
    when {
        error != null -> return Message("Erreur : $error", Color(0xFFFF9A9A))
        d == null -> return Message("Chargement des chaînes…")
    }
    d!!
    // Plusieurs serveurs : on regarde tous les serveurs ou un seul (choix gardé sur l'appareil)
    var srv by remember { mutableIntStateOf(session.liveServeur.takeIf { s -> d.serveurs.size > 1 && d.serveurs.any { it.num == s } } ?: 0) }
    val sv = d.serveurs.firstOrNull { it.num == srv }
    val base = remember(d, srv) { if (sv == null) d.chaines else d.chaines.filter { it.src == sv.num } }
    // Calculé une fois par liste (un gros serveur a 50 000 chaînes et 800 catégories)
    val cats = remember(base, favs, sv) {
        val pleines = base.mapTo(HashSet()) { it.cat }
        buildList {
            if (base.any { it.id in favs }) add(FAVORIS to "Favoris")
            if (sv == null && d.francais.isNotEmpty()) add(FRANCAIS to "Français")
            add(TOUTES to "Toutes")
            d.categories.filter { it.id in pleines }.forEach { c ->
                add(c.id to (if (sv != null && c.name.startsWith(sv.nom + " · ")) c.name.removePrefix(sv.nom + " · ") else c.name))
            }
        }
    }
    var cat by remember(srv) { mutableStateOf(LiveTv.categorie?.takeIf { k -> cats.any { it.first == k } } ?: cats.first().first) }
    // Une chaîne n'apparaît qu'une fois par liste : un doublon d'identifiant faisait planter la liste
    val list = remember(cat, favs, base) {
        if (cat == FRANCAIS) d.chaines.associateBy { it.id }.let { par -> d.francais.mapNotNull { par[it] } }.distinctBy { it.id }
        else base.filter { c -> when (cat) { TOUTES -> true; FAVORIS -> c.id in favs; else -> c.cat == cat } }.distinctBy { it.id }
    }
    LaunchedEffect(cat) { LiveTv.categorie = cat }

    val listState = rememberLazyListState()
    // Guide des chaînes à l'écran (et un peu autour), rafraîchi chaque minute (le NAS le garde 5 min).
    // Avant : le guide de toute la catégorie, soit ~850 demandes par minute sur « Toutes » avec un gros serveur.
    LaunchedEffect(list) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.let { v -> (v.firstOrNull()?.index ?: 0) to (v.lastOrNull()?.index ?: 0) } }
            .distinctUntilChanged()
            .collectLatest { (a, b) ->
                delay(300) // on attend que le défilement s'arrête
                while (true) {
                    val from = (a - 10).coerceIn(0, list.size)
                    val to = (b + 20).coerceIn(from, list.size)
                    runCatching { LiveTv.loadGuide(list.subList(from, to).map { it.id }) }
                    tick++
                    delay(60_000)
                }
            }
    }
    val restore = remember { FocusRequester() }
    LaunchedEffect(list) {
        val i = list.indexOfFirst { it.id == LiveTv.derniere }
        if (i >= 0) { listState.scrollToItem(i); delay(80); runCatching { restore.requestFocus() } }
    }

    if (d.serveurs.size > 1) {
        LazyRow(
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().focusRestorer(),
        ) {
            item(key = 0) { GenreChip("Tous les serveurs", srv == 0) { srv = 0; session.liveServeur = 0 } }
            items(d.serveurs, key = { it.num }) { x -> GenreChip(x.nom, srv == x.num) { srv = x.num; session.liveServeur = x.num } }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(end = 48.dp, top = 2.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            contentPadding = PaddingValues(start = 48.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f).focusRestorer(),
        ) {
            items(cats, key = { it.first }) { (k, l) -> GenreChip(l, cat == k) { cat = k } }
        }
        run {
            // Infos remises à jour toutes les 24 h par le NAS ; n'importe qui peut demander une mise à jour
            Text(
                updateMsg ?: "À jour : ${d.maj?.let { quand(it) } ?: "—"}",
                color = if (updateMsg != null) Color(0xFFFF9A9A) else Flex.TexteDiscret, fontSize = 10.sp,
                modifier = Modifier.padding(end = 10.dp),
            )
            PillButton(if (updating) "Mise à jour…" else "Mettre à jour", null, {
                if (!updating) {
                    updating = true
                    updateMsg = null
                    scope.launch {
                        try { data = LiveTv.updateNow(); tick++ } catch (e: Exception) { updateMsg = e.message }
                        updating = false
                    }
                }
            })
            Spacer(Modifier.width(8.dp))
            PillButton("Mes codes", null, onCodes)
        }
    }
    // Serveurs qui n'ont pas répondu : leurs chaînes manquent pour l'instant
    if (d.erreurs.isNotEmpty()) {
        Text(
            d.erreurs.joinToString(" · ") { "${it.nom} : ${it.message}" },
            color = Color(0xFFFF9A9A), fontSize = 11.sp, modifier = Modifier.padding(start = 48.dp, bottom = 4.dp),
        )
    }
    if (list.isEmpty()) return Message(if (cat == FAVORIS) "Aucun favori." else "Aucune chaîne ici.")
    // Liste recréée à chaque catégorie : sa mémoire de sélection ne doit pas viser une chaîne d'une autre catégorie
    androidx.compose.runtime.key(cat, srv) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 6.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize().focusRestorer(),
    ) {
        itemsIndexed(list, key = { _, c -> c.id }) { _, c ->
            ChannelRow(
                c, c.id in favs, tick,
                modifier = if (c.id == LiveTv.derniere) Modifier.focusRequester(restore) else Modifier,
                onClick = { LiveTv.zapping = list; LiveTv.derniere = c.id; play(c.id) },
                onLongClick = {
                    favs = if (c.id in favs) favs - c.id else favs + c.id
                    session.liveFavoris = favs
                },
            )
        }
        item { Text("OK : regarder · appui long sur OK : ajouter ou retirer des favoris", color = Flex.Separateur, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
    }
}

/** Une chaîne : numéro, logo, nom, émission en cours avec sa progression, et la suivante. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ChannelRow(c: Chaine, fav: Boolean, tick: Int, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit) {
    val g = remember(c.id, tick) { LiveTv.guideOf(c.id) }
    val now = g.maintenant()
    val next = g.ensuite()
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth().height(68.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Flex.Surface, contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
    ) {
        val muted = LocalContentColor.current.copy(alpha = 0.7f)
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(c.num?.toString() ?: "", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (LocalContentColor.current == Color.White) Flex.Accent else muted, modifier = Modifier.width(32.dp))
            Box(Modifier.size(48.dp).background(Color(0x22FFFFFF), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Text(c.name.take(2), fontSize = 12.sp, color = muted)
                c.logo?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(5.dp)) }
            }
            Column(Modifier.width(200.dp)) {
                Text(c.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (now != null) {
                    Text("${heure(now.debut)} · ${now.titre}", fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ProgressLine(now.avancement)
                } else {
                    Text("Programme inconnu", fontSize = 12.sp, color = muted)
                }
                next?.let { Text("Ensuite ${heure(it.debut)} · ${it.titre}", fontSize = 10.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (fav) Icon(Icons.Filled.Star, contentDescription = "Favori", tint = Flex.Etoile, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun ProgressLine(value: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(3.dp).background(Color(0x33808080), RoundedCornerShape(2.dp))) {
        Box(Modifier.fillMaxWidth(value).height(3.dp).background(Flex.Accent, RoundedCornerShape(2.dp)))
    }
}
