package fr.benplex.flexin.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.Registration
import fr.benplex.flexin.ui.components.FlexinLogo
import fr.benplex.flexin.ui.components.PillButton
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.launch

/** Création de compte avec un code d'invitation, puis connexion automatique. */
@Composable
fun RegisterScreen(onLoggedIn: () -> Unit, onBack: () -> Unit) {
    val api = Flexin.api
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    fun submit() {
        if (busy) return
        error = when {
            code.isBlank() -> "Entre le code d’invitation qu’on t’a donné."
            user.trim().length < 3 -> "Choisis un nom d’utilisateur d’au moins 3 caractères."
            password.length < 6 -> "Le mot de passe doit faire au moins 6 caractères."
            password != confirm -> "Les deux mots de passe ne sont pas identiques."
            else -> null
        }
        if (error != null) return
        busy = true
        scope.launch {
            try {
                Registration.register(code, user.trim(), password)
                api.login(api.session.server, user.trim(), password)
                onLoggedIn()
            } catch (e: Exception) {
                error = e.message ?: "Création du compte impossible"
            }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize().background(Flex.Fond)) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(listOf(Color(0x337CC4FF), Color.Transparent), radius = 1400f)
            )
        )
        Column(
            Modifier.align(Alignment.CenterStart).padding(start = 64.dp).width(330.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FlexinLogo(height = 40.dp)
            Text("Créer un compte", color = Color.White, fontSize = 18.sp)
            Text("Il te faut un code d’invitation, demande-le à un administrateur.", color = Flex.TexteDoux, fontSize = 12.sp)
            Field("Code d’invitation", code, { code = it.uppercase() }, KeyboardType.Ascii, Modifier.focusRequester(first))
            Field("Nom d’utilisateur", user, { user = it }, KeyboardType.Text)
            Field(
                "Mot de passe", password, { password = it }, KeyboardType.Password,
                hidden = !showPassword,
                trailing = { EyeButton(visible = showPassword) { showPassword = !showPassword } },
            )
            Field("Confirme le mot de passe", confirm, { confirm = it }, KeyboardType.Password, hidden = !showPassword, onDone = ::submit)
            error?.let { Text(it, color = Color(0xFFFF9A9A), fontSize = 12.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(if (busy) "Création…" else "Créer mon compte", Icons.Filled.PersonAdd, ::submit, primary = true)
                PillButton("Retour", Icons.AutoMirrored.Filled.ArrowBack, onBack)
            }
        }
    }
}
