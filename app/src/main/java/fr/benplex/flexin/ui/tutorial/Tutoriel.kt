package fr.benplex.flexin.ui.tutorial

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Demandes
import fr.benplex.flexin.data.Item
import fr.benplex.flexin.ui.components.FlexinLogo
import fr.benplex.flexin.ui.theme.Flex

/** Guide de démarrage : s'ouvre à la première utilisation de chaque profil (sur cette TV), puis depuis le menu du profil. */
object Tutoriel {
    var ouvert by mutableStateOf(false)

    private fun prefs() = Flexin.app.getSharedPreferences("flexin", Context.MODE_PRIVATE)
    private fun cle() = "tuto.${Flexin.api.session.userId}"

    fun ouvrirSiPremiere() {
        if (Flexin.api.session.userId != null && !prefs().getBoolean(cle(), false)) ouvert = true
    }

    fun marquerVu() { prefs().edit().putBoolean(cle(), true).apply() }
}

private class Page(val etape: String, val titre: String, val paragraphes: List<String>, val astuce: String)

private val PAGES = listOf(
    Page("Profils", "Un profil pour chacun",
        listOf("Au lancement, **« Qui regarde ? »** te laisse choisir ton profil. Chaque personne de la maison a le sien : sa liste, ses suggestions, sa progression.",
            "Un **profil enfant** (badge ENFANT) ne montre que des dessins animés adaptés aux plus petits."),
        "Coche **« Toujours lancer ce profil »** pour ne plus avoir à choisir sur cette TV."),
    Page("Accueil", "Reprendre où tu t’es arrêté",
        listOf("La rangée **« Continuer à regarder »** te ramène exactement là où tu en étais, sur tous tes écrans.",
            "Un titre ne t’intéresse plus ? **Maintiens OK** (appui long) sur l’affiche : un menu te propose de le retirer de la liste."),
        "Retirer de « Continuer à regarder » ne supprime ni le film ni la série, il disparaît juste de cette rangée."),
    Page("Tops et tendances", "Les tops et les tendances",
        listOf("**Top 10** : les titres les plus regardés sur le serveur, numérotés de 1 à 10.",
            "**Tendances** : le carrousel en haut de chaque rubrique met en avant ce qui monte en ce moment."),
        "Chaque rubrique (Films, Séries, Animation) a ses propres tops et tendances."),
    Page("Pour toi", "Des idées pour ce soir",
        listOf("**« Vous pourriez aimer… »** s’appuie sur ce que tu as regardé ces derniers mois.",
            "**« Ce soir on regarde… »** te tire 20 titres au hasard chaque jour à 9 h, sans rien que tu aies vu récemment."),
        "Une nouvelle sélection chaque matin : reviens demain pour d’autres idées."),
    Page("Parcourir", "Trouver exactement ce que tu veux",
        listOf("Sous le menu, choisis **« Tous les films »** pour voir toute la bibliothèque, ou un **genre** dans le menu déroulant.",
            "Le menu **« Qualité »** se coche : **IMAX**, **4K**, **1080p**, seuls ou ensemble. « Trier par » range par titre, date ou note."),
        "La Recherche accepte un titre, un acteur ou un genre, avec le clavier de l’appli."),
    Page("Demandes", "Un film manque ? Demande-le",
        listOf("Dans la **Recherche**, si un titre n’est pas dans la bibliothèque, tu peux le **demander** d’un clic.",
            "Il est **ajouté** à la bibliothèque dès que possible. **Tu es prévenu** quand ta demande est ajoutée, et tu retrouves toutes tes demandes dans la section « Demandes »."),
        "Les demandes ne sont pas disponibles sur les profils enfants."),
    Page("Fiche", "Ma liste, bandes-annonces et plus",
        listOf("Sur la fiche d’un titre : **Lecture**, **Bande-annonce**, **Ma liste** (pour le retrouver vite) et les versions disponibles.",
            "Choisis la **langue** et les **sous-titres** avant de lancer, ou pendant la lecture."),
        "Ajoute à « Ma liste » ce que tu veux voir plus tard : une rubrique dédiée t’attend dans le menu."),
    Page("Fin", "Ce guide reste à portée de main",
        listOf("Tu peux le revoir quand tu veux : ouvre le **menu de ton profil** (en haut à droite), puis choisis **« Tutoriel »**.",
            "**Profite bien et bon visionnage !** 🍿"),
        "Le guide s’affiche une seule fois par profil, à la première utilisation."),
)

private fun md(s: String): AnnotatedString = buildAnnotatedString {
    s.split("**").forEachIndexed { i, p ->
        if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color.White)) { append(p) } else append(p)
    }
}

