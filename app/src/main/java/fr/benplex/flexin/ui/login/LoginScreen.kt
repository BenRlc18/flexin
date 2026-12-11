package fr.benplex.flexin.ui.login

import fr.benplex.flexin.ui.components.halo
import fr.benplex.flexin.ui.components.haloBrush
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.ui.components.AnimatedBackdrop
import fr.benplex.flexin.ui.components.FlexinLogo
import fr.benplex.flexin.ui.components.PillButton
import fr.benplex.flexin.ui.components.KeyboardMode
import fr.benplex.flexin.ui.components.TvKeyboard
import fr.benplex.flexin.ui.components.Caret
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.offset
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun LoginScreen(onLoggedIn: () -> Unit, onRegister: () -> Unit) {
    val api = Flexin.api
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf(api.session.userName ?: "") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var stayLogged by remember { mutableStateOf(api.session.rememberMe) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    // Fonds des films « à la une » de la dernière connexion ; à la toute première ouverture, demandés au service benplex
    var backdrops by remember { mutableStateOf(api.session.loginBackdrops) }
    var bgIndex by remember { mutableIntStateOf(0) }
    var advanced by remember { mutableStateOf(false) }
    var parCode by remember { mutableStateOf(false) }
    var isDefault by remember { mutableStateOf(api.session.isDefaultServer) }
    var serverHost by remember { mutableStateOf(api.session.server.substringAfter("://")) }
    BackHandler(enabled = advanced || parCode) { advanced = false; parCode = false }

    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    LaunchedEffect(Unit) {
        if (backdrops.isEmpty() && api.session.isDefaultServer) {
            backdrops = fr.benplex.flexin.data.Registration.firstBackdrops()
        }
    }
    LaunchedEffect(backdrops) {
        while (backdrops.size > 1) {
            delay(9_000)
            bgIndex = (bgIndex + 1) % backdrops.size
        }
    }

    fun submit() {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                api.session.rememberMe = stayLogged
                api.login(api.session.server, user.trim(), password)
                onLoggedIn()
            } catch (e: Exception) {
                error = e.message ?: "Connexion impossible"
            }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize().background(Flex.Fond)) {
        // Fond : lumières qui dérivent, puis les fonds des derniers films « à la une » s'il y en a
        // Moitié droite, jusqu'aux bords de l'écran : calque semi-transparent avec le fond animé (films à la une, ou halos
        // au premier lancement), dont le bord gauche se fond dans le fond sombre
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.55f)
                .fillMaxSize()
                .graphicsLayer { alpha = 0.72f; compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.horizontalGradient(0f to Color.Transparent, 0.38f to Color.Black),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            Aurora(Modifier.fillMaxSize())
            if (backdrops.isNotEmpty()) {
                AnimatedBackdrop(backdrops[bgIndex], Modifier.fillMaxSize())
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.55f to Color.Transparent, 1f to Flex.Fond.copy(alpha = 0.55f))
                )
            )
        }

        Column(
            Modifier.align(Alignment.CenterStart).padding(start = 64.dp).width(330.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlexinLogo(height = 48.dp)
            if (parCode) {
                QrLoginPanel(onLoggedIn = onLoggedIn, onBack = { parCode = false })
                return@Column
            }
            if (advanced) {
                ServerPanel(
                    isDefault = isDefault,
                    onChanged = {
                        isDefault = api.session.isDefaultServer
                        serverHost = api.session.server.substringAfter("://")
                        advanced = false
                    },
                    onBack = { advanced = false },
                )
                return@Column
            }
            Text("Connecte-toi avec ton compte Jellyfin", color = Flex.TexteDoux, fontSize = 13.sp)
            // Serveur personnalisé : on rappelle lequel est utilisé
            if (!isDefault) Text("Serveur : $serverHost", color = Flex.Accent, fontSize = 11.sp)
            Field("Utilisateur", user, { user = it }, KeyboardType.Text, Modifier.focusRequester(first))
            Field(
                "Mot de passe", password, { password = it }, KeyboardType.Password,
                hidden = !showPassword, onDone = ::submit,
                trailing = {
                    EyeButton(visible = showPassword) { showPassword = !showPassword }
                },
            )
            CheckRow("Rester connecté", stayLogged) { stayLogged = !stayLogged }
            error?.let { Text(it, color = Color(0xFFFF9A9A), fontSize = 12.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(if (busy) "Connexion…" else "Se connecter", Icons.AutoMirrored.Filled.Login, ::submit, primary = true)
                // Les codes d'invitation ne fonctionnent que sur le serveur de benplex
                if (isDefault) PillButton("Créer un compte", Icons.Filled.PersonAdd, onRegister)
            }
            PillButton("Se connecter avec un code (QR code)", Icons.Filled.QrCode2, { parCode = true })
            SmallLink("Options avancées") { advanced = true }
        }
    }
}

