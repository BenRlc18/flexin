package fr.benplex.flexin.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Profil
import fr.benplex.flexin.data.Profiles
import fr.benplex.flexin.data.Registration
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.launch

@Composable
private fun PEcranForm(titre: String, sous: String? = null, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Flex.Fond).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Flexin", color = Flex.Accent, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold)
        Text(titre, color = Flex.Texte, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        if (sous != null) Text(sous, color = Flex.TexteDiscret, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(22.dp))
        Column(Modifier.fillMaxWidth().widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

@Composable
fun PhoneLogin(onLoggedIn: () -> Unit, onRegister: () -> Unit) {
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("") }
    var mdp by remember { mutableStateOf("") }
    var erreur by remember { mutableStateOf<String?>(null) }
    var occupe by remember { mutableStateOf(false) }
    fun valider() {
        if (occupe || user.isBlank() || mdp.isEmpty()) return
        occupe = true; erreur = null
        scope.launch {
            try { val api = Flexin.api; api.login(api.session.server, user.trim(), mdp); onLoggedIn() }
            catch (e: Exception) { erreur = e.message ?: "Connexion impossible" }
            occupe = false
        }
    }
    PEcranForm("Connexion", "Les films et séries du serveur benplex") {
        PChamp(user, { user = it }, "Nom d’utilisateur")
        PChamp(mdp, { mdp = it }, "Mot de passe", motDePasse = true)
        erreur?.let { Text(it, color = Color(0xFFFF9A9A), fontSize = 13.sp) }
        PBouton(if (occupe) "Connexion…" else "Se connecter", ::valider, Modifier.fillMaxWidth(), primaire = true)
        Text("J’ai un code d’invitation", color = Flex.Accent, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clickable(onClick = onRegister).padding(10.dp))
    }
}

@Composable
fun PhoneRegister(onLoggedIn: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var mdp by remember { mutableStateOf("") }
    var mdp2 by remember { mutableStateOf("") }
    var erreur by remember { mutableStateOf<String?>(null) }
    var occupe by remember { mutableStateOf(false) }
    fun valider() {
        if (occupe) return
        when {
            code.isBlank() || user.isBlank() || mdp.isEmpty() -> { erreur = "Remplis tous les champs."; return }
            mdp != mdp2 -> { erreur = "Les deux mots de passe sont différents."; return }
        }
        occupe = true; erreur = null
        scope.launch {
            try {
                val api = Flexin.api
                Registration.register(code.trim(), user.trim(), mdp)
                api.login(api.session.server, user.trim(), mdp); onLoggedIn()
            } catch (e: Exception) { erreur = e.message ?: "Création impossible" }
            occupe = false
        }
    }
    PEcranForm("Créer mon compte", "Avec le code d’invitation reçu") {
        PChamp(code, { code = it.uppercase() }, "Code d’invitation")
        PChamp(user, { user = it }, "Nom d’utilisateur")
        PChamp(mdp, { mdp = it }, "Mot de passe", motDePasse = true)
        PChamp(mdp2, { mdp2 = it }, "Confirme le mot de passe", motDePasse = true)
        erreur?.let { Text(it, color = Color(0xFFFF9A9A), fontSize = 13.sp) }
        PBouton(if (occupe) "Création…" else "Créer mon compte", ::valider, Modifier.fillMaxWidth(), primaire = true)
        Text("Retour", color = Flex.Accent, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clickable(onClick = onBack).padding(10.dp))
    }
}

/** Pastille ronde d'un profil : l'affiche choisie, ou l'initiale. */
@Composable
private fun PAvatar(p: Profil?, taille: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val a = Profiles.avatar(p?.avatar)
    Box(modifier.size(taille).clip(CircleShape).background(Flex.Surface), contentAlignment = Alignment.Center) {
        if (a != null) Img(a.image, Modifier.fillMaxSize())
        else Text((p?.nom ?: "?").take(1).uppercase(), color = Flex.Accent, fontSize = (taille.value / 2.4f).sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** « Qui regarde ? » : mêmes règles que sur la TV (profil lancé tout seul, création au premier lancement). */
@Composable
fun PhoneWho(auto: Boolean, onChosen: () -> Unit, onEdit: (String?) -> Unit, onSetup: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val session = Flexin.api.session
    var profils by remember { mutableStateOf<List<Profil>?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var gerer by remember { mutableStateOf(false) }
    var occupe by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            Profiles.loadAvatars()
            val v = Profiles.vue()
            val l = v.profils
            if (auto && !v.compte.configure && !session.enfant) { onSetup(v.compte.id); return@LaunchedEffect }
            val lance = if (auto) l.firstOrNull { it.id == session.autoProfil } else null
            if (lance != null) {
                if (lance.id != session.userId || session.token == null) Profiles.switchTo(lance)
                else { session.profilChoisi = true; session.avatar = lance.avatar }
                onChosen(); return@LaunchedEffect
            }
            if (auto && session.autoProfil != null) session.autoProfil = null
            profils = l
        } catch (e: Exception) {
            if (auto) { session.profilChoisi = true; onChosen() } else erreur = e.message
        }
    }
    Column(Modifier.fillMaxSize().background(Flex.Fond).safeDrawingPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (gerer) "Gérer les profils" else "Qui regarde ?", color = Flex.Texte, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(vertical = 24.dp))
        val l = profils
        when {
            erreur != null -> Text(erreur ?: "", color = Color(0xFFFF9A9A))
            l == null -> Text("Chargement…", color = Flex.TexteDiscret)
            else -> {
                LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    items(l, key = { it.id }) { p ->
                        Column(
                            Modifier.clickable {
                                if (occupe) return@clickable
                                if (gerer) onEdit(p.id)
                                else scope.launch {
                                    occupe = true
                                    try { Profiles.switchTo(p); onChosen() } catch (e: Exception) { erreur = e.message }
                                    occupe = false
                                }
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PAvatar(p, 84.dp)
                            Text(p.nom, color = Flex.Texte, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                            if (p.enfant) Text("Enfant", color = Flex.TexteDiscret, fontSize = 11.sp)
                        }
                    }
                    if (l.size < 6 && !session.enfant) item(key = "ajout") {
                        Column(Modifier.clickable { onEdit(null) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(84.dp).clip(CircleShape).background(Flex.Verre), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, "Ajouter", tint = Color.White, modifier = Modifier.size(34.dp)) }
                            Text("Ajouter", color = Flex.TexteDoux, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
                PBouton(if (gerer) "Terminé" else "Gérer les profils", { gerer = !gerer }, Modifier.padding(top = 12.dp))
            }
        }
    }
}

/** Création / modification d'un profil : nom, avatar, profil enfant ; suppression des profils secondaires. */
@Composable
fun PhoneProfilEdit(id: String?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val session = Flexin.api.session
    var existant by remember { mutableStateOf<Profil?>(null) }
    var nom by remember { mutableStateOf("") }
    var avatar by remember { mutableStateOf<String?>(null) }
    var enfant by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var occupe by remember { mutableStateOf(false) }
    var catalogue by remember { mutableStateOf(Profiles.avatars) }
    LaunchedEffect(id) {
        runCatching { catalogue = Profiles.loadAvatars() }
        if (id != null) runCatching { Profiles.list().firstOrNull { it.id == id } }.getOrNull()?.let { existant = it; nom = it.nom; avatar = it.avatar; enfant = it.enfant }
    }
    fun enregistrer() {
        if (occupe) return
        if (nom.isBlank() || avatar == null) { erreur = "Choisis un nom et un avatar."; return }
        occupe = true; erreur = null
        scope.launch {
            try {
                if (existant == null && id.isNullOrBlank().not()) Profiles.update(id!!, nom.trim(), avatar, null)
                else if (existant == null) Profiles.create(nom.trim(), avatar!!, enfant)
                else Profiles.update(existant!!.id, nom.trim(), avatar, if (existant!!.principal) null else enfant)
                if (existant?.id == session.userId || existant?.principal == true) session.avatar = avatar
                onDone()
            } catch (e: Exception) { erreur = e.message }
            occupe = false
        }
    }
    Column(Modifier.fillMaxSize().background(Flex.Fond).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (id == null) "Nouveau profil" else "Modifier le profil", color = Flex.Texte, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        PChamp(nom, { nom = it }, "Nom du profil")
        if (existant?.principal != true && !session.enfant) PPuce(if (enfant) "Profil enfant : oui" else "Profil enfant : non", enfant) { enfant = !enfant }
        Text("Avatar", color = Flex.TexteDoux, fontSize = 14.sp)
        val g = catalogue
        // Grille simple (dans une colonne défilante) : rangées de 4
        g.chunked(4).forEach { rang ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                rang.forEach { a ->
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(CircleShape).border(if (a.cle == avatar) 3.dp else 0.dp, Flex.Accent, CircleShape).clickable { avatar = a.cle },
                    ) { Img(a.image, Modifier.fillMaxSize()) }
                }
                repeat(4 - rang.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        erreur?.let { Text(it, color = Color(0xFFFF9A9A), fontSize = 13.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PBouton(if (occupe) "Enregistrement…" else "Enregistrer", ::enregistrer, primaire = true)
            PBouton("Annuler", onDone)
            if (existant != null && existant?.principal != true) PBouton("Supprimer", {
                scope.launch { try { Profiles.delete(existant!!.id); onDone() } catch (e: Exception) { erreur = e.message } }
            })
        }
    }
}
