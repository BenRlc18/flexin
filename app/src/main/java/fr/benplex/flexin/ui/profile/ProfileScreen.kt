package fr.benplex.flexin.ui.profile

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.launch
import fr.benplex.flexin.data.LiveTv
import fr.benplex.flexin.data.ServeurAdmin
import fr.benplex.flexin.data.TestTv
import fr.benplex.flexin.data.Updater
import fr.benplex.flexin.data.Admin
import fr.benplex.flexin.data.Profiles
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.benplex.flexin.BuildConfig
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.cast.Cast
import kotlinx.coroutines.delay
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import fr.benplex.flexin.ui.components.BackButton
import fr.benplex.flexin.ui.components.FlexinLogo
import fr.benplex.flexin.ui.components.PillButton
import fr.benplex.flexin.ui.theme.Flex

/** Un réglage à choix : OK ou → passe à la valeur suivante, ← revient à la précédente. */
private data class Choice(val key: String, val label: String)

private val audioChoices = listOf(Choice("fr", "Français"), Choice("en", "Anglais"), Choice("orig", "Version originale"))
private val subtitleChoices = listOf(
    Choice("auto", "Seulement les forcés"),
    Choice("fr", "Toujours en français"),
    Choice("off", "Désactivés"),
)
private val castChoices = listOf(Choice("oui", "Oui"), Choice("non", "Non"))
private val autoChoices = listOf(Choice("non", "Non, demander « Qui regarde ? »"), Choice("oui", "Oui, sur cet appareil"))
private val qualityChoices = listOf(
    Choice("auto", "Auto (selon la TV)"),
    Choice("orig", "4K (qualité d’origine)"),
    Choice("1080", "1080p (connexion moyenne)"),
    Choice("720", "720p (connexion lente)"),
)

private enum class Rubrique(val titre: String, val icone: ImageVector) {
    Lecture("Lecture", Icons.Filled.PlayArrow),
    Profil("Profil", Icons.Filled.Person),
    Appareil("Cet appareil", Icons.Filled.Tv),
    Direct("TV en direct", Icons.Filled.LiveTv),
    Admin("Administration", Icons.Filled.AdminPanelSettings),
}

