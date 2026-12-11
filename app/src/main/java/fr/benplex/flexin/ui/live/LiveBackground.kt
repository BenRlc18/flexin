package fr.benplex.flexin.ui.live

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import fr.benplex.flexin.ui.components.halo
import fr.benplex.flexin.ui.components.haloBrush
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Fond de la TV en direct (le même que sur le web) : trois halos bleu, violet et vert qui dérivent,
 * et une lueur bleu clair qui traverse lentement l'écran en diagonale (un passage toutes les 26 s).
 */
@Composable
fun LiveBackground(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "fond-direct")
    val a by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(36_000, easing = LinearEasing)), label = "derive")
    val pulse by t.animateFloat(0.88f, 1.1f, infiniteRepeatable(tween(7_000), RepeatMode.Reverse), label = "pouls")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(26_000, easing = LinearEasing)), label = "lueur")

    // Dégradés créés une fois : à chaque image, on ne fait que les déplacer
    val bleu = remember { haloBrush(0f to Color(0x477CC4FF), 1f to Color.Transparent) }
    val violet = remember { haloBrush(0f to Color(0x2EB69CFF), 1f to Color.Transparent) }
    val vert = remember { haloBrush(0f to Color(0x1A6FE3B4), 1f to Color.Transparent) }
    val lueur = remember {
        haloBrush(
            0f to Color(0xA0D7FF).copy(alpha = 0.62f),
            0.3f to Color(0x7CC4FF).copy(alpha = 0.28f),
            0.6f to Color(0x7CC4FF).copy(alpha = 0.08f),
            1f to Color.Transparent,
        )
    }

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        // Halos qui dérivent
        halo(bleu, w * (0.78f + 0.06f * cos(a)), h * (0.08f + 0.1f * sin(a)), w * 0.36f * pulse)
        halo(violet, w * (0.12f + 0.07f * sin(a)), h * (0.42f + 0.06f * cos(a)), w * 0.3f)
        halo(vert, w * (0.62f + 0.05f * sin(a * 2)), h * (0.86f + 0.06f * cos(a)), w * 0.32f * pulse)

        // Lueur qui traverse : gauche → centre bas → haut droite, avec un fondu à l'entrée et à la sortie
        val e = FastOutSlowInEasing
        val (x, y) = if (p < 0.5f) {
            val k = e.transform(p / 0.5f)
            (-0.1f + 0.8f * k) to (0.2f + 0.5f * k)
        } else {
            val k = e.transform((p - 0.5f) / 0.5f)
            (0.7f + 0.5f * k) to (0.7f - 0.6f * k)
        }
        val alpha = when { p < 0.12f -> p / 0.12f; p > 0.88f -> (1f - p) / 0.12f; else -> 1f }
        val r = max(w, h) * 0.28f
        halo(lueur, w * x, h * y, r, alpha)
    }
}
