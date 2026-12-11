package fr.benplex.flexin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.People
import fr.benplex.flexin.ui.components.BoutonDialogue
import fr.benplex.flexin.ui.components.ConfirmDialog
import fr.benplex.flexin.cast.Cast
import fr.benplex.flexin.data.Profiles
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import fr.benplex.flexin.data.JellyfinClient
import fr.benplex.flexin.data.Session
import fr.benplex.flexin.ui.details.DetailsScreen
import fr.benplex.flexin.ui.home.HomeScreen
import fr.benplex.flexin.ui.home.SearchScreen
import fr.benplex.flexin.ui.home.SectionScreen
import fr.benplex.flexin.ui.components.Section
import fr.benplex.flexin.ui.login.LoginScreen
import fr.benplex.flexin.ui.login.RegisterScreen
import fr.benplex.flexin.ui.player.PlayerScreen
import fr.benplex.flexin.ui.live.LiveScreen
import fr.benplex.flexin.ui.live.LivePlayerScreen
import fr.benplex.flexin.ui.profile.ProfileScreen
import fr.benplex.flexin.ui.profile.AccountScreen
import fr.benplex.flexin.ui.profile.ProfileEditScreen
import fr.benplex.flexin.ui.profile.WhoScreen
import fr.benplex.flexin.ui.components.ProfileAction
import fr.benplex.flexin.ui.tutorial.Tutoriel
import fr.benplex.flexin.ui.theme.Flex
import fr.benplex.flexin.ui.theme.FlexinTheme

/** Accès global au client Jellyfin (une seule instance pour toute l'appli). */
object Flexin {
    lateinit var api: JellyfinClient
    lateinit var app: android.content.Context

