package fr.benplex.flexin.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate

/** Rayon de référence des halos : le dégradé est créé une fois à cette taille, puis déplacé et agrandi. */
private const val HALO_R = 1000f

/**
 * Dégradé radial d'un halo, à créer une seule fois (dans un remember) : les fonds animés
 * en recréaient plusieurs à chaque image, 60 fois par seconde.
 */
fun haloBrush(vararg stops: Pair<Float, Color>): Brush = Brush.radialGradient(*stops, center = Offset.Zero, radius = HALO_R)

/** Dessine le halo [brush] centré en ([cx], [cy]), de rayon [r] et d'opacité [alpha]. */
fun DrawScope.halo(brush: Brush, cx: Float, cy: Float, r: Float, alpha: Float = 1f) {
    if (r <= 0f || alpha <= 0f) return
    translate(cx, cy) {
        scale(r / HALO_R, pivot = Offset.Zero) { drawCircle(brush, HALO_R, Offset.Zero, alpha.coerceAtMost(1f)) }
    }
}