private val Panneau = Color(0xFF10172C)
private val Trait = Color(0xFF26304D)
private val Or = Color(0xFFF5D76E)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TutorielDialog() {
    val fin = { Tutoriel.marquerVu(); Tutoriel.ouvert = false }
    var affiches by remember { mutableStateOf<List<Item>>(emptyList()) }
    LaunchedEffect(Unit) { affiches = runCatching { Flexin.api.affichesTuto() }.getOrDefault(emptyList()) }
    // Pas de « Demandes » pour un profil enfant ni hors du serveur Flexin
    val pages = remember { PAGES.filter { it.etape != "Demandes" || Demandes.disponibles } }
    // 0 = bienvenue (image seule), puis les pages, la dernière referme le guide
    var i by remember { mutableIntStateOf(0) }
    val suivant = remember { FocusRequester() }
    LaunchedEffect(i) { kotlinx.coroutines.delay(80); runCatching { suivant.requestFocus() } }
    val total = pages.size + 1

    Dialog(onDismissRequest = fin, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF16224A), Flex.Fond), radius = 900f)).padding(horizontal = 56.dp, vertical = 30.dp)) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Panneau).border(1.dp, Trait, RoundedCornerShape(22.dp))) {
                if (i == 0) {
                    Bienvenue(affiches)
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp)) {
                        Bouton("Commencer", Modifier.focusRequester(suivant), grand = true) { i = 1 }
                    }
                } else {
                    val p = pages[i - 1]
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1.15f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            Fond(affiches, i)
                            Box(Modifier.padding(24.dp)) { Visuel(p.etape, affiches) }
                        }
                        Box(Modifier.width(1.dp).fillMaxHeight().background(Trait))
                        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 32.dp, end = 32.dp, top = 30.dp, bottom = 22.dp)) {
                            Text("$i / $total · ${p.etape}".uppercase(), color = Flex.Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(p.titre, color = Color(0xFFE8ECF6), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 29.sp)
                            Spacer(Modifier.height(12.dp))
                            p.paragraphes.forEach { Text(md(it), color = Color(0xFFC4CCE0), fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(bottom = 8.dp)) }
                            Row(
                                Modifier.fillMaxWidth().background(Color(0x1A4DA3FF), RoundedCornerShape(10.dp)).border(1.dp, Color(0x444DA3FF), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("💡", fontSize = 12.sp)
                                Text(md(p.astuce), color = Color(0xFFCFE3FF), fontSize = 11.sp, lineHeight = 15.sp)
                            }
                            Spacer(Modifier.weight(1f))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    repeat(total) { k ->
                                        Box(Modifier.height(6.dp).width(if (k == i) 20.dp else 6.dp).background(if (k == i) Flex.Accent else Color(0x30FFFFFF), CircleShape))
                                    }
                                }
                                Bouton("Précédent", Modifier) { i-- }
                                Bouton(if (i == pages.size) "Terminer" else "Suivant", Modifier.focusRequester(suivant)) { if (i == pages.size) fin() else i++ }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Bouton(texte: String, modifier: Modifier, grand: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x1AFFFFFF), contentColor = Color(0xFFCDD6EA),
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        Text(
            texte, fontSize = if (grand) 15.sp else 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = if (grand) 30.dp else 18.dp, vertical = if (grand) 11.dp else 8.dp),
        )
    }
}

// ---------- Illustrations : de vraies affiches de la bibliothèque, dans de fausses maquettes d'écran ----------

private fun url(items: List<Item>, i: Int): String? = items.getOrNull(i % items.size.coerceAtLeast(1))?.let { Flexin.api.poster(it) }
private fun fond(items: List<Item>, i: Int): String? = items.getOrNull(i % items.size.coerceAtLeast(1))?.let { Flexin.api.backdrop(it) }

@Composable
private fun Image(url: String?, modifier: Modifier) {
    Box(modifier.background(Flex.Surface)) {
        if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Fond de la partie image : un fond de film assombri, différent à chaque page. */
@Composable
private fun BoxScope.Fond(affiches: List<Item>, i: Int) {
    Image(fond(affiches, i * 3 + 2), Modifier.matchParentSize())
    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0xB80A0F20), Color(0xE60A0F20)))))
}

