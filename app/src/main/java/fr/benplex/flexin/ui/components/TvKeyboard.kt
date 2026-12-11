package fr.benplex.flexin.ui.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.KeyboardCapslock
import androidx.compose.material.icons.outlined.SpaceBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.benplex.flexin.ui.theme.Flex

/** Ce que le clavier propose : lettres et chiffres (avec majuscules et symboles), ou chiffres seuls. */
enum class KeyboardMode { Texte, Chiffres }

private const val SYMBOLES = ".-_@!?#$%&*+=/:;,'\"()[]<>~^|\\€£°§éèà"

/** Une touche : [car] vrai pour un caractère (touche claire), sinon une action (touche discrète ou principale). */
private class Touche(
    val label: String, val onClick: () -> Unit, val poids: Float = 1f, val icon: ImageVector? = null,
    val car: Boolean = false, val active: Boolean = false, val primary: Boolean = false,
)

/**
 * Clavier intégré à l'écran, disposition AZERTY, piloté aux flèches : OK ajoute la touche.
 * Le curseur boucle : → sur la dernière touche d'une rangée revient à la première (et ← l'inverse),
 * ↓ depuis la dernière rangée remonte en haut et ↑ depuis la première redescend. Remplace le clavier Android partout dans l'appli.
 * [onDone] ajoute une touche « Valider » en bas.
 */
@Composable
fun TvKeyboard(
    onText: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    mode: KeyboardMode = KeyboardMode.Texte,
    onDone: (() -> Unit)? = null,
    doneLabel: String = "Valider",
    firstKey: FocusRequester? = null,
    compact: Boolean = false,
    extra: Pair<String, () -> Unit>? = null,
) {
    // Version compacte : le clavier qui sort à côté d'un champ de saisie
    val h = if (compact) 26.dp else 34.dp
    val gap = if (compact) 5.dp else 6.dp
    var majuscules by remember { mutableStateOf(false) }
    var symboles by remember { mutableStateOf(false) }
    val chiffres = mode == KeyboardMode.Chiffres

    fun car(c: String) = Touche(c, { onText(c) }, car = true)
    fun lettres(s: String) = s.map { car(if (majuscules) it.uppercase() else it.toString()) }
    val effacer = Touche("Effacer", onBackspace, icon = Icons.AutoMirrored.Outlined.Backspace)
    val toutEffacer = Touche("Tout effacer", onClear)
    val valider = onDone?.let { Touche(doneLabel, it, icon = Icons.Filled.Check, primary = true) }
    val supplement = extra?.let { (l, a) -> Touche(l, a) }

    // Rangées de touches (null = case vide qui garde la largeur d'une colonne)
    val rangees: List<List<Touche?>> = if (chiffres) {
        listOf("123", "456", "789", " 0 ").map { l -> l.map { if (it == ' ') null else car(it.toString()) } } +
            listOf(listOfNotNull(effacer, toutEffacer, supplement, valider))
    } else {
        val haut = if (symboles) SYMBOLES.map { car(it.toString()) }.chunked(10).let { it.dropLast(1) } else
            listOf(lettres("1234567890"), lettres("azertyuiop"), lettres("qsdfghjklm"))
        val quatrieme: List<Touche> = if (symboles) SYMBOLES.map { car(it.toString()) }.drop(30) + Touche("Effacer", onBackspace, 2f, Icons.AutoMirrored.Outlined.Backspace)
        else listOf(Touche("ABC", { majuscules = !majuscules }, 1.5f, Icons.Outlined.KeyboardCapslock, active = majuscules)) +
            lettres("wxcvbn-'") + Touche("Effacer", onBackspace, 1.5f, Icons.AutoMirrored.Outlined.Backspace)
        haut + listOf(quatrieme) + listOf(listOfNotNull(
            Touche(if (symboles) "abc" else "&?#", { symboles = !symboles }, 1.6f, active = symboles),
            Touche("Espace", { onText(" ") }, 4f, Icons.Outlined.SpaceBar),
            supplement?.let { Touche(it.label, it.onClick, 1.6f) },
            Touche("Tout effacer", onClear, 1.6f),
            valider?.let { Touche(it.label, it.onClick, 1.6f, it.icon, primary = true) },
        ))
    }

    // Un FocusRequester par touche pour boucler le curseur aux bords
    val req = remember { mutableMapOf<Pair<Int, Int>, FocusRequester>() }
    fun r(i: Int, j: Int) = req.getOrPut(i to j) { if (i == 0 && j == 0 && firstKey != null) firstKey else FocusRequester() }
    val derniere = rangees.lastIndex

    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        rangees.forEachIndexed { i, ligne ->
            val pleines = ligne.indices.filter { ligne[it] != null }
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                ligne.forEachIndexed { j, t ->
                    if (t == null) { Box(Modifier.weight(1f).height(h)); return@forEachIndexed }
                    val k = pleines.indexOf(j)
                    val gauche = r(i, pleines[(k - 1 + pleines.size) % pleines.size])
                    val droite = r(i, pleines[(k + 1) % pleines.size])
                    // Haut et bas bouclent : ↓ depuis la dernière rangée remonte, ↑ depuis la première redescend,
                    // sur la touche à peu près à la même place
                    fun enFace(cible: Int): FocusRequester {
                        val pl = rangees[cible].indices.filter { rangees[cible][it] != null }
                        val x = if (pleines.size > 1) k * (pl.size - 1) / (pleines.size - 1) else 0
                        return r(cible, pl[x.coerceIn(0, pl.size - 1)])
                    }
                    val bas = if (i == derniere) enFace(0) else FocusRequester.Default
                    val dessus = if (i == 0) enFace(derniere) else FocusRequester.Default
                    val m = Modifier.weight(t.poids).focusRequester(r(i, j))
                        .focusProperties { left = gauche; right = droite; down = bas; up = dessus }
                    if (t.car) CharKey(t.label, m, h) { t.onClick() }
                    else ActionKey(t.label, t.icon, m, h, active = t.active, primary = t.primary, onClick = t.onClick)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CharKey(text: String, modifier: Modifier, h: Dp, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(h),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(7.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.12f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x12FFFFFF), contentColor = Flex.Texte,
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(text, fontSize = if (h < 30.dp) 12.sp else 14.sp) }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ActionKey(
    text: String,
    icon: ImageVector?,
    modifier: Modifier,
    h: Dp,
    active: Boolean = false,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(h),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(7.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when { primary -> Flex.Accent; active -> Color(0x40FFFFFF); else -> Color(0x12FFFFFF) },
            contentColor = if (primary) Flex.Fond else Flex.TexteDoux,
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().height(h),
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(14.dp)) }
            Text(text, fontSize = if (h < 30.dp) 10.sp else 11.sp, maxLines = 1)
        }
    }
}

/** Curseur de saisie qui clignote, collé au texte. */
@Composable
fun Caret(height: androidx.compose.ui.unit.Dp = 18.dp) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "curseur")
    val alpha by t.animateFloat(
        1f, 0f,
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.keyframes { durationMillis = 1000; 1f at 0; 1f at 499; 0f at 500; 0f at 999 },
        ),
        label = "clignote",
    )
    Box(
        Modifier.padding(start = 1.dp).width(2.dp).height(height)
            .graphicsLayer { this.alpha = alpha }
            .background(Flex.Accent),
    )
}
