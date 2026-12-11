package fr.benplex.flexin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import fr.benplex.flexin.BuildConfig
import fr.benplex.flexin.data.Updater
import kotlinx.coroutines.launch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.ui.theme.Flex

/** Entrées du menu de la pastille de profil. */
enum class ProfileAction { Compte, Parametres, Deconnexion, Profils, Dashboard, Tutoriel }

/**
 * Pastille de profil (initiale de l'utilisateur) qui ouvre un menu déroulant :
 * Compte, Paramètres, Déconnexion. La déconnexion demande confirmation dans le menu même.
 * Retour ferme le menu, et le focus revient sur la pastille.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ProfileMenu(onAction: (ProfileAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var refocus by remember { mutableStateOf(false) }
    val avatar = remember { FocusRequester() }
    val avatarSize = 30.dp

    fun close() { open = false; refocus = true }
    // Nouvelle version publiée ? (vérifié au plus toutes les 6 h)
    LaunchedEffect(Unit) { Updater.check() }

    LaunchedEffect(open, refocus) {
        if (!open && refocus) {
            refocus = false
            repeat(3) {
                withFrameNanos { }
                if (runCatching { avatar.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }

    Box {
        Surface(
            onClick = { open = true },
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            colors = ClickableSurfaceDefaults.colors(containerColor = Flex.Accent, focusedContainerColor = Color.White),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
            modifier = Modifier.size(avatarSize).focusRequester(avatar),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // Avatar du profil s'il est connu, sinon l'initiale
                val av = fr.benplex.flexin.data.Profiles.avatar(Flexin.api.session.avatar)
                if (av != null) fr.benplex.flexin.ui.profile.AvatarImage(av, avatarSize)
                else Text(
                    (Flexin.api.session.userName ?: "?").take(1).uppercase(),
                    color = Flex.Fond, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                )
            }
        }
        // Pastille jaune « 1 » : une mise à jour de l'appli est disponible
        if (Updater.available) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-4).dp).size(14.dp)
                    .background(Flex.Etoile, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("1", color = Flex.Fond, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
        }

        if (open) {
            val offsetY = with(LocalDensity.current) { (avatarSize + 8.dp).roundToPx() }
            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(0, offsetY),
                onDismissRequest = { close() },
                properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
            ) {
                MenuPanel(onAction = { a -> close(); onAction(a) })
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun MenuPanel(onAction: (ProfileAction) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }

    // Le popup n'est pas forcément mesuré à la première image : on réessaie de poser le focus quelques images
    LaunchedEffect(confirm) {
        focused = false
        repeat(10) {
            withFrameNanos { }
            runCatching { first.requestFocus() }
            if (focused) return@LaunchedEffect
        }
    }

    Surface(
        modifier = Modifier.width(210.dp),
        shape = RoundedCornerShape(12.dp),
        colors = SurfaceDefaults.colors(containerColor = Flex.Surface.copy(alpha = 0.97f)),
        border = androidx.tv.material3.Border(BorderStroke(1.dp, Color(0x33FFFFFF))),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val name = Flexin.api.session.userName ?: ""
            Text(name, color = Flex.TexteDiscret, fontSize = 10.sp, modifier = Modifier.padding(start = 10.dp, top = 2.dp, bottom = 4.dp))
            val mark = Modifier.focusRequester(first).onFocusChanged { if (it.isFocused) focused = true }
            if (!confirm) {
                if (fr.benplex.flexin.data.Profiles.available) MenuItem("Changer de profil", Icons.Filled.People, mark) { onAction(ProfileAction.Profils) }
                // Dashboard : les admins seulement (le serveur refuse les autres comptes)
                if (fr.benplex.flexin.data.Admin.visible) MenuItem("Dashboard", Icons.Filled.Dashboard) { onAction(ProfileAction.Dashboard) }
                MenuItem("Compte", Icons.Filled.Person, if (fr.benplex.flexin.data.Profiles.available) Modifier else mark) { onAction(ProfileAction.Compte) }
                MenuItem("Paramètres", Icons.Filled.Settings) { onAction(ProfileAction.Parametres) }
                MenuItem("Tutoriel", Icons.Filled.MenuBook) { onAction(ProfileAction.Tutoriel) }
                UpdateItem()
                MenuItem("Déconnexion", Icons.AutoMirrored.Filled.Logout) { confirm = true }
            } else {
                Text(
                    "Vraiment se déconnecter ?", color = Flex.Texte, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
                MenuItem("Oui, me déconnecter", Icons.AutoMirrored.Filled.Logout, mark) { onAction(ProfileAction.Deconnexion) }
                MenuItem("Annuler", null) { confirm = false }
            }
        }
    }
}

/**
 * « Mise à jour » : télécharge la dernière version publiée et lance son installation par-dessus l'actuelle.
 * Rectangle jaune « 1 » quand une version plus récente existe ; sinon « À jour », et OK revérifie.
 */
@Composable
private fun UpdateItem() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = Updater.progress
    val label = when {
        p != null -> "Téléchargement… ${(p * 100).toInt()} %"
        Updater.available -> "Mise à jour · v${Updater.latest}"
        else -> "À jour · v${BuildConfig.VERSION_NAME}"
    }
    MenuItem(label, Icons.Filled.SystemUpdate, trailing = if (Updater.available && p == null) ({
        Box(Modifier.background(Flex.Etoile, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
            Text("1", color = Flex.Fond, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }) else null) {
        if (Updater.available) Updater.install(context) else scope.launch { Updater.check(force = true) }
    }
    Updater.error?.let { Text(it, color = Flex.Etoile, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)) }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun MenuItem(text: String, icon: ImageVector?, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(32.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, contentColor = Flex.Texte,
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
    ) {
        Row(
            Modifier.fillMaxHeight().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
            else Box(Modifier.size(15.dp))
            Text(text, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
            trailing?.invoke()
        }
    }
}