@Composable
private fun Bienvenue(affiches: List<Item>) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(3) { r ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(4) { c -> Image(fond(affiches, r * 4 + c), Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))) }
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xF00B1020), Color(0x800B1020), Color(0x000B1020)), radius = 520f)))
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlexinLogo(height = 64.dp)
            Text("Bienvenue !", color = Color(0xFFE8ECF6), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
            Text("Films, séries et animation, sur ta TV", color = Color(0xFFC4CCE0), fontSize = 14.sp)
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun Visuel(etape: String, a: List<Item>) {
    when (etape) {
        "Profils" -> PageProfils(a)
        "Accueil" -> Mini {
            Nav("Accueil"); Titre("Continuer à regarder")
            Box {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { repeat(3) { Large(fond(a, it), if (it == 1) true else false, listOf(62, 30, 80)[it]) } }
                Menu(listOf("✕ Retirer de la liste" to true, "▶ Reprendre" to false, "ℹ Voir la fiche" to false), Modifier.offset(x = 100.dp, y = 44.dp).width(130.dp))
                Etiquette("Appui long sur OK", Modifier.offset(x = 84.dp, y = (-9).dp))
            }
            Spacer(Modifier.height(58.dp)); Titre("Ajoutés récemment"); RangeeAffiches(a, 5, 3)
        }
        "Tops et tendances" -> Mini {
            Nav("Films")
            Box(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(8.dp))) {
                Image(fond(a, 5), Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xE00B1020), Color(0x300B1020)))))
                Column(Modifier.padding(10.dp)) { Text("🔥 Tendances", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold); Text("Ce que tout le monde regarde cette semaine", color = Color(0xBBFFFFFF), fontSize = 8.sp) }
            }
            Titre("Top 10 des films")
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(4) { k -> Box { Affiche(url(a, k), k == 0); Text("${k + 1}", color = Flex.Fond, fontSize = 34.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.BottomStart).offset(x = (-2).dp, y = 8.dp)) } }
            }
        }
        "Pour toi" -> Mini {
            Nav("Films"); Titre("Vous pourriez aimer…"); RangeeAffiches(a, 5, 1)
            Titre("🎲 Ce soir on regarde…"); Box { RangeeAffiches(a, 5, 4, focus = 0); Etiquette("Renouvelé à 9 h", Modifier.align(Alignment.TopEnd).offset(y = (-6).dp)) }
        }
        "Parcourir" -> Mini {
            Nav("Films")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Puce("Tout", true); Puce("Tous les films", false); Spacer(Modifier.weight(1f)); Puce("Genre ▾", false); Puce("Qualité : IMAX + 4K ▾", true); Puce("Trier par ▾", false)
            }
            Box(Modifier.fillMaxWidth()) { Menu(listOf("✓ IMAX" to false, "✓ 4K" to true, "   1080p" to false), Modifier.align(Alignment.TopEnd).offset(x = (-50).dp).width(96.dp)) }
            Spacer(Modifier.height(48.dp)); Titre("IMAX et 4K"); RangeeAffiches(a, 4, 2)
        }
        "Demandes" -> Mini {
            Nav("Recherche")
            Text("dune▏", color = Color.White, fontSize = 10.sp, modifier = Modifier.fillMaxWidth().background(Flex.Surface, RoundedCornerShape(7.dp)).padding(9.dp))
            Titre("Pas encore dans la bibliothèque")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                Affiche(url(a, 3), true); Affiche(url(a, 1), false)
                Column(Modifier.padding(start = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Dune", color = Color(0xFFB9C3D6), fontSize = 10.sp)
                    Text("＋ Demander", color = Flex.Fond, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.background(Color.White, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
        }
        "Fiche" -> Mini(padding = 0.dp) {
            Box(Modifier.fillMaxWidth().height(92.dp)) { Image(fond(a, 8), Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x000B1020), Flex.Fond)))) }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(a.getOrNull(8 % a.size.coerceAtLeast(1))?.name ?: "", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("2014 · 2 h 49 · IMAX · 4K · Dolby Atmos", color = Color(0xFF9AA6C2), fontSize = 8.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Puce("▶ Lecture", true, grand = true); Puce("Bande-annonce", false, grand = true); Puce("＋ Ma liste", false, grand = true) }
            }
        }
        else -> Mini(minHeight = 220.dp) {
            Nav("Accueil")
            Box(Modifier.fillMaxWidth()) {
                Menu(listOf("👤 Changer de profil" to false, "⚙ Paramètres" to false, "📖 Tutoriel" to true, "⏏ Déconnexion" to false), Modifier.align(Alignment.TopEnd).width(140.dp))
            }
            Spacer(Modifier.height(24.dp)); Text("Menu du profil → Tutoriel", color = Color(0xFF9AA6C2), fontSize = 9.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun PageProfils(a: List<Item>) {
    Box(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, Trait, RoundedCornerShape(10.dp))) {
        Image(fond(a, 4), Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Color(0xCC0B1020)))
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Qui regarde ?", color = Color(0xFFE8ECF6), fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                listOf("Charles" to false, "Ben" to false, "Emma" to true, "Lucas" to true).forEachIndexed { k, (n, e) ->
                    Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Image(url(a, k + 4), Modifier.size(46.dp).scale(if (k == 0) 1.12f else 1f).clip(CircleShape).then(if (k == 0) Modifier.border(2.dp, Color.White, CircleShape) else Modifier))
                        if (e) Text("ENFANT", color = Flex.Fond, fontSize = 6.sp, fontWeight = FontWeight.Black, modifier = Modifier.background(Flex.Etoile, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
                        Text(n, color = if (k == 0) Color.White else Color(0xFFB9C3D6), fontSize = 9.sp, fontWeight = if (k == 0) FontWeight.ExtraBold else FontWeight.SemiBold)
                    }
                }
                Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(46.dp).background(Color(0x14FFFFFF), CircleShape).border(2.dp, Color(0x4DFFFFFF), CircleShape), contentAlignment = Alignment.Center) { Text("+", color = Color(0xB3FFFFFF), fontSize = 22.sp) }
                    Text("Ajouter", color = Color(0xFFB9C3D6), fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(10.dp).border(1.5.dp, Color(0x99FFFFFF), RoundedCornerShape(2.dp)))
                Text("Toujours lancer ce profil (Charles)", color = Color(0xFFB9C3D6), fontSize = 8.sp)
            }
            Text("Gérer les profils", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.background(Color(0x1FFFFFFF), CircleShape).padding(horizontal = 14.dp, vertical = 5.dp))
        }
    }
}

