package fr.benplex.flexin.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.data.formatMinutes
import fr.benplex.flexin.ui.theme.Flex

/**
 * Fond animé : l'image dérive lentement (zoom + glissement, 38 s aller-retour),
 * un halo de lumière respire par-dessus, et chaque changement d'image se fait en fondu.
 * Le changement d'image attend [settleMs] d'arrêt : en parcourant une grille vite, on ne télécharge pas
 * et on ne fond pas une image par affiche survolée. La première image s'affiche tout de suite.
 */
@Composable
fun AnimatedBackdrop(url: String?, modifier: Modifier = Modifier, settleMs: Long = 220) {
    var shownUrl by remember { mutableStateOf(url) }
    androidx.compose.runtime.LaunchedEffect(url) {
        if (shownUrl != null && url != null && settleMs > 0) kotlinx.coroutines.delay(settleMs)
        shownUrl = url
    }
    // Petite mémoire : fond immobile (le mouvement redessine tout l'écran en continu, ce qui ralentit la navigation)
    val anime = !fr.benplex.flexin.data.TvCaps.leger
    val t = rememberInfiniteTransition(label = "fond")
    val drift = if (anime) t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(19_000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "derive",
    ) else remember { androidx.compose.runtime.mutableFloatStateOf(0.5f) }
    val glow = if (anime) t.animateFloat(
        0.35f, 0.7f,
        infiniteRepeatable(tween(4_500, easing = LinearEasing), RepeatMode.Reverse),
        label = "halo",
    ) else remember { androidx.compose.runtime.mutableFloatStateOf(0.5f) }
    Box(modifier) {
        Crossfade(targetState = shownUrl, animationSpec = tween(900), label = "fondu") { u ->
            if (u != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current).data(u).crossfade(false).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val d = drift.value
                            val s = 1.04f + 0.09f * d
                            scaleX = s; scaleY = s
                            translationX = -size.width * 0.022f * d
                            translationY = -size.height * 0.014f * d
                        },
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = glow.value }
                .background(
                    Brush.radialGradient(
                        listOf(Color(0x47AAD7FF), Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset.Unspecified,
                        radius = 1100f,
                    )
                )
        )
    }
}

/** Voiles sombres à gauche et en bas, pour que le texte reste lisible sur le fond. */
@Composable
fun Scrims() {
    Box(
        Modifier.fillMaxSize().background(
            Brush.horizontalGradient(
                0f to Flex.Fond, 0.22f to Flex.Fond.copy(alpha = 0.92f),
                0.52f to Flex.Fond.copy(alpha = 0.35f), 0.75f to Color.Transparent,
            )
        )
    )
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0.4f to Color.Transparent, 0.7f to Flex.Fond.copy(alpha = 0.85f), 0.9f to Flex.Fond,
            )
        )
    )
}

