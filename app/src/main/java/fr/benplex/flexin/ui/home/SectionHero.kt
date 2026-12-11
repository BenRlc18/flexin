package fr.benplex.flexin.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.ui.components.Dots
import fr.benplex.flexin.ui.components.MetaRow
import fr.benplex.flexin.ui.components.TitleOrLogo
import fr.benplex.flexin.ui.components.episodeLabel
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay

/**
 * Carrousel des tendances en tête d'une rubrique (Films, Séries, Animation), comme celui de l'accueil :
 * ← → changent de titre, OK ouvre la fiche, il avance tout seul toutes les 10 s quand il est sélectionné.
 * [onShow] reçoit le titre affiché quand le carrousel est sélectionné (fond d'écran de la rubrique).
 */
@Composable
fun SectionHero(items: List<Item>, onOpen: (String) -> Unit, onShow: (Item) -> Unit) {
    val api = Flexin.api
    var index by remember(items) { mutableIntStateOf(0) }
    var dir by remember { mutableIntStateOf(1) }
    var focused by remember { mutableStateOf(false) }
    val current = items.getOrNull(index) ?: return
    fun go(d: Int) {
        if (items.size < 2) return
        dir = d
        index = (index + d + items.size) % items.size
    }
    // Fonds d'écran et logos de tous les titres chargés dès l'arrivée sur la rubrique
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(items) {
        val loader = coil.Coil.imageLoader(ctx)
        items.forEach { i ->
            listOfNotNull(api.backdrop(i), api.logo(i)).forEach { u ->
                loader.enqueue(coil.request.ImageRequest.Builder(ctx).data(u).build())
            }
        }
    }
    LaunchedEffect(focused, index) {
        if (focused) onShow(current)
        if (focused && items.size > 1) { delay(10_000); go(1) }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(250.dp)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { e ->
                    when (e.key) {
                        Key.DirectionLeft -> { if (e.type == KeyEventType.KeyDown) go(-1); true }
                        Key.DirectionRight -> { if (e.type == KeyEventType.KeyDown) go(1); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            if (e.type == KeyEventType.KeyUp) onOpen(current.id)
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
                    (slideInHorizontally(tween(500)) { w -> dir * w / 5 } + fadeIn(tween(450))) togetherWith
                        (slideOutHorizontally(tween(350)) { w -> -dir * w / 5 } + fadeOut(tween(250)))
                },
                contentKey = { it.id },
                label = "tendance",
            ) { item ->
                Column(
                    Modifier.width(620.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    TrendBadge(items.indexOfFirst { it.id == item.id } + 1)
                    TitleOrLogo(
                        api.logo(item), item.seriesName ?: item.name, centered = true,
                        maxWidth = if (focused) 360.dp else 300.dp, height = if (focused) 88.dp else 70.dp,
                    )
                    episodeLabel(item)?.let { Text(it, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    MetaRow(item)
                    item.overview?.let {
                        Text(
                            it, style = MaterialTheme.typography.bodyLarge, color = Flex.TexteDoux,
                            maxLines = if (focused) 3 else 2, overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
            if (focused && items.size > 1) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Précédent", tint = Color.White,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 40.dp).size(34.dp),
                )
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Suivant", tint = Color.White,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 40.dp).size(34.dp),
                )
            }
        }
        if (items.size > 1) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dots(items.size, index)
                if (focused) {
                    Spacer(Modifier.width(14.dp))
                    Text("OK pour voir la fiche", color = Flex.TexteDiscret, fontSize = 10.sp)
                }
            }
        }
    }
}
