package fr.benplex.flexin.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.AdCompte
import fr.benplex.flexin.data.AdDetail
import fr.benplex.flexin.data.AdJournal
import fr.benplex.flexin.data.AdPlantage
import fr.benplex.flexin.data.AdLecture
import fr.benplex.flexin.data.AdVue
import fr.benplex.flexin.data.Admin
import fr.benplex.flexin.ui.components.BackButton
import fr.benplex.flexin.ui.components.BoutonDialogue
import fr.benplex.flexin.ui.components.ConfirmDialog
import fr.benplex.flexin.ui.components.PillButton
import fr.benplex.flexin.ui.components.TvKeyboard
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Ok = Color(0xFF6FE3B4)
private val Rouge = Color(0xFFFF9A9A)
private val Or = Color(0xFFF5C518)

private fun couleurStatut(c: AdCompte) = when {
    c.alerte != null -> Or
    c.statut == "regarde" -> Ok
    c.statut == "en_ligne" -> Flex.Accent
    c.statut == "suspendu" -> Rouge
    else -> Flex.TexteDiscret
}
private fun libelleStatut(c: AdCompte) = when (c.statut) {
    "regarde" -> "Regarde"; "en_ligne" -> "En ligne"; "suspendu" -> "Suspendu"; else -> "Hors ligne"
} + if (c.alerte != null) " · alerte" else ""

/**
 * Dashboard des admins (maquette A) : compteurs, lectures en cours (OK : message ou arrêt), comptes (OK : fiche du
 * compte avec ses appareils et les actions). Se met à jour toutes les 10 s tant qu'aucune fenêtre n'est ouverte.
 */