/** Ligne d'infos : année • note • critiques • durée • genres • classification. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun MetaRow(item: Item, extra: String? = null) {
    val parts = buildList<@Composable () -> Unit> {
        item.year?.let { add { MetaText("$it") } }
        item.rating?.let { r ->
            add {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Star, null, tint = Flex.Etoile, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    MetaText("%.1f".format(r).replace('.', ','))
                }
            }
        }
        item.criticRating?.let { add { MetaText("$it % critiques") } }
        item.minutes?.takeIf { it > 0 }?.let { add { MetaText(formatMinutes(it)) } }
        if (item.genres.isNotEmpty()) add { MetaText(item.genres.take(3).joinToString(" · ")) }
        extra?.let { add { MetaText(it) } }
    }
    // Les infos passent à la ligne quand la place manque (sinon la dernière, écrasée, s'écrivait à la verticale)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        parts.forEachIndexed { i, p ->
            if (i > 0) Text("•", color = Flex.Separateur, fontSize = 11.sp)
            p()
        }
        item.officialRating?.let { r ->
            Box(
                Modifier.border(1.5.dp, Color(0xFF8B97AD), RoundedCornerShape(4.dp)).padding(horizontal = 7.dp, vertical = 1.dp)
            ) { MetaText(r.removePrefix("FR-").let { if (it.all(Char::isDigit)) "$it+" else it }, size = 9) }
        }
    }
}

@Composable
private fun MetaText(s: String, size: Int = 11) =
    Text(s, color = Color(0xFFD5DCEB), fontSize = size.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, softWrap = false)

/** Pastilles de qualité sous le titre : « 4K », « Dolby Vision », « TrueHD Atmos 7.1 »… */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TechBadges(badges: List<String>) {
    if (badges.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        badges.forEach { b ->
            if (b == "IMAX") { ImaxBadge(); return@forEach }
            val strong = b == "4K" || b == "Dolby Vision" || b.contains("Atmos") || b.startsWith("HDR")
            Box(
                Modifier
                    .background(if (strong) Color(0x337CC4FF) else Color(0x1FFFFFFF), RoundedCornerShape(5.dp))
                    .border(1.dp, if (strong) Color(0x997CC4FF) else Color(0x40FFFFFF), RoundedCornerShape(5.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(b, color = if (strong) Color.White else Color(0xFFD5DCEB), fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Badge IMAX : bleu IMAX, en premier dans la liste des badges. */
@Composable
private fun ImaxBadge() {
    Box(
        Modifier
            .background(Color(0xFF0A5EB0), RoundedCornerShape(5.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text("IMAX", color = Color.White, fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Black, letterSpacing = 1.2.sp, maxLines = 1, softWrap = false)
    }
}

/**
 * Bouton retour rond et transparent (en haut à gauche des fiches et des paramètres).
 * Blanc quand il est sélectionné, verre sombre sinon.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(36.dp),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        // Transparent au repos (juste la flèche), voile clair et liseré blanc quand on est dessus
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, contentColor = Color.White,
            focusedContainerColor = Color(0x33FFFFFF), focusedContentColor = Color.White,
            pressedContainerColor = Color(0x4DFFFFFF), pressedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(androidx.compose.foundation.BorderStroke(1.5.dp, Color.White), shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", modifier = Modifier.size(20.dp))
        }
    }
}

/** Logo du film (image) ou, à défaut, son titre en grand. */
@Composable
fun TitleOrLogo(logo: String?, title: String, maxWidth: Dp = 300.dp, height: Dp = 75.dp, centered: Boolean = false) {
    var failed by remember(logo) { mutableStateOf(logo == null) }
    if (!failed) {
        AsyncImage(
            model = logo,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = if (centered) Alignment.BottomCenter else Alignment.BottomStart,
            onError = { failed = true },
            modifier = Modifier.width(maxWidth).height(height),
        )
    } else {
        Text(
            title, style = MaterialTheme.typography.displaySmall, color = Color.White,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(maxWidth + 120.dp),
            textAlign = if (centered) androidx.compose.ui.text.style.TextAlign.Center else null,
        )
    }
}

/** Bouton pilule (Lecture, Plus d'infos…) qui grossit et s'éclaire au focus. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PillButton(
    text: String?,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onFocus: (() -> Unit)? = null,
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(34.dp)
            .onFocusChanged { if (it.isFocused) onFocus?.invoke() },
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (primary) Color(0xE6FFFFFF) else Flex.Verre,
            contentColor = if (primary) Flex.Fond else Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Flex.Fond,
        ),
    ) {
        Row(
            Modifier.fillMaxHeight().padding(horizontal = if (text == null) 9.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            icon?.let { Icon(it, contentDescription = text, modifier = Modifier.size(16.dp)) }
            text?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** Carte affiche (2:3). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PosterCard(url: String, title: String, onClick: () -> Unit, onFocus: () -> Unit, width: Dp = 100.dp, badge: String? = null, badgeFort: Boolean = false) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .width(width)
            .height(width * 1.5f)
            .onFocusChanged { if (it.isFocused) onFocus() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), inset = (-1).dp)
        ),
        colors = ClickableSurfaceDefaults.colors(containerColor = Flex.Surface, focusedContainerColor = Flex.Surface),
    ) {
        // Coins arrondis forcés sur l'image : elle ne déborde jamais du cadre de sélection
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))) {
            Text(
                title, color = Flex.TexteDiscret, fontSize = 10.sp, maxLines = 3,
                modifier = Modifier.align(Alignment.Center).padding(10.dp),
            )
            AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(false).build(), contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            // Étiquette en bas à gauche (titres à demander : « Film », « Demandé »…)
            badge?.let {
                Text(
                    it, color = if (badgeFort) Flex.Fond else Color.White, fontSize = 8.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                        .background(if (badgeFort) Flex.Accent else Color(0xD10A0E18), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/** Carte 16:9 avec barre de progression (Reprendre, épisodes). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun WideCard(
    url: String,
    title: String,
    subtitle: String?,
    progress: Float?,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    width: Dp = 200.dp,
    onLongClick: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(width * 9f / 16f)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() },
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), inset = (-1).dp)
            ),
            colors = ClickableSurfaceDefaults.colors(containerColor = Flex.Surface, focusedContainerColor = Flex.Surface),
        ) {
            Box(Modifier.fillMaxSize()) {
                AsyncImage(model = url, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (progress != null && progress > 0f) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x40FFFFFF)))
                    Box(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp)
                            .background(Flex.Accent)
                    )
                }
            }
        }
        Text(
            title, color = if (focused) Color.White else Flex.TexteDoux, fontSize = 11.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        subtitle?.let { Text(it, color = Flex.TexteDiscret, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Titre de rangée. */
@Composable
fun RowTitle(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall, color = Color.White, modifier = Modifier.padding(start = 48.dp))
}

@Composable
fun Dots(count: Int, current: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            Box(
                Modifier.height(3.dp).width(if (i == current) 20.dp else 6.dp).clip(CircleShape)
                    .background(if (i == current) Color.White else Color(0x59FFFFFF))
            )
        }
    }
}

/** Sous-titre d'un épisode : « S1 · É17 – Titre ». */
fun episodeLabel(item: Item): String? =
    if (item.isEpisode) "S${item.seasonNumber ?: "?"} · É${item.number ?: "?"} – ${item.name}" else null

private val Bricolage = androidx.compose.ui.text.font.FontFamily(
    androidx.compose.ui.text.font.Font(fr.benplex.flexin.R.font.bricolage_extrabold, androidx.compose.ui.text.font.FontWeight.ExtraBold)
)

/** Logo Flexin (piste F « Objectif ») : halo, anneau, lecture au centre, puis le nom. */
@Composable
fun FlexinLogo(height: Dp, modifier: Modifier = Modifier, showName: Boolean = true) {
    val t = rememberInfiniteTransition(label = "logo")
    val halo by t.animateFloat(0.35f, 0.75f, infiniteRepeatable(tween(3_000), RepeatMode.Reverse), label = "halo")
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(height * 0.23f)) {
        androidx.compose.foundation.Canvas(Modifier.size(height)) {
            val u = size.minDimension / 112f
            val c = center
            drawCircle(Flex.Accent.copy(alpha = halo), 50 * u, c, style = androidx.compose.ui.graphics.drawscope.Stroke(5 * u))
            drawCircle(Flex.Accent.copy(alpha = 0.7f), 38 * u, c, style = androidx.compose.ui.graphics.drawscope.Stroke(7 * u))
            drawCircle(Color.White, 26 * u, c)
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(c.x - 6 * u, c.y - 12 * u); lineTo(c.x + 12 * u, c.y); lineTo(c.x - 6 * u, c.y + 12 * u); close()
            }
            drawPath(p, Flex.Fond)
        }
        if (showName) {
            Text(
                "Flexin", color = Color.White, fontFamily = Bricolage, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                fontSize = (height.value * 0.72f).sp, letterSpacing = (-0.02f * height.value).sp,
            )
        }
    }
}

/** Carte du Top 10 : grand chiffre en contour, à moitié caché derrière l'affiche (façon Netflix). */
@Composable
fun RankedPosterCard(rank: Int, url: String, title: String, onClick: () -> Unit, onFocus: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val numberWidth = if (rank >= 10) 86.dp else 52.dp
    Box(Modifier.width(numberWidth + 100.dp - 14.dp).height(150.dp)) {
        Text(
            "$rank",
            fontFamily = Bricolage,
            fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
            fontSize = 112.sp,
            letterSpacing = (-8).sp,
            color = if (focused) Color.White else Color(0xFF8D99B0),
            style = androidx.compose.ui.text.TextStyle(drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(y = 22.dp)
                // Affiche sélectionnée : elle grossit et prend un cadre blanc ; le chiffre s'arrête
                // avant ce cadre, sinon on le voit dans l'espace entre l'affiche et le cadre
                .drawWithContent {
                    if (focused) clipRect(right = (numberWidth - 14.dp - 8.dp).toPx()) { this@drawWithContent.drawContent() }
                    else drawContent()
                },
        )
        Box(Modifier.align(Alignment.BottomEnd).onFocusChanged { focused = it.hasFocus }) {
            PosterCard(url, title, onClick, onFocus)
        }
    }
}

/** Un choix de [ConfirmDialog] : le premier est sélectionné à l'ouverture, [primary] le met en avant. */
class BoutonDialogue(val texte: String, val icone: ImageVector?, val primary: Boolean = false, val action: () -> Unit)

/**
 * Fenêtre de confirmation à la télécommande : un titre, un texte, des boutons empilés.
 * Retour ferme la fenêtre comme « Annuler » ([onDismiss]).
 */
@Composable
fun ConfirmDialog(titre: String, texte: String?, choix: List<BoutonDialogue>, onDismiss: () -> Unit) {
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(360.dp)
                .background(Flex.Surface, RoundedCornerShape(16.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(titre, color = Color.White, fontSize = 17.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            texte?.let { Text(it, color = Flex.TexteDoux, fontSize = 12.sp) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choix.forEachIndexed { i, c ->
                    PillButton(
                        c.texte, c.icone, c.action,
                        if (i == 0) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
        }
    }
}