    fun init(context: android.content.Context) {
        app = context.applicationContext
        if (!::api.isInitialized) api = JellyfinClient(Session(context.applicationContext))
    }
}

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        Cast.auPremierPlan = true
        Cast.demarrer(this)
    }

    override fun onPause() {
        Cast.auPremierPlan = false
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Flexin.init(this)
        fr.benplex.flexin.data.TvCaps.init(this)
        // TV : interface à la télécommande, en paysage. Téléphone / tablette : interface tactile, rotation libre.
        val telephone = fr.benplex.flexin.ui.phone.Appareil.telephone(this)
        fr.benplex.flexin.data.LiveTv.appareilSeulement = telephone
        requestedOrientation = if (telephone) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        setContent {
            FlexinTheme {
                val nav = rememberNavController()
                // Écran affiché : noté dans le rapport en cas de plantage ; rapport précédent envoyé au serveur
                LaunchedEffect(nav) {
                    nav.addOnDestinationChangedListener { _, d, _ -> fr.benplex.flexin.data.Plantages.ecran = d.route }
                    delay(6_000)
                    if (Flexin.api.session.isLoggedIn) fr.benplex.flexin.data.Plantages.envoyerSiBesoin()
                }
                val session = Flexin.api.session
                session.migrateCompte()
                // Profils : « Qui regarde ? » à l'ouverture (passé tout seul s'il n'y a qu'un profil)
                val profils = { session.isDefaultServer }
                val start = when { !session.isLoggedIn -> "login"; profils() -> "who?auto=true"; else -> "home" }
                val afterLogin = {
                    nav.navigate(if (profils()) "who?auto=true" else "home") { popUpTo(0) { inclusive = true } }
                    Cast.demarrer(this@MainActivity)
                }
                // Garde-fou : un appui de l'utilisateur n'ouvre un écran que si l'écran affiché est installé
                // (pas pendant le fondu d'une transition). Un double appui sur OK ouvrait la fiche deux fois.
                val ready = { nav.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED }
                val playNow = { id: String, resume: Boolean -> nav.navigate("player/$id?resume=$resume") }
                // Lecture aléatoire d'une série : chaque épisode suivant est tiré au hasard
                val shuffleNow = { id: String -> nav.navigate("player/$id?resume=false&shuffle=true") }
                val openDetails = { id: String -> if (ready()) nav.navigate("details/$id") }
                val play = { id: String, resume: Boolean -> if (ready()) playNow(id, resume) }
                val playShuffle = { id: String -> if (ready()) shuffleNow(id) }
                // Les entrées du menu se remplacent entre elles : Retour ramène toujours à l'accueil
                val openSection = { s: Section ->
                    if (ready()) {
                        if (s == Section.Accueil) nav.popBackStack("home", inclusive = false)
                        else nav.navigate(s.route) { popUpTo("home"); launchSingleTop = true }
                    }
                    Unit
                }
                // Retour : ne ferme que l'écran qui le demande, s'il est encore au premier plan. Deux retours
                // rapprochés (ou la fin d'un film pendant un appui sur Retour) fermaient aussi l'accueil : écran noir.
                fun back(e: NavBackStackEntry) { if (nav.currentBackStackEntry?.id == e.id) nav.popBackStack() }
                val logout = {
                    Cast.arreter(this@MainActivity)
                    Flexin.api.session.logout()
                    fr.benplex.flexin.data.LiveTv.reset()
                    nav.navigate("login") { popUpTo(0) { inclusive = true } }
                }
                // Barre du bas du téléphone : la rubrique choisie, ou « Plus »
                val onTab = { t: fr.benplex.flexin.ui.phone.PTab ->
                    if (ready()) {
                        if (t.section != null) openSection(t.section)
                        else nav.navigate("profile") { popUpTo("home"); launchSingleTop = true }
                    }
                    Unit
                }
                // Menu de la pastille de profil : Compte, Paramètres, Déconnexion (confirmée dans le menu)
                val onProfile = { a: ProfileAction ->
                    when (a) {
                        ProfileAction.Compte -> if (ready()) nav.navigate("account") { launchSingleTop = true }
                        ProfileAction.Parametres -> if (ready()) nav.navigate("profile") { launchSingleTop = true }
                        ProfileAction.Deconnexion -> logout()
                        ProfileAction.Profils -> if (ready()) nav.navigate("who?auto=false") { launchSingleTop = true }
                        ProfileAction.Dashboard -> if (ready()) nav.navigate("dashboard") { launchSingleTop = true }
                        ProfileAction.Tutoriel -> Tutoriel.ouvert = true
                    }
                }

                // « Caster sur ma TV » : écran d'attente (le lecteur en cours se ferme et enregistre sa position avec le
                // profil d'avant), passage sur le profil de l'expéditeur, puis accueil + lecteur au même moment
                val envoi by Cast.envoi.collectAsState()
                LaunchedEffect(envoi) {
                    val e = envoi ?: return@LaunchedEffect
                    Cast.envoi.value = null
                    if (!session.isLoggedIn || !Cast.frais(e)) return@LaunchedEffect
                    Cast.enCours = true
                    try {
                        nav.navigate("cast") { popUpTo(0) { inclusive = true } }
                        delay(900)
                        if (e.profil != session.userId) {
                            runCatching {
                                Profiles.list().firstOrNull { it.id == e.profil }?.let { Profiles.switchTo(it) }
                            }
                        }
                        session.profilChoisi = true
                        nav.navigate("home") { popUpTo(0) { inclusive = true } }
                        nav.navigate("player/${e.item}?resume=true&pos=${e.position}")
                    } finally { Cast.enCours = false }
                }

                // Dashboard : « Arrêter la lecture » ferme le lecteur affiché (film ou direct)
                val arret by Cast.arret.collectAsState()
                LaunchedEffect(arret) {
                    if (arret == 0) return@LaunchedEffect
                    val route = nav.currentBackStackEntry?.destination?.route.orEmpty()
                    if (route.startsWith("player/") || route.startsWith("live/")) nav.popBackStack()
                }
                val messageAdmin by Cast.message.collectAsState()

                Box(Modifier.fillMaxSize().background(Flex.Fond)) {
                    if (Tutoriel.ouvert) fr.benplex.flexin.ui.tutorial.TutorielDialog()
                    messageAdmin?.let { (de, texte) ->
                        ConfirmDialog("Message de $de", texte, listOf(BoutonDialogue("OK", null, primary = true) { Cast.message.value = null }), onDismiss = { Cast.message.value = null })
                    }
                    NavHost(
                        navController = nav,
                        startDestination = start,
                        enterTransition = { fadeIn(tween(350)) },
                        exitTransition = { fadeOut(tween(250)) },
                        popEnterTransition = { fadeIn(tween(350)) },
                        popExitTransition = { fadeOut(tween(250)) },
                    ) {
                        composable("login") {
                            if (telephone) fr.benplex.flexin.ui.phone.PhoneLogin(onLoggedIn = { afterLogin() }, onRegister = { if (ready()) nav.navigate("register") })
                            else LoginScreen(
                                onLoggedIn = { afterLogin() },
                                onRegister = { if (ready()) nav.navigate("register") },
                            )
                        }
                        composable("register") { e ->
                            if (telephone) fr.benplex.flexin.ui.phone.PhoneRegister(onLoggedIn = { afterLogin() }, onBack = { back(e) })
                            else RegisterScreen(
                                onLoggedIn = { afterLogin() },
                                onBack = { back(e) },
                            )
                        }
                        composable(
                            "who?auto={auto}",
                            arguments = listOf(navArgument("auto") { type = NavType.BoolType; defaultValue = false }),
                        ) { e ->
                            if (telephone) fr.benplex.flexin.ui.phone.PhoneWho(
                                auto = e.arguments?.getBoolean("auto") ?: false,
                                onChosen = { if (!Cast.enCours) nav.navigate("home") { popUpTo(0) { inclusive = true } } },
                                onEdit = { id -> if (ready()) nav.navigate("profil?id=${id.orEmpty()}") },
                                onSetup = { id -> nav.navigate("profil?id=$id") },
                            ) else WhoScreen(
                                auto = e.arguments?.getBoolean("auto") ?: false,
                                // Nouveau profil : l'accueil repart de zéro (ses reprises, sa liste)
                                // Pendant un cast, l'envoi choisit lui-même le profil et l'écran
                                onChosen = { if (!Cast.enCours) nav.navigate("home") { popUpTo(0) { inclusive = true } } },
                                onEdit = { id -> if (ready()) nav.navigate("profil?id=${id.orEmpty()}") },
                                // Premier lancement d'un compte : création de son profil, sans attendre la fin du fondu
                                onSetup = { id -> nav.navigate("profil?id=$id") },
                            )
                        }
                        composable(
                            "profil?id={id}",
                            arguments = listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" }),
                        ) { e ->
                            val pid = e.arguments?.getString("id")?.takeIf { it.isNotBlank() }
                            if (telephone) fr.benplex.flexin.ui.phone.PhoneProfilEdit(pid, onDone = { back(e) })
                            else ProfileEditScreen(pid, onDone = { back(e) })
                        }
                        composable("cast") {
                            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                androidx.tv.material3.Text("Lecture envoyée depuis le téléphone…", color = Flex.TexteDoux)
                            }
                        }
                        composable("home") {
                            // Demandes devenues disponibles (ou refusées) : annoncées une fois à l'ouverture
                            var annonces by remember { mutableStateOf<List<fr.benplex.flexin.data.Demandes.Notif>>(emptyList()) }
                            LaunchedEffect(Unit) {
                                if (fr.benplex.flexin.data.Demandes.notifsVues || !fr.benplex.flexin.data.Demandes.disponibles) return@LaunchedEffect
                                fr.benplex.flexin.data.Demandes.notifsVues = true
                                annonces = runCatching { fr.benplex.flexin.data.Demandes.notifs() }.getOrDefault(emptyList())
                            }
                            // Première fois sur ce profil : le guide s'ouvre, une fois les annonces de demandes fermées (pas pendant un cast)
                            LaunchedEffect(Unit) {
                                delay(2_000)
                                repeat(30) {
                                    if (Cast.enCours || nav.currentBackStackEntry?.destination?.route != "home") return@LaunchedEffect
                                    if (annonces.isEmpty()) { Tutoriel.ouvrirSiPremiere(); return@LaunchedEffect }
                                    delay(1_000)
                                }
                            }
                            if (annonces.isNotEmpty()) {
                                val fermer = {
                                    annonces = emptyList()
                                    lifecycleScope.launch { runCatching { fr.benplex.flexin.data.Demandes.lues() } }
                                    Unit
                                }
                                ConfirmDialog(
                                    if (annonces.any { it.statut == "disponible" }) "Bonne nouvelle !" else "Tes demandes",
                                    annonces.joinToString("\n") { "• " + it.texte },
                                    listOf(BoutonDialogue("OK", null, primary = true, action = fermer)),
                                    onDismiss = fermer,
                                )
                            }
                            // Nouvelle version disponible : proposée une fois par ouverture de l'appli, après le choix du profil
                            var majOuverte by remember { mutableStateOf(false) }
                            var majLancee by remember { mutableStateOf(false) }
                            LaunchedEffect(Unit) {
                                if (fr.benplex.flexin.data.Updater.proposee) return@LaunchedEffect
                                runCatching { fr.benplex.flexin.data.Updater.check() }
                                if (!fr.benplex.flexin.data.Updater.available) return@LaunchedEffect
                                repeat(60) {
                                    if (Cast.enCours || nav.currentBackStackEntry?.destination?.route != "home") return@LaunchedEffect
                                    if (annonces.isEmpty() && !Tutoriel.ouvert) {
                                        fr.benplex.flexin.data.Updater.proposee = true
                                        majOuverte = true
                                        return@LaunchedEffect
                                    }
                                    delay(1_000)
                                }
                            }
                            // Le téléchargement terminé (ou échoué), la fenêtre se ferme
                            LaunchedEffect(fr.benplex.flexin.data.Updater.progress) {
                                if (majLancee && fr.benplex.flexin.data.Updater.progress == null) { majOuverte = false; majLancee = false }
                            }
                            if (majOuverte) {
                                val upd = fr.benplex.flexin.data.Updater
                                val p = upd.progress
                                ConfirmDialog(
                                    "Mise à jour disponible",
                                    if (p != null) "Téléchargement… ${(p * 100).toInt()} %"
                                    else "La v${upd.latest} est prête (tu as la v${fr.benplex.flexin.BuildConfig.VERSION_NAME}).",
                                    if (p != null) emptyList() else listOf(
                                        BoutonDialogue("Mettre à jour", Icons.Filled.SystemUpdate, primary = true) {
                                            upd.install(this@MainActivity)
                                            if (upd.progress != null) majLancee = true else majOuverte = false
                                        },
                                        BoutonDialogue("Plus tard", Icons.Filled.Close) { majOuverte = false },
                                    ),
                                    onDismiss = { if (p == null) majOuverte = false },
                                )
                            }
                            // Retour sur l'accueil : on demande au lieu de fermer l'appli d'un coup
                            var quitter by remember { mutableStateOf(false) }
                            BackHandler { quitter = true }
                            if (quitter) {
                                val fermer = { quitter = false }
                                ConfirmDialog(
                                    "Quitter Flexin ?", null,
                                    listOfNotNull(
                                        if (profils()) BoutonDialogue("Changer de profil", Icons.Filled.People) {
                                            fermer(); onProfile(ProfileAction.Profils)
                                        } else null,
                                        BoutonDialogue("Quitter l'application", Icons.AutoMirrored.Filled.ExitToApp, primary = true) {
                                            fermer(); finishAndRemoveTask()
                                        },
                                        BoutonDialogue("Annuler", Icons.Filled.Close, action = fermer),
                                    ),
                                    onDismiss = fermer,
                                )
                            }
                            if (telephone) fr.benplex.flexin.ui.phone.PhoneHome(openDetails, play, onTab)
                            else HomeScreen(
                                openDetails = openDetails,
                                play = play,
                                openSection = openSection,
                                onProfile = onProfile,
                            )
                        }
                        Section.entries.filter { it.route.startsWith("section/") }.forEach { s ->
                            composable(s.route) {
                                if (telephone) fr.benplex.flexin.ui.phone.PhoneSection(s, openDetails, onTab)
                                else SectionScreen(s, openSection, openDetails, onProfile)
                            }
                        }
                        composable("live") {
                            if (telephone) fr.benplex.flexin.ui.phone.PhoneLive(onPlay = { id -> if (ready()) nav.navigate("live/$id") }, onTab = onTab)
                            else LiveScreen(openSection, onProfile, play = { id -> if (ready()) nav.navigate("live/$id") })
                        }
                        composable("live/{id}") { e ->
                            val id = e.arguments?.getString("id")?.toIntOrNull()
                            if (telephone) DisposableEffect(Unit) {
                                fr.benplex.flexin.ui.phone.Appareil.lecteur(this@MainActivity, true)
                                onDispose { fr.benplex.flexin.ui.phone.Appareil.lecteur(this@MainActivity, false) }
                            }
                            if (id == null) LaunchedEffect(Unit) { back(e) }
                            else LivePlayerScreen(id, onExit = { back(e) })
                        }
                        composable("search") {
                            if (telephone) fr.benplex.flexin.ui.phone.PhoneSearch(openDetails, onTab)
                            else SearchScreen(openSection, openDetails, onProfile)
                        }
                        composable("profile") { e ->
                            if (telephone) fr.benplex.flexin.ui.phone.PhoneMore(
                                openSection = openSection,
                                onLive = { if (ready()) nav.navigate("live") { launchSingleTop = true } },
                                onProfile = onProfile, onTab = onTab,
                            ) else ProfileScreen(
                            onLogout = logout, onBack = { back(e) },
                            onProfils = { nav.navigate("who?auto=false") { launchSingleTop = true } },
                            onDashboard = { nav.navigate("dashboard") { launchSingleTop = true } },
                            onTv = { nav.navigate("live") { launchSingleTop = true } },
                        ) }
                        composable("account") { AccountScreen() }
                        composable("dashboard") { e -> fr.benplex.flexin.ui.admin.DashboardScreen(onBack = { back(e) }) }
                        composable("details/{id}") { e ->
                            if (telephone) fr.benplex.flexin.ui.phone.PhoneDetails(e.arguments?.getString("id").orEmpty(), openDetails, play, playShuffle, onBack = { back(e) })
                            else DetailsScreen(e.arguments?.getString("id").orEmpty(), openDetails, play, onBack = { back(e) }, playShuffle = playShuffle)
                        }
                        composable(
                            "player/{id}?resume={resume}&shuffle={shuffle}&pos={pos}",
                            arguments = listOf(
                                navArgument("resume") { type = NavType.BoolType; defaultValue = true },
                                navArgument("shuffle") { type = NavType.BoolType; defaultValue = false },
                                // Position de départ imposée (ms), pour un cast depuis Flexin web ; -1 sinon
                                navArgument("pos") { type = NavType.LongType; defaultValue = -1L },
                            ),
                        ) { e ->
                            if (telephone) DisposableEffect(Unit) {
                                fr.benplex.flexin.ui.phone.Appareil.lecteur(this@MainActivity, true)
                                onDispose { fr.benplex.flexin.ui.phone.Appareil.lecteur(this@MainActivity, false) }
                            }
                            PlayerScreen(
                                id = e.arguments?.getString("id").orEmpty(),
                                resume = e.arguments?.getBoolean("resume") ?: true,
                                startMs = e.arguments?.getLong("pos") ?: -1L,
                                onExit = { back(e) },
                                // Épisode suivant : remplace le lecteur en cours (Retour ramène à la fiche).
                                // Enchaînement voulu : pas de garde-fou ici, mais seulement si ce lecteur est encore affiché
                                onNext = { nextId, aleatoire ->
                                    if (nav.currentBackStackEntry?.id == e.id) {
                                        nav.popBackStack()
                                        if (aleatoire) shuffleNow(nextId) else playNow(nextId, true)
                                    }
                                },
                                shuffle = e.arguments?.getBoolean("shuffle") ?: false,
                            )
                        }
                    }
                }
            }
        }
    }
}