/** Trois halos bleutés qui tournent lentement : le fond du tout premier lancement. */
@Composable
private fun Aurora(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "aurore")
    val a by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(40_000, easing = LinearEasing)), label = "angle")
    val pulse by t.animateFloat(0.75f, 1f, infiniteRepeatable(tween(6_000), RepeatMode.Reverse), label = "pulse")
    // Dégradés créés une fois : à chaque image, on ne fait que les déplacer
    val bleu = remember { haloBrush(0f to Color(0x557CC4FF), 1f to Color.Transparent) }
    val violet = remember { haloBrush(0f to Color(0x40B69CFF), 1f to Color.Transparent) }
    val vert = remember { haloBrush(0f to Color(0x336FE3B4), 1f to Color.Transparent) }
    Canvas(modifier) {
        val w = size.width; val h = size.height
        halo(bleu, w * (0.68f + 0.08f * cos(a)), h * (0.35f + 0.1f * sin(a)), w * 0.42f * pulse)
        halo(violet, w * (0.85f + 0.06f * sin(a * 2)), h * (0.75f + 0.08f * cos(a)), w * 0.32f)
        halo(vert, w * (0.45f + 0.1f * sin(a)), h * (0.9f + 0.05f * cos(a * 2)), w * 0.3f * pulse)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CheckRow(text: String, checked: Boolean, onToggle: () -> Unit) {
    Surface(
        onClick = onToggle,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, contentColor = Flex.TexteDoux,
            focusedContainerColor = Color(0x26FFFFFF), focusedContentColor = Color.White,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(18.dp)
                    .background(if (checked) Flex.Accent else Color.Transparent, RoundedCornerShape(4.dp))
                    .border(2.dp, if (checked) Flex.Accent else Flex.TexteDiscret, RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (checked) Icon(Icons.Filled.Check, contentDescription = null, tint = Flex.Fond, modifier = Modifier.size(14.dp))
            }
            Text(text, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun EyeButton(visible: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x1AFFFFFF), contentColor = Flex.TexteDoux,
            focusedContainerColor = Color.White, focusedContentColor = Flex.Fond,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        modifier = Modifier.size(38.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = if (visible) "Masquer le mot de passe" else "Afficher le mot de passe",
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Champ de saisie pour la télécommande : OK ouvre le clavier intégré de Flexin (jamais le clavier Android).
 * « Suivant » passe au champ du dessous, « Valider » lance [onDone] s'il y en a un.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    type: KeyboardType,
    modifier: Modifier = Modifier,
    hidden: Boolean = false,
    onDone: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    var editing by remember { mutableStateOf(false) }
    // Mot de passe affiché en clair le temps de la saisie (touche « Afficher » du clavier)
    var voir by remember { mutableStateOf(false) }
    // Après fermeture du clavier : 1 = revenir sur le champ, 2 = passer au champ suivant
    var after by remember { mutableIntStateOf(0) }
    val self = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(after) {
        if (after == 0) return@LaunchedEffect
        delay(60)
        runCatching { self.requestFocus() }
        if (after == 2) focusManager.moveFocus(FocusDirection.Down)
        after = 0
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Flex.TexteDiscret, fontSize = 11.sp)
        Box {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = { editing = true },
                modifier = modifier.focusRequester(self).weight(1f).height(38.dp),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color(0x26FFFFFF), contentColor = Color.White,
                    focusedContainerColor = Color(0x33FFFFFF), focusedContentColor = Color.White,
                ),
                border = ClickableSurfaceDefaults.border(
                    focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, Color.White)),
                ),
            ) {
                Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (hidden && !voir) "•".repeat(value.length) else value, fontSize = 14.sp, maxLines = 1)
                        if (editing) Caret()
                    }
                }
            }
            trailing?.invoke()
        }
        if (editing) KeyboardPopup(
            value = value,
            onChange = onChange,
            hidden = hidden,
            mode = if (type == KeyboardType.Number || type == KeyboardType.NumberPassword) KeyboardMode.Chiffres else KeyboardMode.Texte,
            doneLabel = if (onDone != null) "Valider" else "Suivant",
            onDismiss = { editing = false; after = 1 },
            voir = voir,
            onVoir = { voir = !voir },
            onValidate = {
                editing = false
                if (onDone != null) { after = 1; onDone() } else after = 2
            },
        )
        }
    }
}

