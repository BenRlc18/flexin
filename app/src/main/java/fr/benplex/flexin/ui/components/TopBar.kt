package fr.benplex.flexin.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.LiveTv
import fr.benplex.flexin.ui.theme.Flex

/** Entrées du menu du haut, dans l'ordre voulu. */
enum class Section(val label: String, val route: String, val icon: ImageVector? = null) {
    Accueil("Accueil", "home"),
    Films("Films", "section/films"),
    Series("Séries", "section/series"),
    Animation("Animation", "section/animation"),
    Direct("TV en direct", "live", Icons.Filled.LiveTv),
    MaListe("Ma liste", "section/favoris"),
    Recherche("Recherche", "search", Icons.Filled.Search),
}

/** Entrée du menu qui vient d'être choisie : le nouvel écran remet le curseur dessus au lieu de « Accueil ». */
private var choisieAuMenu: Section? = null

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TopBar(selected: Section, open: (Section) -> Unit, onProfile: (ProfileAction) -> Unit) {
    // « TV en direct » n'apparaît que si le NAS l'a réglée pour ce compte
    LaunchedEffect(Unit) { if (LiveTv.etat == null) LiveTv.refresh() }
    val live = LiveTv.etat?.visible == true
    val ici = remember { FocusRequester() }
    // Ouvert depuis le menu : le curseur reste sur l'entrée choisie (la Recherche, elle, va sur son champ)
    LaunchedEffect(Unit) {
        if (choisieAuMenu != selected) return@LaunchedEffect
        choisieAuMenu = null
        if (selected == Section.Recherche) return@LaunchedEffect
        delay(90)
        runCatching { ici.requestFocus() }
    }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 48.dp)
            // ↑ depuis l'écran (carrousel, rangées) : le curseur arrive sur la rubrique en cours, pas sur l'entrée la plus proche
            .focusProperties { onEnter = { runCatching { ici.requestFocus() } } }
            .focusGroup(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FlexinLogo(height = 24.dp)
        Spacer(Modifier.width(18.dp))
        Section.entries.filter { it != Section.Direct || live || it == selected }.forEach { s -> NavChip(s, s == selected, if (s == selected) Modifier.focusRequester(ici) else Modifier) {
            if (s != selected) { choisieAuMenu = s; open(s) }
        } }
        Spacer(Modifier.weight(1f))
        ProfileMenu(onProfile)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun NavChip(section: Section, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color(0x24FFFFFF) else Color.Transparent,
            contentColor = if (selected) Color.White else Color(0xFFB9C3D6),
            focusedContainerColor = Color.White,
            focusedContentColor = Flex.Fond,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Row(
            Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            section.icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(13.dp)) }
            Text(section.label, fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        }
    }
}
