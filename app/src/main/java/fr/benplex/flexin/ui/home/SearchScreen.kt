package fr.benplex.flexin.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.ui.components.AnimatedBackdrop
import fr.benplex.flexin.ui.components.PosterCard
import fr.benplex.flexin.ui.components.TvKeyboard
import fr.benplex.flexin.ui.components.Caret
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import fr.benplex.flexin.ui.components.Scrims
import fr.benplex.flexin.ui.components.Section
import fr.benplex.flexin.ui.components.TopBar
import fr.benplex.flexin.ui.components.ProfileAction
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material.icons.filled.Add
import androidx.compose.ui.text.font.FontWeight
import fr.benplex.flexin.data.Absent
import fr.benplex.flexin.data.Demandes
import fr.benplex.flexin.ui.components.BoutonDialogue
import fr.benplex.flexin.ui.components.ConfirmDialog

@Composable
fun SearchScreen(openSection: (Section) -> Unit, openDetails: (String) -> Unit, onProfile: (ProfileAction) -> Unit) {
    val api = Flexin.api
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Item>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf<Item?>(null) }
    // Titres absents de la bibliothèque (Seerr) : on peut les demander
    var absents by remember { mutableStateOf<List<Absent>>(emptyList()) }
    var fondAbsent by remember { mutableStateOf<String?>(null) }
    var aDemander by remember { mutableStateOf<Absent?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(info) { if (info != null) { delay(4_000); info = null } }
    val field = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    val fieldFocused by interaction.collectIsFocusedAsState()

    LaunchedEffect(Unit) { delay(80); runCatching { field.requestFocus() } }
    // Recherche au fil de la frappe, avec une petite pause pour ne pas interroger le serveur à chaque lettre
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) { results = emptyList(); absents = emptyList(); return@LaunchedEffect }
        delay(350)
        searching = true
        try {
        results = runCatching { api.search(q) }.getOrDefault(emptyList()).distinctBy { it.id }
        } finally { searching = false }
        // Puis ce qu'on peut demander (une seconde de plus : Seerr interroge TMDB)
        absents = if (Demandes.disponibles) runCatching { Demandes.absents(q) }.getOrDefault(emptyList()).distinctBy { "${it.type}${it.tmdb}" } else emptyList()
    }

    Box(Modifier.fillMaxSize()) {
        AnimatedBackdrop(fondAbsent ?: focused?.let { api.backdrop(it) }, Modifier.fillMaxSize())
        Scrims()
        Column(Modifier.fillMaxSize()) {
            TopBar(Section.Recherche, openSection, onProfile)
            Row(Modifier.fillMaxSize()) {
            // Clavier intégré à gauche (le clavier Android ne s'ouvre jamais), résultats à droite au fil de la frappe
            Column(
                Modifier.padding(start = 48.dp, top = 8.dp).width(270.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(40.dp)
                        .background(Color(0x1AFFFFFF), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = Flex.TexteDoux, modifier = Modifier.size(16.dp))
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        if (query.isEmpty()) { Caret(); Text(" Titre, série…", color = Flex.TexteDiscret, fontSize = 14.sp) }
                        else { Text(query, color = Color.White, fontSize = 15.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false)); Caret() }
                    }
                }
                TvKeyboard(
                    onText = { query += it },
                    onBackspace = { query = query.dropLast(1) },
                    onClear = { query = "" },
                    firstKey = field,
                )
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
            when {
                query.trim().length < 2 -> Message("Tape au moins deux lettres.")
                searching && results.isEmpty() -> Message("Recherche…")
                results.isEmpty() && absents.isEmpty() -> Message("Aucun résultat pour « ${query.trim()} ».")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(100.dp),
                    contentPadding = PaddingValues(start = 28.dp, end = 48.dp, top = 8.dp, bottom = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(results, key = { it.id }) { item ->
                        PosterCard(api.poster(item), item.name, onClick = { openDetails(item.id) }, onFocus = { focused = item; fondAbsent = null })
                    }
                    if (absents.isNotEmpty()) {
                        item(key = "\u0000absents", span = { GridItemSpan(maxLineSpan) }) {
                            Column(Modifier.padding(top = if (results.isEmpty()) 0.dp else 14.dp)) {
                                Text("Pas encore sur Flexin", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text("Demande-les : ils seront ajoutés dès que possible.", color = Flex.TexteDoux, fontSize = 11.sp)
                            }
                        }
                        items(absents, key = { "d${it.type}${it.tmdb}" }) { a ->
                            PosterCard(
                                a.affiche.orEmpty(), a.titre + (a.annee?.let { " ($it)" } ?: ""),
                                onClick = { aDemander = a },
                                onFocus = { fondAbsent = a.fond },
                                badge = a.libelleStatut, badgeFort = a.statut != "demandable",
                            )
                        }
                    }
                }
            }
            }
            }
        }
        info?.let {
            Text(
                it, color = Color.White, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp)
                    .background(Flex.Surface, RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
        aDemander?.let { a ->
            val libre = a.statut == "demandable"
            val details = listOfNotNull(if (a.serie) "Série (toutes les saisons)" else "Film", a.annee, a.note?.let { "★ %.1f".format(it) }).joinToString(" · ")
            ConfirmDialog(
                if (libre) "Demander « ${a.titre} » ?" else a.titre,
                details + (a.resume?.let { "\n\n" + it.take(260) + if (it.length > 260) "…" else "" } ?: "") +
                    if (libre) "" else "\n\nDéjà demandé : il arrivera bientôt.",
                if (libre) listOf(
                    BoutonDialogue("Demander", Icons.Filled.Add, primary = true) {
                        aDemander = null
                        scope.launch {
                            info = runCatching { Demandes.demander(a) }.fold(
                                { m -> absents = absents.map { if (it == a) it.copy(statut = "demande") else it }; m },
                                { e -> e.message ?: "Demande impossible. Réessaie plus tard." },
                            )
                        }
                    },
                    BoutonDialogue("Annuler", null) { aDemander = null },
                ) else listOf(BoutonDialogue("OK", null, primary = true) { aDemander = null }),
                onDismiss = { aDemander = null },
            )
        }
    }
}