/**
 * Clavier intégré qui sort à droite du champ choisi, avec une pointe vers ce champ ; le texte s'écrit
 * directement dans le champ. Retour le referme.
 */
@Composable
private fun KeyboardPopup(
    value: String,
    onChange: (String) -> Unit,
    hidden: Boolean,
    mode: KeyboardMode,
    doneLabel: String,
    voir: Boolean,
    onVoir: () -> Unit,
    onDismiss: () -> Unit,
    onValidate: () -> Unit,
) {
    val firstKey = remember { FocusRequester() }
    val density = LocalDensity.current
    // Hauteur de la pointe dans le panneau : au milieu du champ, même quand le panneau est recalé dans l'écran
    var pointe by remember { mutableStateOf(0) }
    val position = remember(density) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val marge = with(density) { 16.dp.roundToPx() }
                val x = anchorBounds.right + marge
                val milieu = anchorBounds.top + anchorBounds.height / 2
                val y = (milieu - popupContentSize.height / 2).coerceIn(marge, (windowSize.height - popupContentSize.height - marge).coerceAtLeast(marge))
                pointe = milieu - y
                return IntOffset(x, y)
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { firstKey.requestFocus() } }
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Box {
            Column(
                Modifier
                    .padding(start = 6.dp)
                    .width(280.dp)
                    .background(Flex.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(14.dp))
                    .padding(10.dp),
            ) {
                TvKeyboard(
                    onText = { onChange(value + it) },
                    onBackspace = { onChange(value.dropLast(1)) },
                    onClear = { onChange("") },
                    mode = mode,
                    onDone = onValidate,
                    doneLabel = doneLabel,
                    firstKey = firstKey,
                    compact = true,
                    extra = if (hidden) (if (voir) "Masquer" else "Afficher") to onVoir else null,
                )
            }
            // Pointe vers le champ
            Box(
                Modifier
                    .offset { IntOffset(with(density) { 1.dp.roundToPx() }, pointe - with(density) { 6.dp.roundToPx() }) }
                    .size(12.dp)
                    .graphicsLayer { rotationZ = 45f }
                    .background(Flex.Surface),
            )
        }
    }
}

/** Petit lien texte focusable (« Options avancées »). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SmallLink(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, contentColor = Flex.TexteDiscret,
            focusedContainerColor = Color(0x26FFFFFF), focusedContentColor = Color.White,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        Text(text, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
    }
}

/** Options avancées : se connecter à un autre serveur Jellyfin que celui de benplex. */
@Composable
private fun ServerPanel(isDefault: Boolean, onChanged: () -> Unit, onBack: () -> Unit) {
    val api = Flexin.api
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf(if (isDefault) "" else api.session.server) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    fun test() {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val (url, _) = api.probe(input)
                api.session.useServer(url)
                onChanged()
            } catch (e: Exception) {
                error = e.message ?: "Serveur injoignable"
            }
            busy = false
        }
    }

    Text("Options avancées", color = Color.White, fontSize = 18.sp)
    Text(
        "Pour te connecter à un autre serveur Jellyfin que celui de benplex.",
        color = Flex.TexteDoux, fontSize = 12.sp,
    )
    Field("Adresse du serveur", input, { input = it }, KeyboardType.Uri, Modifier.focusRequester(first), onDone = ::test)
    Text("Par exemple : jellyfin.mondomaine.fr ou 192.168.1.20:8096", color = Flex.TexteDiscret, fontSize = 10.sp)
    error?.let { Text(it, color = Color(0xFFFF9A9A), fontSize = 12.sp) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton(if (busy) "Vérification…" else "Utiliser ce serveur", Icons.Filled.Check, ::test, primary = true)
        if (!isDefault) {
            PillButton("Serveur benplex", Icons.Filled.Replay, {
                api.session.useServer(fr.benplex.flexin.BuildConfig.DEFAULT_SERVER)
                onChanged()
            })
        }
        PillButton("Retour", Icons.AutoMirrored.Filled.ArrowBack, onBack)
    }
}