/**
 * Paramètres : un menu de rubriques à gauche (le curseur dessus affiche la rubrique), les réglages à droite.
 * ← depuis un réglage revient au menu ; → ou OK change la valeur.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ProfileScreen(
    onLogout: () -> Unit,
    onBack: () -> Unit,
    onProfils: () -> Unit = {},
    onDashboard: () -> Unit = {},
    onTv: () -> Unit = {},
) {
    val session = Flexin.api.session
    val etat = LiveTv.etat
    LaunchedEffect(Unit) { LiveTv.refresh() }
    val rubriques = Rubrique.entries.filter {
        when (it) {
            Rubrique.Direct -> session.isDefaultServer && (etat?.visible == true || etat?.admin == true)
            Rubrique.Admin -> Admin.visible
            else -> true
        }
    }
    var courante by remember { mutableStateOf(Rubrique.Lecture) }
    val rail = remember { Rubrique.entries.associateWith { FocusRequester() } }
    LaunchedEffect(Unit) { runCatching { rail.getValue(Rubrique.Lecture).requestFocus() } }

    Row(Modifier.fillMaxSize().background(Flex.Fond)) {
        Column(
            Modifier.width(260.dp).fillMaxHeight().background(Color(0x0DFFFFFF)).padding(horizontal = 20.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BackButton(onBack)
                FlexinLogo(height = 20.dp)
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(start = 6.dp)) {
                Box(Modifier.size(40.dp).background(Flex.Accent, CircleShape), contentAlignment = Alignment.Center) {
                    Text((session.userName ?: "?").take(1).uppercase(), color = Flex.Fond, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Column {
                    Text(session.userName ?: "", color = Flex.Texte, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("Paramètres", color = Flex.TexteDiscret, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            val focus = LocalFocusManager.current
            rubriques.forEach { r ->
                Surface(
                    onClick = { focus.moveFocus(FocusDirection.Right) },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (r == courante) Color(0x26FFFFFF) else Color.Transparent, contentColor = Color.White,
                        focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
                    modifier = Modifier.fillMaxWidth().focusRequester(rail.getValue(r)).onFocusChanged { if (it.isFocused) courante = r },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        androidx.tv.material3.Icon(r.icone, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(r.titre, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text("Flexin ${BuildConfig.VERSION_NAME}", color = Flex.Separateur, fontSize = 10.sp, modifier = Modifier.padding(start = 6.dp))
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 56.dp, vertical = 36.dp)
                .focusProperties { left = rail.getValue(courante) },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(courante.titre, color = Flex.Texte, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Column(Modifier.width(620.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (courante) {
                    Rubrique.Lecture -> PanneLecture()
                    Rubrique.Profil -> PanneProfil(onProfils)
                    Rubrique.Appareil -> PanneAppareil(onLogout)
                    Rubrique.Direct -> PanneDirect(onTv)
                    Rubrique.Admin -> PanneAdmin(onDashboard)
                }
            }
        }
    }
}

@Composable
private fun Legende(texte: String) = Text(texte, color = Flex.TexteDoux, fontSize = 12.sp, lineHeight = 17.sp)

@Composable
private fun PanneLecture() {
    val session = Flexin.api.session
    var audio by remember { mutableStateOf(session.audioPref) }
    var subs by remember { mutableStateOf(session.subtitlePref) }
    var quality by remember { mutableStateOf(session.qualityPref) }
    Legende("Appliqué à chaque lecture sur cette TV. Tu peux toujours changer pendant le film.")
    SettingRow("Langue audio", audioChoices, audio) { audio = it; session.audioPref = it }
    SettingRow("Sous-titres", subtitleChoices, subs) { subs = it; session.subtitlePref = it }
    SettingRow("Qualité", qualityChoices, quality) { quality = it; session.qualityPref = it }
}

@Composable
private fun PanneProfil(onProfils: () -> Unit) {
    val session = Flexin.api.session
    if (!Profiles.available) {
        Legende("Ce compte n’a qu’un seul profil.")
        return
    }
    // Ce profil se lance tout seul à l'ouverture sur cet appareil (case de « Qui regarde ? »)
    var auto by remember { mutableStateOf(session.autoProfil != null && session.autoProfil == session.userId) }
    Legende("Les profils séparent les listes, les historiques et les restrictions de chacun.")
    SettingRow("Lancer ce profil à l'ouverture", autoChoices, if (auto) "oui" else "non") {
        auto = it == "oui"
        session.autoProfil = if (auto) session.userId else null
    }
    Row { PillButton("Changer de profil", null, onProfils) }
}

@Composable
private fun PanneAppareil(onLogout: () -> Unit) {
    val session = Flexin.api.session
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmLogout by remember { mutableStateOf(false) }
    if (session.isDefaultServer) {
        var cast by remember { mutableStateOf(session.castActif) }
        SettingRow("Recevoir les lectures de Flexin web", castChoices, if (cast) "oui" else "non") {
            cast = it == "oui"
            session.castActif = cast
            if (cast) Cast.demarrer(context) else Cast.arreter(context)
        }
        // Android 10 et plus : sans « Superposition », l'appli ne s'ouvre pas toute seule à l'arrivée d'un cast
        var ouverture by remember { mutableStateOf(Cast.ouvertureAutorisee(context)) }
        LaunchedEffect(Unit) { while (true) { delay(1_000); ouverture = Cast.ouvertureAutorisee(context) } }
        if (cast && !ouverture) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Pour que Flexin s'ouvre tout seul quand l'appli est fermée, autorise-le à s'afficher par-dessus les autres applis.",
                    color = Flex.TexteDoux, fontSize = 11.sp, modifier = Modifier.weight(1f),
                )
                PillButton("Autoriser", null, {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}"))
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                })
            }
        }
    }
    val p = Updater.progress
    val libelle = when {
        p != null -> "Téléchargement… ${(p * 100).toInt()} %"
        Updater.available -> "Mettre à jour vers v${Updater.latest}"
        else -> "À jour · v${BuildConfig.VERSION_NAME} (revérifier)"
    }
    Row { PillButton(libelle, null, { if (Updater.available) Updater.install(context) else scope.launch { Updater.check(force = true) } }, primary = Updater.available) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!confirmLogout) {
            PillButton("Se déconnecter", Icons.AutoMirrored.Filled.Logout, { confirmLogout = true })
        } else {
            Text("Vraiment se déconnecter ?", color = Flex.TexteDoux, fontSize = 12.sp)
            PillButton("Oui", null, onLogout, primary = true)
            PillButton("Annuler", null, { confirmLogout = false })
        }
    }
}

@Composable
private fun PanneDirect(onTv: () -> Unit) {
    val etat = LiveTv.etat
    Legende("Tes codes utilisateur donnent accès aux serveurs de chaînes. Ils ne sont demandés qu’une fois.")
    etat?.serveurs.orEmpty().forEach { sv ->
        Row(Modifier.fillMaxWidth().background(Color(0x14FFFFFF), RoundedCornerShape(10.dp)).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(sv.nom, color = Flex.Texte, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(if (sv.code != null) "Code enregistré" else "Pas de code", color = if (sv.code != null) Color(0xFF6FE3B4) else Flex.TexteDiscret, fontSize = 12.sp)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton("Ouvrir la TV en direct", null, onTv, primary = true)
        PillButton("Mes codes", null, { LiveTv.ouvrirCodes = true; onTv() })
    }
    if (etat?.admin == true) {
        Spacer(Modifier.height(10.dp))
        Text("Serveurs (administrateurs)", color = Flex.Texte, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        ServeursAdmin()
    }
}

/** Réglages des serveurs TV pour les admins : visibilité, lecture directe, test. L'ajout et la modification se font sur le site web. */
@Composable
private fun ServeursAdmin() {
    val scope = rememberCoroutineScope()
    var liste by remember { mutableStateOf<List<ServeurAdmin>?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var confirmer by remember { mutableStateOf<String?>(null) }
    var enCours by remember { mutableStateOf<String?>(null) }
    val tests = remember { mutableStateMapOf<String, TestTv>() }
    LaunchedEffect(Unit) { runCatching { LiveTv.adminServeurs() }.onSuccess { liste = it }.onFailure { erreur = it.message ?: "Impossible de lire les serveurs." } }

    fun regler(sv: ServeurAdmin, ouvert: Boolean? = null, direct: Boolean? = null) {
        scope.launch {
            runCatching { LiveTv.adminReglage(sv.id, ouvert, direct) }
                .onSuccess {
                    liste = liste?.map { if (it.id == sv.id) it.copy(ouvert = ouvert ?: it.ouvert, direct = direct ?: it.direct) else it }
                    erreur = null
                    runCatching { LiveTv.refresh() }
                }
                .onFailure { erreur = it.message ?: "Réglage refusé." }
        }
    }

    erreur?.let { Text(it, color = Color(0xFFFF9A9A), fontSize = 12.sp) }
    if (liste == null && erreur == null) Legende("Chargement…")
    liste.orEmpty().forEach { sv ->
        Column(Modifier.fillMaxWidth().background(Color(0x14FFFFFF), RoundedCornerShape(12.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(sv.nom, color = Flex.Texte, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(if (sv.ouvert) "Visible pour tous" else "Admins seulement", color = if (sv.ouvert) Color(0xFF6FE3B4) else Flex.TexteDiscret, fontSize = 11.sp)
            }
            Text(
                "${if (sv.type == "m3u") "Liste M3U" else "Xtream"} · réseau ${sv.reseauNom} · ${sv.comptes.size} compte${if (sv.comptes.size > 1) "s" else ""}",
                color = Flex.TexteDoux, fontSize = 11.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(
                    when { sv.ouvert -> "Rendre privé"; confirmer == sv.id -> "Confirmer : visible par tous"; else -> "Rendre visible pour tous" }, null,
                    {
                        if (sv.ouvert) regler(sv, ouvert = false)
                        else if (confirmer == sv.id) { confirmer = null; regler(sv, ouvert = true) }
                        else confirmer = sv.id
                    },
                )
                PillButton(if (sv.direct) "Lecture directe : oui" else "Lecture directe : non", null, { regler(sv, direct = !sv.direct) })
                PillButton(if (enCours == sv.id) "Test…" else "Tester", null, {
                    if (enCours == null) {
                        enCours = sv.id
                        scope.launch {
                            tests[sv.id] = runCatching { LiveTv.adminTest(sv.id) }.getOrElse { TestTv("erreur", it.message ?: "Test impossible.") }
                            enCours = null
                        }
                    }
                })
            }
            tests[sv.id]?.let { Text(it.message, color = if (it.etat == "ok") Color(0xFF6FE3B4) else Color(0xFFFF9A9A), fontSize = 11.sp, lineHeight = 15.sp) }
        }
    }
    if (liste != null) Legende("Pour ajouter, modifier ou supprimer un serveur : site web Flexin › Paramètres › TV en direct (plus pratique avec un clavier).")
}

@Composable
private fun PanneAdmin(onDashboard: () -> Unit) {
    Legende("Comptes, appareils, demandes d’ajout, codes d’invitation et journal de plantages.")
    Row { PillButton("Ouvrir le Dashboard", null, onDashboard, primary = true) }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingRow(title: String, choices: List<Choice>, current: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    val idx = choices.indexOfFirst { it.key == current }.coerceAtLeast(0)
    fun suivant() = onChange(choices[(idx + 1) % choices.size].key)
    Surface(
        onClick = { suivant() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x14FFFFFF), contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        // → change la valeur ; ← n'est pas pris ici : il ramène au menu des rubriques
        modifier = modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) { suivant(); true } else false
        },
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${choices[idx].label} ›", fontSize = 12.sp)
        }
    }
}