@Composable
private fun Mini(padding: Dp = 12.dp, minHeight: Dp = 0.dp, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Flex.Fond).border(1.dp, Trait, RoundedCornerShape(10.dp))
            .padding(padding).then(if (minHeight > 0.dp) Modifier.height(minHeight) else Modifier),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
    )
}

@Composable
private fun Nav(actif: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("FLEXIN", color = Flex.Accent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(end = 6.dp))
        listOf("Accueil", "Films", "Séries", "Animation", "Ma liste", "Recherche").forEach {
            Text(it, color = if (it == actif) Color.White else Color(0xFF9AA6C2), fontSize = 7.sp, maxLines = 1,
                modifier = Modifier.then(if (it == actif) Modifier.background(Color(0x24FFFFFF), CircleShape) else Modifier).padding(horizontal = 6.dp, vertical = 3.dp))
        }
    }
}

@Composable private fun Titre(t: String) = Text(t, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Affiche(url: String?, focus: Boolean, w: Dp = 48.dp) {
    Image(url, Modifier.width(w).aspectRatio(2f / 3f).scale(if (focus) 1.07f else 1f).clip(RoundedCornerShape(6.dp)).then(if (focus) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier))
}

@Composable
private fun RangeeAffiches(a: List<Item>, n: Int, depart: Int, focus: Int = -1) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { repeat(n) { Affiche(url(a, depart + it), it == focus) } }
}

@Composable
private fun Large(url: String?, focus: Boolean, pct: Int) {
    Box(Modifier.width(92.dp).aspectRatio(16f / 9f).scale(if (focus) 1.05f else 1f).clip(RoundedCornerShape(6.dp)).then(if (focus) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier)) {
        Image(url, Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(pct / 100f).height(3.dp).background(Flex.Accent))
    }
}

@Composable
private fun Menu(lignes: List<Pair<String, Boolean>>, modifier: Modifier) {
    Column(modifier.background(Color(0xFF1C2540), RoundedCornerShape(8.dp)).border(1.dp, Color(0x30FFFFFF), RoundedCornerShape(8.dp)).padding(4.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        lignes.forEach { (t, f) ->
            Text(t, color = if (f) Flex.Fond else Color.White, fontSize = 8.sp, fontWeight = if (f) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.fillMaxWidth().then(if (f) Modifier.background(Color.White, RoundedCornerShape(5.dp)) else Modifier).padding(horizontal = 7.dp, vertical = 5.dp))
        }
    }
}

@Composable
private fun Puce(t: String, on: Boolean, grand: Boolean = false) {
    Text(t, color = if (on) Flex.Fond else Color(0xFF9AA6C2), fontSize = if (grand) 8.sp else 7.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
        modifier = Modifier.background(if (on) Color.White else Color(0x1AFFFFFF), CircleShape).padding(horizontal = if (grand) 11.dp else 7.dp, vertical = if (grand) 6.dp else 4.dp))
}

@Composable
private fun Etiquette(t: String, modifier: Modifier) {
    Text(t, color = Color(0xFF222222), fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, modifier = modifier.background(Or, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp))
}