@Composable
fun DashboardScreen(onBack: () -> Unit) {
    var vue by remember { mutableStateOf<AdVue?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var lecture by remember { mutableStateOf<AdLecture?>(null) }
    var compte by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var journal by remember { mutableStateOf<List<AdJournal>?>(null) }
    var demandesOuvertes by remember { mutableStateOf(false) }
    var plantages by remember { mutableStateOf<List<AdPlantage>?>(null) }
    var tvMasse by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val premier = remember { FocusRequester() }

    LaunchedEffect(tick) {
        runCatching { Admin.vue() }.onSuccess { vue = it; erreur = null }.onFailure { erreur = it.message }
    }
    LaunchedEffect(Unit) { delay(150); runCatching { premier.requestFocus() } }
    // Mise à jour toutes les 10 s, pas pendant qu'une fenêtre est ouverte
    LaunchedEffect(lecture, compte, info, journal, demandesOuvertes, plantages, tvMasse) {
        if (lecture != null || compte != null || info != null || journal != null || demandesOuvertes || plantages != null || tvMasse) return@LaunchedEffect
        while (true) { delay(10_000); tick++ }
    }

    Box(Modifier.fillMaxSize().background(Flex.Fond)) {
        LazyColumn(
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 24.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BackButton(onBack)
                    Column(Modifier.weight(1f)) {
                        Text("Dashboard", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                        Text("Comptes, appareils et lectures en cours · mis à jour toutes les 10 s", color = Flex.TexteDiscret, fontSize = 11.sp)
                    }
                    val n = vue?.stats?.demandes ?: 0
                    PillButton(if (n > 0) "Demandes d'ajout · $n" else "Demandes d'ajout", null, { demandesOuvertes = true }, primary = n > 0)
                    PillButton("Code d'invitation", Icons.Filled.Add, {
                        scope.launch { info = runCatching { "Nouveau code (1 mois) : ${Admin.nouveauCode()}" }.getOrElse { it.message } }
                    }, Modifier.focusRequester(premier))
                    val np = vue?.stats?.plantages ?: 0
                    PillButton(if (np > 0) "Plantages · $np" else "Plantages", null, { scope.launch { plantages = runCatching { Admin.plantages() }.getOrElse { info = it.message; null } } })
                    PillButton("TV en direct", null, { tvMasse = true })
                    PillButton("Journal", null, { scope.launch { journal = runCatching { Admin.journal() }.getOrElse { info = it.message; null } } })
                }
            }
            erreur?.let { e -> item { Text("Erreur : $e", color = Rouge, fontSize = 12.sp) } }
            val v = vue
            if (v == null) { if (erreur == null) item { Text("Chargement…", color = Flex.TexteDoux, fontSize = 13.sp) } }
            else {
                item {
                    val s = v.stats
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tuile("Comptes", "${s.comptes}", "${s.admins} admins · ${s.suspendus} suspendu(s)", Color.White, Modifier.weight(1f))
                        Tuile("En lecture", "${s.lectures}", "${s.en4k} en 4K · ${s.transcodages} transcodage(s)", if (s.lectures > 0) Ok else Color.White, Modifier.weight(1f))
                        Tuile("Appareils", "${s.appareils}", "${s.actifsAuj} actifs aujourd'hui", Color.White, Modifier.weight(1f))
                        Tuile("Profils", "${s.profils}", "comptes compris", Color.White, Modifier.weight(1f))
                        Tuile("Alertes", "${s.alertes}", if (s.alertes > 0) "compte partagé ?" else "rien à signaler", if (s.alertes > 0) Or else Color.White, Modifier.weight(1f))
                    }
                }
                if (v.lectures.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(8.dp).background(Ok, CircleShape)); Text("En train de regarder", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(v.lectures, key = { it.session }) { l -> CarteLecture(l) { lecture = l } }
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                        listOf("Compte" to 2.2f, "Profils" to 0.7f, "Appareils" to 0.8f, "Statut" to 1.4f, "Dernière activité" to 1.3f).forEach { (t, w) ->
                            Text(t.uppercase(), color = Flex.TexteDiscret, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(w))
                        }
                    }
                }
                items(v.comptes, key = { it.id }) { c -> LigneCompte(c) { compte = c.id } }
            }
        }
    }

    // Lecture en cours : message ou arrêt
    lecture?.let { l ->
        if (!l.pilotable) {
            ConfirmDialog(l.titre, "${l.qui} · ${l.appareil}\n\nCet appareil ne peut pas être piloté à distance (site Flexin ou appli non compatible).",
                listOf(BoutonDialogue("OK", null, primary = true) { lecture = null }), onDismiss = { lecture = null })
        } else {
            val envoyer = { texte: String -> lecture = null; scope.launch { info = runCatching { Admin.message(l.session, texte); "Message envoyé à ${l.qui}." }.getOrElse { it.message } } }
            ConfirmDialog(
                l.titre, "${l.qui} · ${l.appareil} · ${listOfNotNull(l.qualite, l.mode).joinToString(" · ")}",
                listOf(
                    BoutonDialogue("Message : le serveur redémarre dans 10 min", Icons.AutoMirrored.Filled.Message) { envoyer("Le serveur va redémarrer dans 10 minutes.") },
                    BoutonDialogue("Message : merci d'arrêter la lecture", Icons.AutoMirrored.Filled.Message) { envoyer("Merci d'arrêter la lecture, le serveur a besoin de souffler.") },
                    BoutonDialogue("Arrêter la lecture", Icons.Filled.Stop) {
                        lecture = null
                        scope.launch { info = runCatching { Admin.arreter(l.session); tick++; "Lecture arrêtée." }.getOrElse { it.message } }
                    },
                    BoutonDialogue("Annuler", Icons.Filled.Close) { lecture = null },
                ),
                onDismiss = { lecture = null },
            )
        }
    }
    if (tvMasse) TvEnMasse(vue?.comptes.orEmpty().filter { !it.admin }, onClose = { tvMasse = false; tick++ })
    compte?.let { id -> FicheCompte(id, onClose = { compte = null; tick++ }) }
    info?.let { m -> ConfirmDialog("Dashboard", m, listOf(BoutonDialogue("OK", null, primary = true) { info = null }), onDismiss = { info = null }) }
    journal?.let { j -> Journal(j) { journal = null } }
    plantages?.let { l ->
        PlantagesDialog(l, onClose = { plantages = null; tick++ }, onVider = { scope.launch { runCatching { Admin.viderPlantages() }; plantages = emptyList() } })
    }
    if (demandesOuvertes) DemandesAjout { demandesOuvertes = false; tick++ }
}

