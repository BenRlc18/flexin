package fr.benplex.flexin.ui.profile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Avatar
import fr.benplex.flexin.data.Profil
import fr.benplex.flexin.data.Profiles
import fr.benplex.flexin.ui.components.AnimatedBackdrop
import fr.benplex.flexin.ui.login.Field
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ordre des univers dans le carrousel. */
private val UNIVERS = listOf("Disney", "Pixar", "Marvel", "Star Wars")

/**
 * Avatar rond : l'affiche du film, zoomée et cadrée comme en CSS (background-size en % de la largeur,
 * background-position en %). Affiche en 2:3.
 */
@Composable
fun AvatarImage(a: Avatar?, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(Flex.Surface)) {
        if (a != null) {
            val w = size * (a.z / 100f)
            val h = w * 1.5f
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(a.image).crossfade(150).build(),
                contentDescription = a.nom,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .offset(x = (size - w) * (a.x / 100f), y = (size - h) * (a.y / 100f))
                    .requiredSize(w, h),
            )
        }
    }
}

/** Fond d'écran : l'image du film de l'avatar, assombrie au centre pour garder les noms lisibles. */
@Composable
private fun FondAvatar(a: Avatar?) {
    AnimatedBackdrop(url = a?.fond, modifier = Modifier.fillMaxSize(), settleMs = 250)
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Flex.Fond.copy(alpha = 0.72f), Flex.Fond.copy(alpha = 0.94f)), radius = 1600f)))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Flex.Fond)))
}

// --- « Qui regarde ? » ---

/**
 * Choix du profil : à l'ouverture de l'appli (s'il y a plusieurs profils) et depuis le menu.
 * Le fond suit le profil sélectionné. « Gérer les profils » : OK sur un profil l'ouvre en modification.
 */
@OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun WhoScreen(auto: Boolean, onChosen: () -> Unit, onEdit: (String?) -> Unit, onSetup: (String) -> Unit = { onEdit(it) }) {
    val scope = rememberCoroutineScope()
    val session = Flexin.api.session
    var profils by remember { mutableStateOf<List<Profil>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var gerer by remember { mutableStateOf(false) }
    var focusIdx by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        try {
            Profiles.loadAvatars()
            val v = Profiles.vue()
            val l = v.profils
            // Nouveau compte : on commence par créer son profil (avatar)
            if (auto && !v.compte.configure && !session.enfant) { onSetup(v.compte.id); return@LaunchedEffect }
            // Ouverture avec un profil coché « Toujours lancer ce profil » : on y va directement
            val lance = if (auto) l.firstOrNull { it.id == session.autoProfil } else null
            if (lance != null) {
                if (lance.id != session.userId || session.token == null) Profiles.switchTo(lance)
                else { session.profilChoisi = true; session.avatar = lance.avatar }
                onChosen(); return@LaunchedEffect
            }
            if (auto && session.autoProfil != null) session.autoProfil = null // profil supprimé entre-temps
            profils = l
            focusIdx = l.indexOfFirst { it.id == session.userId }.coerceAtLeast(0)
        } catch (e: Exception) {
            if (auto) { session.profilChoisi = true; onChosen() } else error = e.message
        }
    }
    val l = profils
    LaunchedEffect(l) { if (l != null) { delay(120); runCatching { first.requestFocus() } } }

    Box(Modifier.fillMaxSize().background(Flex.Fond)) {
        FondAvatar(l?.getOrNull(focusIdx)?.let { Profiles.avatar(it.avatar) })
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(if (gerer) "Gérer les profils" else "Qui regarde ?", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(30.dp))
            when {
                error != null -> Text(error ?: "", color = Color(0xFFFF9A9A))
                l == null -> Text("Chargement…", color = Flex.TexteDiscret)
                else -> Row(Modifier.focusRestorer(), horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.Top) {
                    l.forEachIndexed { i, p ->
                        ProfileTile(
                            p, gerer, focused = i == focusIdx,
                            modifier = if (i == focusIdx) Modifier.focusRequester(first) else Modifier,
                            onFocus = { focusIdx = i },
                        ) {
                            if (busy) return@ProfileTile
                            if (gerer) onEdit(p.id)
                            else scope.launch {
                                busy = true
                                try { Profiles.switchTo(p); onChosen() } catch (e: Exception) { error = e.message }
                                busy = false
                            }
                        }
                    }
                    if (l.size < 6 && !session.enfant) AddTile { onEdit(null) }
                }
            }
            // Case propre au profil sous le curseur : cochée seulement si c'est lui qui se lance tout seul
            val vise = l?.getOrNull(focusIdx)
            if (vise != null && !gerer) {
                Spacer(Modifier.height(22.dp))
                var auto0 by remember(session.autoProfil, vise.id) { mutableStateOf(session.autoProfil == vise.id) }
                AutoCheck(auto0, vise.nom) {
                    session.autoProfil = if (auto0) null else vise.id
                    auto0 = !auto0
                }
            }
            Spacer(Modifier.height(26.dp))
            if (l != null && !session.enfant) {
                Surface(
                    onClick = { gerer = !gerer },
                    shape = ClickableSurfaceDefaults.shape(CircleShape),
                    colors = ClickableSurfaceDefaults.colors(containerColor = Flex.Verre, contentColor = Color.White, focusedContainerColor = Color.White, focusedContentColor = Flex.Fond),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
                ) { Text(if (gerer) "Terminé" else "Gérer les profils", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp)) }
            }
        }
    }
}

