package fr.benplex.flexin.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import fr.benplex.flexin.ui.theme.Flex

/**
 * Un choix d'un menu déroulant.
 * [libelle] s'affiche dans la liste, [court] sur la pilule fermée, [compte] (facultatif) à droite dans la liste.
 */
data class Choix(val id: String, val libelle: String, val court: String = libelle, val compte: Int? = null)

private val HauteurPilule = 34.dp
private val HauteurLigne = 30.dp

/**
 * Menu déroulant utilisable à la télécommande.
 * Fermé : une pilule « [titre] : choix actuel ▾ ». OK ouvre la liste sous la pilule (focus sur le choix actuel,
 * focus piégé dans la liste), OK choisit et ferme, Retour ferme sans rien changer ; le focus revient sur la pilule.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun Dropdown(
    titre: String,
    choix: List<Choix>,
    selectionId: String,
    onSelect: (Choix) -> Unit,
    modifier: Modifier = Modifier,
    largeurListe: Dp = 240.dp,
    onFocus: (() -> Unit)? = null,
) {
    var ouvert by remember { mutableStateOf(false) }
    // Sert à rendre le focus à la pilule quand la liste se ferme (pas au premier affichage)
    var aRefocaliser by remember { mutableStateOf(false) }
    val pilule = remember { FocusRequester() }
    val actuel = choix.firstOrNull { it.id == selectionId } ?: choix.firstOrNull()

    fun fermer() {
        ouvert = false
        aRefocaliser = true
    }

    LaunchedEffect(ouvert, aRefocaliser) {
        if (!ouvert && aRefocaliser) {
            aRefocaliser = false
            // La fenêtre du popup doit d'abord disparaître pour que la fenêtre principale reprenne le focus
            repeat(3) {
                withFrameNanos { }
                if (runCatching { pilule.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }

    Box(modifier) {
        Surface(
            onClick = { if (choix.isNotEmpty()) ouvert = true },
            modifier = Modifier
                .height(HauteurPilule)
                .focusRequester(pilule)
                .onFocusChanged { if (it.isFocused) onFocus?.invoke() },
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Flex.Verre,
                contentColor = Color.White,
                focusedContainerColor = Color.White,
                focusedContentColor = Flex.Fond,
            ),
        ) {
            Row(
                Modifier.fillMaxHeight().padding(start = 16.dp, end = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("$titre : ", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text(actuel?.court ?: "", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("  ▾", fontSize = 11.sp)
            }
        }

        if (ouvert && choix.isNotEmpty()) {
            val decalage = with(LocalDensity.current) { (HauteurPilule + 6.dp).roundToPx() }
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(0, decalage),
                onDismissRequest = { fermer() },
                properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
            ) {
                ListeDeroulante(
                    choix = choix,
                    selectionId = actuel?.id,
                    largeur = largeurListe,
                    onChoix = { c ->
                        fermer()
                        if (c.id != actuel?.id) onSelect(c)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ListeDeroulante(choix: List<Choix>, selectionId: String?, largeur: Dp, onChoix: (Choix) -> Unit) {
    val indexActuel = choix.indexOfFirst { it.id == selectionId }.coerceAtLeast(0)
    // On ouvre la liste déjà défilée pour que le choix actuel soit visible (quelques lignes au-dessus de lui)
    val etat = rememberLazyListState(initialFirstVisibleItemIndex = (indexActuel - 3).coerceAtLeast(0))
    val focusActuel = remember { FocusRequester() }
    var focusPose by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        // Le popup et ses lignes ne sont pas forcément mesurés à la première image : on réessaie quelques images
        repeat(10) {
            withFrameNanos { }
            runCatching { focusActuel.requestFocus() }
            if (focusPose) return@LaunchedEffect
        }
    }

    Surface(
        modifier = Modifier.width(largeur),
        shape = RoundedCornerShape(12.dp),
        colors = SurfaceDefaults.colors(containerColor = Flex.Surface.copy(alpha = 0.97f)),
        border = androidx.tv.material3.Border(BorderStroke(1.dp, Color(0x33FFFFFF))),
    ) {
        LazyColumn(
            state = etat,
            modifier = Modifier.heightIn(max = 300.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(choix, key = { _, c -> c.id }) { i, c ->
                val estActuel = i == indexActuel
                Surface(
                    onClick = { onChoix(c) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(HauteurLigne)
                        .then(if (estActuel) Modifier.focusRequester(focusActuel) else Modifier)
                        .onFocusChanged { if (it.isFocused) focusPose = true },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (estActuel) Color(0x1FFFFFFF) else Color.Transparent,
                        contentColor = if (estActuel) Flex.Accent else Flex.Texte,
                        focusedContainerColor = Color.White,
                        focusedContentColor = Flex.Fond,
                    ),
                ) {
                    Row(
                        Modifier.fillMaxHeight().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(18.dp)) {
                            if (estActuel) Icon(Icons.Filled.Check, contentDescription = "Choix actuel", modifier = Modifier.size(13.dp))
                        }
                        Text(
                            c.libelle,
                            fontSize = 12.sp,
                            fontWeight = if (estActuel) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        c.compte?.let {
                            Spacer(Modifier.width(8.dp))
                            Text("$it", fontSize = 10.sp, modifier = Modifier.padding(end = 2.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Menu à cases à cocher : chaque OK coche ou décoche un choix et la liste reste ouverte (Retour la ferme).
 * Rien de coché = [toutLibelle] sur la pilule.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun DropdownMulti(
    titre: String,
    choix: List<Choix>,
    coches: Set<String>,
    onToggle: (Choix) -> Unit,
    modifier: Modifier = Modifier,
    toutLibelle: String = "Tout",
    largeurListe: Dp = 200.dp,
) {
    var ouvert by remember { mutableStateOf(false) }
    var aRefocaliser by remember { mutableStateOf(false) }
    val pilule = remember { FocusRequester() }
    val resume = choix.filter { it.id in coches }.joinToString(" + ") { it.court }.ifEmpty { toutLibelle }

    LaunchedEffect(ouvert, aRefocaliser) {
        if (!ouvert && aRefocaliser) {
            aRefocaliser = false
            repeat(3) {
                withFrameNanos { }
                if (runCatching { pilule.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }

    Box(modifier) {
        Surface(
            onClick = { ouvert = true },
            modifier = Modifier.height(HauteurPilule).focusRequester(pilule),
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (coches.isEmpty()) Flex.Verre else Color(0x40FFFFFF),
                contentColor = Color.White,
                focusedContainerColor = Color.White,
                focusedContentColor = Flex.Fond,
            ),
        ) {
            Row(Modifier.fillMaxHeight().padding(start = 16.dp, end = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$titre : ", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text(resume, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("  ▾", fontSize = 11.sp)
            }
        }
        if (ouvert) {
            val decalage = with(LocalDensity.current) { (HauteurPilule + 6.dp).roundToPx() }
            val premier = remember { FocusRequester() }
            LaunchedEffect(Unit) { repeat(10) { withFrameNanos { }; if (runCatching { premier.requestFocus() }.isSuccess) return@LaunchedEffect } }
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(0, decalage),
                onDismissRequest = { ouvert = false; aRefocaliser = true },
                properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
            ) {
                Surface(
                    modifier = Modifier.width(largeurListe),
                    shape = RoundedCornerShape(12.dp),
                    colors = SurfaceDefaults.colors(containerColor = Flex.Surface.copy(alpha = 0.97f)),
                    border = androidx.tv.material3.Border(BorderStroke(1.dp, Color(0x33FFFFFF))),
                ) {
                    androidx.compose.foundation.layout.Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        choix.forEachIndexed { i, c ->
                            val coche = c.id in coches
                            Surface(
                                onClick = { onToggle(c) },
                                modifier = Modifier.fillMaxWidth().height(HauteurLigne).then(if (i == 0) Modifier.focusRequester(premier) else Modifier),
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = if (coche) Color(0x1FFFFFFF) else Color.Transparent,
                                    contentColor = if (coche) Flex.Accent else Flex.Texte,
                                    focusedContainerColor = Color.White,
                                    focusedContentColor = Flex.Fond,
                                ),
                            ) {
                                Row(Modifier.fillMaxHeight().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.width(18.dp)) { if (coche) Icon(Icons.Filled.Check, contentDescription = "Coché", modifier = Modifier.size(13.dp)) }
                                    Text(c.libelle, fontSize = 12.sp, fontWeight = if (coche) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