@Composable
private fun Tuile(label: String, valeur: String, sous: String, couleur: Color, modifier: Modifier) {
    Column(modifier.background(Flex.Surface, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label.uppercase(), color = Flex.TexteDiscret, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Text(valeur, color = couleur, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
        Text(sous, color = Flex.TexteDiscret, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CarteLecture(l: AdLecture, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Flex.Surface, focusedContainerColor = Color(0xFF22304A)),
        border = ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(BorderStroke(1.dp, Ok.copy(alpha = 0.3f))),
            focusedBorder = androidx.tv.material3.Border(BorderStroke(2.dp, Color.White)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        modifier = Modifier.width(330.dp),
    ) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = "${Flexin.api.session.server}/Items/${l.item}/Images/Backdrop/0?maxWidth=240&quality=70", contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.width(72.dp).height(40.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF1C2438)),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(l.titre, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${l.qui} · ${l.appareil ?: ""}", color = Flex.TexteDoux, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x1FFFFFFF), RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxWidth(l.pct / 100f).height(3.dp).background(Flex.Accent, RoundedCornerShape(2.dp)))
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(listOfNotNull(l.qualite, l.mode).joinToString(" · "), color = Flex.TexteDiscret, fontSize = 9.sp)
                Text(if (l.pause) "En pause" else (l.reseau ?: ""), color = Flex.TexteDiscret, fontSize = 9.sp)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun LigneCompte(c: AdCompte, onClick: () -> Unit) {
    val coul = couleurStatut(c)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when { c.alerte != null -> Or.copy(alpha = 0.07f); c.statut == "regarde" -> Ok.copy(alpha = 0.06f); else -> Flex.Surface },
            focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = Flex.Fond,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(2.2f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(26.dp).background(Flex.Accent, CircleShape), contentAlignment = Alignment.Center) {
                    Text(c.nom.take(1).uppercase(), color = Flex.Fond, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                }
                Column {
                    Text(c.nom, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    val sous = if (c.admin) "Admin" else c.invitation?.let { it.par?.let { p -> "Invité par $p" } ?: it.note ?: "Invité" }
                    sous?.let { Text(it, fontSize = 9.sp, color = Flex.TexteDiscret) }
                    c.note?.let { Text("📝 $it", fontSize = 9.sp, color = Color(0xFFF5D76E), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            Text("${c.profils}", fontSize = 13.sp, modifier = Modifier.weight(0.7f))
            Text("${c.appareils}", fontSize = 13.sp, modifier = Modifier.weight(0.8f))
            Row(Modifier.weight(1.4f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).background(coul, CircleShape))
                Text(libelleStatut(c), color = coul, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Text(Admin.depuis(c.derniere), fontSize = 12.sp, modifier = Modifier.weight(1.3f))
        }
    }
}

/** Fiche d'un compte : profils, appareils (OK : déconnecter), actions (chacune confirmée). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FicheCompte(id: String, onClose: () -> Unit) {
    var d by remember { mutableStateOf<AdDetail?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var aConfirmer by remember { mutableStateOf<Pair<String, suspend () -> String>?>(null) }
    var noteOuverte by remember { mutableStateOf(false) }
    var recharge by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val premier = remember { FocusRequester() }
    LaunchedEffect(recharge) { runCatching { Admin.detail(id) }.onSuccess { d = it }.onFailure { erreur = it.message } }
    LaunchedEffect(d != null) { if (d != null) { delay(100); runCatching { premier.requestFocus() } } }

    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.width(560.dp).heightIn(max = 500.dp).background(Flex.Surface, RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val c = d
            if (c == null) { Text(erreur ?: "Chargement…", color = if (erreur != null) Rouge else Flex.TexteDoux, fontSize = 13.sp); return@Column }
            Text(c.nom, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(listOfNotNull(
                if (c.admin) "Admin" else null,
                c.invitation?.let { "Invité" + (it.par?.let { p -> " par $p" } ?: "") + (it.code?.let { k -> " · code $k" } ?: "") },
                if (c.suspendu) "accès suspendu" else null,
            ).joinToString(" · "), color = Flex.TexteDiscret, fontSize = 11.sp)
            c.alerte?.let {
                Text((if (it.niveau == "probable") "Partage probable : " else "À surveiller : ") + it.texte, color = Color(0xFFF5D76E), fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().background(Or.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(10.dp))
            }
            Text("PROFILS (${c.profils.size})", color = Flex.TexteDiscret, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text(c.profils.joinToString("   ") { it.nom + if (it.enfant) " (enfant)" else "" }, color = Color.White, fontSize = 12.sp)
            Text("APPAREILS (${c.appareils.size})", color = Flex.TexteDiscret, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            c.appareils.forEachIndexed { i, a ->
                Surface(
                    onClick = {
                        if (!c.admin) aConfirmer = "Déconnecter « ${a.nom} » ?" to suspend { Admin.deconnecter(c.id, a.id); recharge++; "Appareil déconnecté." }
                    },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    colors = ClickableSurfaceDefaults.colors(containerColor = Color(0x0DFFFFFF), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = Flex.Fond),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
                    modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(premier) else Modifier),
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(7.dp).background(if (a.enLecture) Ok else Flex.TexteDiscret, CircleShape))
                        Column(Modifier.weight(1f)) {
                            Text((a.nom ?: "?") + if (a.tv) " · TV" else "", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(listOfNotNull(a.app, a.profil, a.reseau, Admin.depuis(a.derniere)).joinToString(" · "), fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!c.admin) Text("Déconnecter", fontSize = 10.sp, color = Rouge)
                    }
                }
            }
            if (!c.admin) {
                Text("TV EN DIRECT", color = Flex.TexteDiscret, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Site : ${if (c.tv.web) "oui" else "non"}", null, {
                        scope.launch { message = runCatching { Admin.tvAcces(listOf(c.id), web = !c.tv.web); recharge++; "TV en direct sur le site : ${if (c.tv.web) "retirée" else "autorisée"}." }.getOrElse { it.message } }
                    })
                    PillButton("Appli TV : ${if (c.tv.app) "oui" else "non"}", null, {
                        scope.launch { message = runCatching { Admin.tvAcces(listOf(c.id), app = !c.tv.app); recharge++; "TV en direct dans l'appli : ${if (c.tv.app) "retirée" else "autorisée"}." }.getOrElse { it.message } }
                    })
                }
            }
            Text("NOTE", color = Flex.TexteDiscret, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Surface(
                onClick = { noteOuverte = true },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                colors = ClickableSurfaceDefaults.colors(containerColor = Color(0x0DFFFFFF), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = Flex.Fond),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(c.note ?: "Ajouter une note…", fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
            message?.let { Text(it, color = Color.White, fontSize = 12.sp) }
            Spacer(Modifier.height(2.dp))
            if (c.admin) {
                Text("Compte admin : pas d'action ici.", color = Flex.TexteDiscret, fontSize = 11.sp)
                PillButton("Fermer", null, onClose, if (c.appareils.isEmpty()) Modifier.focusRequester(premier) else Modifier)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Nouveau mot de passe", null, {
                        aConfirmer = "Donner un mot de passe provisoire à ${c.nom} ?" to suspend { "Mot de passe provisoire : ${Admin.motDePasse(c.id)}\n(à transmettre à ${c.nom})" }
                    }, if (c.appareils.isEmpty()) Modifier.focusRequester(premier) else Modifier)
                    PillButton("Tout déconnecter", null, {
                        aConfirmer = "Déconnecter tous les appareils de ${c.nom} ?" to suspend { val n = Admin.deconnecter(c.id); recharge++; "$n appareil(s) déconnecté(s)." }
                    })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(if (c.suspendu) "Réactiver l'accès" else "Suspendre l'accès", null, {
                        aConfirmer = (if (c.suspendu) "Réactiver l'accès de ${c.nom} ?" else "Suspendre l'accès de ${c.nom} ? Il ne pourra plus rien regarder.") to suspend {
                            Admin.suspendre(c.id, actif = c.suspendu); recharge++; if (c.suspendu) "Accès réactivé." else "Accès suspendu."
                        }
                    })
                    PillButton("Supprimer le compte", null, {
                        aConfirmer = "Supprimer le compte ${c.nom} et ses ${c.profils.size} profil(s) ? Sans retour possible." to suspend { Admin.supprimer(c.id); onClose(); "" }
                    })
                    PillButton("Fermer", null, onClose)
                }
            }
        }
    }
    if (noteOuverte) NoteDialog(d?.note.orEmpty(), onClose = { noteOuverte = false }) { texte ->
        noteOuverte = false
        scope.launch { message = runCatching { Admin.noter(id, texte); recharge++; "Note enregistrée." }.getOrElse { it.message } }
    }
    aConfirmer?.let { (question, action) ->
        ConfirmDialog(question, null, listOf(
            BoutonDialogue("Annuler", Icons.Filled.Close) { aConfirmer = null },
            BoutonDialogue("Confirmer", null, primary = true) {
                aConfirmer = null
                scope.launch { message = runCatching { action() }.getOrElse { it.message }?.takeIf { it.isNotEmpty() } }
            },
        ), onDismiss = { aConfirmer = null })
    }
}

/** TV en direct : accès de tous les comptes (hors admins) d'un coup, sur le site et/ou dans l'appli TV. */
@Composable
private fun TvEnMasse(comptes: List<AdCompte>, onClose: () -> Unit) {
    var message by remember { mutableStateOf<String?>(null) }
    var aConfirmer by remember { mutableStateOf<Triple<String, Boolean?, Boolean?>?>(null) }
    var tick by remember { mutableStateOf(0) }
    var liste by remember { mutableStateOf(comptes) }
    val scope = rememberCoroutineScope()
    val premier = remember { FocusRequester() }
    LaunchedEffect(tick) { if (tick > 0) runCatching { Admin.vue() }.onSuccess { v -> liste = v.comptes.filter { !it.admin } } }
    LaunchedEffect(Unit) { delay(100); runCatching { premier.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.width(560.dp).heightIn(max = 500.dp).background(Flex.Surface, RoundedCornerShape(16.dp)).verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("TV en direct", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text("Qui peut l'utiliser. Les admins ont toujours tout. Pour un seul compte : Gérer, puis TV en direct.", color = Flex.TexteDiscret, fontSize = 11.sp)
            Text("Site : ${liste.count { it.tv.web }} compte(s) sur ${liste.size}", color = Color.White, fontSize = 13.sp)
            Text("Appli TV : ${liste.count { it.tv.app }} compte(s) sur ${liste.size}", color = Color.White, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Site : tous", null, { aConfirmer = Triple("Autoriser la TV en direct sur le site à ${liste.size} compte(s) ?", true, null) }, Modifier.focusRequester(premier))
                PillButton("Site : aucun", null, { aConfirmer = Triple("Retirer la TV en direct sur le site à ${liste.size} compte(s) ?", false, null) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Appli : tous", null, { aConfirmer = Triple("Autoriser la TV en direct dans l'appli à ${liste.size} compte(s) ?", null, true) })
                PillButton("Appli : aucun", null, { aConfirmer = Triple("Retirer la TV en direct dans l'appli à ${liste.size} compte(s) ?", null, false) })
            }
            message?.let { Text(it, color = Color.White, fontSize = 12.sp) }
            PillButton("Fermer", null, onClose)
        }
    }
    aConfirmer?.let { (question, web, app) ->
        ConfirmDialog(question, null, listOf(
            BoutonDialogue("Annuler", Icons.Filled.Close) { aConfirmer = null },
            BoutonDialogue("Confirmer", null, primary = true) {
                aConfirmer = null
                scope.launch { message = runCatching { Admin.tvAcces(liste.map { it.id }, web, app); tick++; "Fait pour ${liste.size} compte(s)." }.getOrElse { it.message } }
            },
        ), onDismiss = { aConfirmer = null })
    }
}

/** Journal d'activité : Jellyfin (connexions, comptes) et Flexin (inscriptions, actions du Dashboard). */
@Composable
private fun Journal(items: List<AdJournal>, onClose: () -> Unit) {
    val premier = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { premier.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(600.dp).heightIn(max = 480.dp).background(Flex.Surface, RoundedCornerShape(16.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Journal d'activité", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(items.size) { i ->
                    val e = items[i]
                    var f by remember { mutableStateOf(false) }
                    Column(
                        Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(premier) else Modifier)
                            .onFocusChanged { f = it.isFocused }.focusable()
                            .background(if (f) Color(0x1FFFFFFF) else Color.Transparent, RoundedCornerShape(6.dp)).padding(6.dp),
                    ) {
                        Text("${e.date.take(16).replace('T', ' ')} · ${e.source}", color = Flex.TexteDiscret, fontSize = 9.sp)
                        Text(e.texte, color = Color.White, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** Demandes d'ajout (Seerr) à valider : V vert = accepter (le téléchargement démarre), X rouge = refuser. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DemandesAjout(onClose: () -> Unit) {
    var liste by remember { mutableStateOf<List<fr.benplex.flexin.data.AdDemande>?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val premier = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { Admin.demandes() }.onSuccess { liste = it }.onFailure { erreur = it.message } }
    LaunchedEffect(liste?.size) { delay(120); runCatching { premier.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(640.dp).heightIn(max = 500.dp).background(Flex.Surface, RoundedCornerShape(16.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Demandes d'ajout", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            message?.let { Text(it, color = Flex.TexteDoux, fontSize = 12.sp) }
            val l = liste
            when {
                l == null -> Text(erreur ?: "Chargement…", color = if (erreur != null) Rouge else Flex.TexteDoux, fontSize = 13.sp)
                l.isEmpty() -> {
                    Text("Aucune demande en attente.", color = Flex.TexteDoux, fontSize = 13.sp)
                    PillButton("Fermer", null, onClose, Modifier.focusRequester(premier))
                }
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(l, key = { it.id }) { r ->
                        Row(
                            Modifier.fillMaxWidth().background(Color(0x0DFFFFFF), RoundedCornerShape(12.dp)).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            AsyncImage(model = r.affiche, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.width(46.dp).height(69.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF1C2438)))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(r.titre + (r.annee?.let { " ($it)" } ?: ""), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOf(if (r.type == "tv") "Série" + (r.saisons?.let { " · $it saison(s)" } ?: "") else "Film", "demandé par ${r.qui}", Admin.depuis(r.le)).joinToString(" · "),
                                    color = Flex.TexteDiscret, fontSize = 10.sp)
                                r.resume?.let { Text(it, color = Flex.TexteDoux, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            }
                            fun decider(ok: Boolean) {
                                scope.launch {
                                    runCatching { Admin.valider(r.id, ok) }
                                        .onSuccess { liste = liste?.filter { it.id != r.id }; message = if (ok) "« ${r.titre} » accepté : le téléchargement démarre." else "« ${r.titre} » refusé." }
                                        .onFailure { message = it.message }
                                }
                            }
                            BoutonRond(Icons.Filled.Check, Color(0xFF1F8A5B), "Accepter", if (r == l.first()) Modifier.focusRequester(premier) else Modifier) { decider(true) }
                            BoutonRond(Icons.Filled.Close, Color(0xFFC0392B), "Refuser") { decider(false) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BoutonRond(icone: androidx.compose.ui.graphics.vector.ImageVector, couleur: Color, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(containerColor = couleur, focusedContainerColor = couleur, contentColor = Color.White, focusedContentColor = Color.White),
        border = ClickableSurfaceDefaults.border(focusedBorder = androidx.tv.material3.Border(BorderStroke(3.dp, Color.White))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.12f),
        modifier = modifier.size(44.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            androidx.tv.material3.Icon(icone, contentDescription = label, modifier = Modifier.size(24.dp))
        }
    }
}

/** Note sur un compte : le texte s'écrit avec le clavier de l'appli (vide = note supprimée). */
@Composable
private fun NoteDialog(initiale: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var texte by remember { mutableStateOf(initiale) }
    val premiere = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { premiere.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.width(520.dp).background(Flex.Surface, RoundedCornerShape(16.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Note", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                texte.ifEmpty { "Écris ici…" } + "▏", color = if (texte.isEmpty()) Flex.TexteDiscret else Color.White, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().background(Color(0x0DFFFFFF), RoundedCornerShape(8.dp)).padding(12.dp),
            )
            TvKeyboard(
                onText = { if (texte.length < 200) texte += it }, onBackspace = { texte = texte.dropLast(1) }, onClear = { texte = "" },
                onDone = { onSave(texte.trim()) }, doneLabel = "Enregistrer", firstKey = premiere, compact = true,
            )
        }
    }
}

/** Plantages de l'appli (rapports envoyés par les TV) : OK sur une ligne déplie l'erreur complète. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PlantagesDialog(items: List<AdPlantage>, onClose: () -> Unit, onVider: () -> Unit) {
    val premier = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { premier.requestFocus() } }
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(640.dp).heightIn(max = 500.dp).background(Flex.Surface, RoundedCornerShape(16.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Plantages de l'appli", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (items.isNotEmpty()) PillButton("Vider la liste", null, onVider)
            }
            if (items.isEmpty()) {
                Text("Aucun plantage enregistré.", color = Flex.TexteDoux, fontSize = 13.sp)
                PillButton("Fermer", null, onClose, Modifier.focusRequester(premier))
            } else LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(items.size) { i ->
                    val e = items[i]
                    var ouvert by remember { mutableStateOf(false) }
                    Surface(
                        onClick = { ouvert = !ouvert },
                        modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(premier) else Modifier),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors = ClickableSurfaceDefaults.colors(containerColor = Color(0x0DFFFFFF), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = Flex.Fond),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(
                                "${e.date.take(16).replace('T', ' ')} · ${e.qui} · v${e.version}" + (if (e.n > 1) " · ×${e.n}" else ""),
                                fontSize = 9.sp, color = if (ouvert) Flex.Fond else Flex.TexteDiscret,
                            )
                            Text(e.trace.lineSequence().firstOrNull().orEmpty(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = if (ouvert) 3 else 1, overflow = TextOverflow.Ellipsis)
                            if (ouvert) {
                                Text(listOf(e.appareil, "Android ${e.android}", if (e.ecran.isNotEmpty()) "écran : ${e.ecran}" else null).filterNotNull().joinToString(" · "), fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp))
                                Text(e.trace.lineSequence().drop(1).take(14).joinToString("\n"), fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