/** Petite case « Toujours lancer ce profil » (pour le profil sous le curseur, sur cet appareil). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AutoCheck(checked: Boolean, nom: String, onToggle: () -> Unit) {
    Surface(
        onClick = onToggle,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, contentColor = Flex.TexteDoux, focusedContainerColor = Color(0x33FFFFFF), focusedContentColor = Color.White),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(18.dp).background(if (checked) Flex.Accent else Color.Transparent, RoundedCornerShape(4.dp))
                    .border(2.dp, if (checked) Flex.Accent else Color(0x99FFFFFF), RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center,
            ) { if (checked) Icon(Icons.Filled.Check, contentDescription = null, tint = Flex.Fond, modifier = Modifier.size(14.dp)) }
            Text("Toujours lancer ce profil", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("($nom)", fontSize = 11.sp, color = Flex.TexteDiscret)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ProfileTile(p: Profil, gerer: Boolean, focused: Boolean, modifier: Modifier, onFocus: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.1f else 1f, label = "zoom")
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.width(120.dp)) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
            border = ClickableSurfaceDefaults.border(focusedBorder = androidx.tv.material3.Border(BorderStroke(3.dp, Color.White), shape = CircleShape)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            modifier = modifier.size(110.dp).scale(sc).onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() },
        ) {
            Box {
                AvatarImage(Profiles.avatar(p.avatar), 110.dp)
                if (gerer) Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Edit, contentDescription = "Modifier", tint = Color.White, modifier = Modifier.size(30.dp))
                }
            }
        }
        if (p.enfant) Box(Modifier.background(Flex.Etoile, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
            Text("ENFANT", color = Flex.Fond, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
        }
        Text(p.nom, color = if (f) Color.White else Flex.TexteDoux, fontSize = 14.sp, fontWeight = if (f) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 1)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AddTile(onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.width(120.dp)) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            colors = ClickableSurfaceDefaults.colors(containerColor = Color(0x14FFFFFF), contentColor = Color(0xB3FFFFFF), focusedContainerColor = Color.White, focusedContentColor = Flex.Fond),
            border = ClickableSurfaceDefaults.border(border = androidx.tv.material3.Border(BorderStroke(2.dp, Color(0x4DFFFFFF)), shape = CircleShape)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            modifier = Modifier.size(110.dp).onFocusChanged { f = it.isFocused },
        ) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(44.dp)) } }
        Text("Ajouter", color = if (f) Color.White else Flex.TexteDiscret, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

// --- Création / modification d'un profil (carrousel immersif) ---

/**
 * Création ([id] null) ou modification d'un profil. Le fond suit l'avatar sélectionné ; le carrousel se parcourt
 * avec ◀ ▶. À la création : nom, profil enfant, langue audio et sous-titres de départ.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ProfileEditScreen(id: String?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val session = Flexin.api.session
    var avatars by remember { mutableStateOf(Profiles.avatars) }
    var existing by remember { mutableStateOf<Profil?>(null) }
    var nom by remember { mutableStateOf("") }
    var avatar by remember { mutableStateOf<String?>(null) }
    var enfant by remember { mutableStateOf(false) }
    var audio by remember { mutableStateOf("fr") }
    var soustitres by remember { mutableStateOf("auto") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var premier by remember { mutableStateOf(false) } // premier lancement : création du profil du compte

    LaunchedEffect(id) {
        try {
            avatars = Profiles.loadAvatars()
            val v = Profiles.vue()
            val l = v.profils
            premier = id == v.compte.id && !v.compte.configure
            val p = id?.let { i -> l.firstOrNull { it.id == i } }
            existing = p
            if (p != null) { nom = p.nom; avatar = p.avatar; enfant = p.enfant }
            else {
                // Un avatar pas encore pris
                val pris = l.mapNotNull { it.avatar }.toSet()
                avatar = (avatars.firstOrNull { it.cle !in pris } ?: avatars.firstOrNull())?.cle
            }
        } catch (e: Exception) { error = e.message }
        loaded = true
    }
    val sorted = remember(avatars) { avatars.sortedBy { UNIVERS.indexOf(it.univers).let { i -> if (i < 0) 99 else i } } }
    val sel = avatars.firstOrNull { it.cle == avatar }
    val principal = existing?.principal == true
    val carousel = remember { FocusRequester() }
    val nameFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    // Création : on commence par le nom ; modification : par le carrousel, sur l'avatar actuel
    LaunchedEffect(loaded) {
        if (loaded) {
            val i = sorted.indexOfFirst { it.cle == avatar }.coerceAtLeast(0)
            listState.scrollToItem((i - 3).coerceAtLeast(0))
            delay(150)
            runCatching { if (existing == null) nameFocus.requestFocus() else carousel.requestFocus() }
        }
    }

    fun save() {
        if (busy) return
        val n = nom.trim()
        if (n.isEmpty() && !principal) { error = "Donne un nom au profil."; return }
        val av = avatar ?: return
        busy = true; error = null
        scope.launch {
            try {
                val e = existing
                if (e == null) {
                    val l = Profiles.create(n, av, enfant)
                    // Réglages de départ du nouveau profil
                    l.firstOrNull { it.nom.equals(n, ignoreCase = true) && !it.principal }?.let { p ->
                        session.setFor(p.id, "audioPref", audio)
                        session.setFor(p.id, "subtitlePref", soustitres)
                    }
                } else {
                    Profiles.update(e.id, if (principal) null else n, av, if (principal) null else enfant)
                    if (e.id == session.userId) session.avatar = av
                }
                onDone()
            } catch (x: Exception) { error = x.message }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize().background(Flex.Fond)) {
        AnimatedBackdrop(url = sel?.fond, modifier = Modifier.fillMaxSize(), settleMs = 250)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Flex.Fond.copy(alpha = 0.96f), 0.4f to Flex.Fond.copy(alpha = 0.82f), 0.72f to Flex.Fond.copy(alpha = 0.35f), 1f to Flex.Fond.copy(alpha = 0.55f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Flex.Fond)))

        Column(Modifier.padding(start = 56.dp, top = 30.dp).width(460.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Text(
                when { premier -> "BIENVENUE ! CRÉE TON PROFIL"; existing == null -> "NOUVEAU PROFIL"; principal -> "COMPTE PRINCIPAL"; else -> "MODIFIER LE PROFIL" },
                color = Flex.TexteDiscret, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                AvatarImage(sel, 112.dp, Modifier.border(3.dp, Color.White, CircleShape))
                Column {
                    Text(nom.ifBlank { "Nouveau profil" }, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    sel?.let { Text("Avatar : ${it.nom} · ${it.univers}", color = Flex.TexteDiscret, fontSize = 12.sp) }
                }
            }
            if (!principal) Field("Nom", nom, { nom = it.take(20) }, KeyboardType.Text, Modifier.focusRequester(nameFocus))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!principal) Chip("Profil enfant · ${if (enfant) "oui" else "non"}", enfant) { enfant = !enfant }
                if (existing == null) {
                    Chip("Audio · ${if (audio == "fr") "VF" else "VO"}", false) { audio = if (audio == "fr") "orig" else "fr" }
                    Chip("Sous-titres · ${when (soustitres) { "fr" -> "français"; "off" -> "non"; else -> "auto" }}", false) {
                        soustitres = when (soustitres) { "auto" -> "fr"; "fr" -> "off"; else -> "auto" }
                    }
                }
            }
            if (enfant && !principal) Text("Seulement les films et séries tous publics, avec les dessins animés en avant. Pas de TV en direct.", color = Flex.TexteDoux, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip(if (busy) "Enregistrement…" else if (existing == null || premier) "Créer le profil" else "Enregistrer", true, primary = true) { save() }
                // Premier lancement : « Plus tard » garde l'avatar proposé (pour ne plus revenir ici)
                Chip(if (premier) "Plus tard" else "Annuler", false) { if (premier) save() else onDone() }
                if (existing != null && !principal && existing?.id != session.userId) {
                    Chip(if (confirmDelete) "Confirmer la suppression" else "Supprimer", confirmDelete) {
                        if (!confirmDelete) confirmDelete = true
                        else scope.launch {
                            busy = true
                            try { Profiles.delete(existing!!.id); onDone() } catch (x: Exception) { error = x.message }
                            busy = false
                        }
                    }
                }
            }
            error?.let { Text(it, color = Color(0xFFFF9A9A), fontSize = 12.sp) }
        }

        // Carrousel des avatars : le fond et l'aperçu suivent l'avatar sous le curseur
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 26.dp)) {
            Row(Modifier.padding(start = 56.dp, end = 56.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                UNIVERS.forEach { u ->
                    Text(u.uppercase(), color = if (sel?.univers == u) Color.White else Flex.TexteDiscret, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
                Spacer(Modifier.weight(1f))
                Text("◀ ▶ pour parcourir · le fond change avec l'avatar", color = Flex.TexteDiscret, fontSize = 10.sp)
            }
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(start = 56.dp, end = 56.dp, top = 14.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(sorted, key = { _, a -> a.cle }) { i, a ->
                    val choisi = a.cle == avatar
                    var f by remember { mutableStateOf(false) }
                    val sc by animateFloatAsState(if (f) 1.3f else 1f, label = "zoom")
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.width(76.dp)) {
                        Surface(
                            onClick = { avatar = a.cle },
                            shape = ClickableSurfaceDefaults.shape(CircleShape),
                            colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
                            border = ClickableSurfaceDefaults.border(
                                border = if (choisi) androidx.tv.material3.Border(BorderStroke(2.dp, Flex.Accent), shape = CircleShape) else androidx.tv.material3.Border.None,
                                focusedBorder = androidx.tv.material3.Border(BorderStroke(3.dp, Color.White), shape = CircleShape),
                            ),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                            modifier = Modifier.size(58.dp).scale(sc)
                                .then(if (choisi) Modifier.focusRequester(carousel) else Modifier)
                                .onFocusChanged { f = it.isFocused; if (it.isFocused) avatar = a.cle },
                        ) {
                            Box {
                                AvatarImage(a, 58.dp)
                                if (choisi) Box(Modifier.align(Alignment.BottomEnd).size(16.dp).background(Flex.Accent, CircleShape), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Check, contentDescription = null, tint = Flex.Fond, modifier = Modifier.size(11.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(if (f) 6.dp else 0.dp))
                        Text(a.nom, color = if (f) Color.White else Flex.TexteDiscret, fontSize = 9.sp, fontWeight = if (f) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Chip(text: String, on: Boolean, primary: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) Flex.Accent else if (on) Color(0x40FFFFFF) else Flex.Verre,
            contentColor = if (primary) Flex.Fond else Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) { Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
}
