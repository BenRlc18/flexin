package fr.benplex.flexin.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import fr.benplex.flexin.BuildConfig
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.ui.components.FlexinLogo
import fr.benplex.flexin.ui.components.PillButton
import fr.benplex.flexin.ui.login.EyeButton
import fr.benplex.flexin.ui.login.Field
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.launch

/** Compte : qui est connecté, sur quel serveur, et changement du mot de passe. */
@Composable
fun AccountScreen() {
    val api = Flexin.api
    val session = api.session
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // texte, succès
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    fun submit() {
        if (busy) return
        message = when {
            current.isEmpty() -> "Entre ton mot de passe actuel." to false
            new.length < 6 -> "Le nouveau mot de passe doit faire au moins 6 caractères." to false
            new != confirm -> "Les deux nouveaux mots de passe ne sont pas identiques." to false
            else -> null
        }
        if (message != null) return
        busy = true
        scope.launch {
            message = try {
                api.changePassword(current, new)
                current = ""; new = ""; confirm = ""
                "Mot de passe changé." to true
            } catch (e: Exception) {
                (e.message ?: "Changement impossible") to false
            }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize().background(Flex.Fond)) {
        Column(Modifier.padding(horizontal = 96.dp, vertical = 40.dp).width(380.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlexinLogo(height = 22.dp)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(48.dp).background(Flex.Accent, CircleShape), contentAlignment = Alignment.Center) {
                    Text((session.userName ?: "?").take(1).uppercase(), color = Flex.Fond, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
                Column {
                    Text(session.userName ?: "", color = Flex.Texte, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("Serveur : ${session.server.substringAfter("://")}", color = Flex.TexteDiscret, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("Changer de mot de passe", color = Flex.TexteDiscret, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Field(
                "Mot de passe actuel", current, { current = it }, KeyboardType.Password, Modifier.focusRequester(first),
                hidden = !show, trailing = { EyeButton(visible = show) { show = !show } },
            )
            Field("Nouveau mot de passe", new, { new = it }, KeyboardType.Password, hidden = !show)
            Field("Confirme le nouveau mot de passe", confirm, { confirm = it }, KeyboardType.Password, hidden = !show, onDone = ::submit)
            message?.let { (text, ok) -> Text(text, color = if (ok) Color(0xFF6FE3B4) else Color(0xFFFF9A9A), fontSize = 12.sp) }
            PillButton(if (busy) "Enregistrement…" else "Changer le mot de passe", Icons.Filled.Check, ::submit, primary = true)
            Spacer(Modifier.height(6.dp))
            Text("Flexin ${BuildConfig.VERSION_NAME}", color = Flex.Separateur, fontSize = 10.sp)
        }
    }
}
