package fr.benplex.flexin.ui.login

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Replay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import fr.benplex.flexin.BuildConfig
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.data.QuickConnectCode
import fr.benplex.flexin.ui.components.PillButton
import fr.benplex.flexin.ui.theme.Flex
import kotlinx.coroutines.delay

/** Dessine un QR code (noir sur blanc, avec la marge de silence) à partir d'un texte. */
@Composable
fun QrCode(contenu: String, taille: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val matrice = remember(contenu) {
        runCatching {
            QRCodeWriter().encode(contenu, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
        }.getOrNull()
    }
    Canvas(modifier.size(taille).background(Color.White, RoundedCornerShape(10.dp)).padding(10.dp)) {
        val m = matrice ?: return@Canvas
        val pas = size.width / m.width
        for (x in 0 until m.width) for (y in 0 until m.height) {
            if (m[x, y]) drawRect(Color.Black, Offset(x * pas, y * pas), Size(pas + 0.6f, pas + 0.6f))
        }
    }
}

/**
 * Connexion par code (Quick Connect de Jellyfin) : la TV affiche un code et un QR code, on l'autorise depuis le site
 * (ou Jellyfin) sur un téléphone connecté. Aucun mot de passe à taper à la télécommande.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun QrLoginPanel(onLoggedIn: () -> Unit, onBack: () -> Unit) {
    val api = Flexin.api
    var essai by remember { mutableIntStateOf(0) }
    var code by remember { mutableStateOf<QuickConnectCode?>(null) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var expire by remember { mutableStateOf(false) }
    val retour = remember { FocusRequester() }
    val defaut = api.session.isDefaultServer
    // Serveur Flexin : la page du site qui valide le code ; autre serveur : la page Quick Connect de Jellyfin
    val adresse = if (defaut) BuildConfig.REGISTER_URL.substringBefore("/api") else api.session.server + "/web"

    LaunchedEffect(essai) {
        code = null; erreur = null; expire = false
        val c = runCatching { api.quickConnectDemarrer() }.getOrElse { erreur = it.message; return@LaunchedEffect }
        code = c
        // Attente de l'autorisation : un essai toutes les 3 s, 9 minutes au plus (le code expire ensuite)
        repeat(180) {
            delay(3_000)
            if (runCatching { api.quickConnectAutorise(c.secret) }.getOrDefault(false)) {
                runCatching { api.loginQuickConnect(c.secret) }
                    .onSuccess { api.session.rememberMe = true; onLoggedIn(); return@LaunchedEffect }
                    .onFailure { erreur = it.message; return@LaunchedEffect }
            }
        }
        expire = true
    }
    LaunchedEffect(Unit) { delay(150); runCatching { retour.requestFocus() } }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Connexion par code", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        val c = code
        if (c != null && !expire) {
            val lien = if (defaut) "$adresse/#/lien?code=${c.code}" else "$adresse/#/quickconnect"
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                QrCode(lien, 128.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Code", color = Flex.TexteDiscret, fontSize = 10.sp)
                    Text(c.code.chunked(3).joinToString(" "), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                }
            }
            Text(
                if (defaut) "Scanne le QR code avec ton téléphone, ou va sur ${adresse.substringAfter("://")} (menu du profil, « Connecter une TV ») et entre le code."
                else "Sur un appareil déjà connecté à Jellyfin : menu, Quick Connect, puis entre le code.",
                color = Flex.TexteDoux, fontSize = 11.sp, modifier = Modifier.fillMaxWidth(),
            )
            Text("En attente de validation…", color = Flex.Accent, fontSize = 11.sp)
        } else if (expire) {
            Text("Ce code a expiré.", color = Flex.TexteDoux, fontSize = 12.sp)
        } else if (erreur == null) {
            Text("Création du code…", color = Flex.TexteDoux, fontSize = 12.sp)
        }
        erreur?.let { Text(it, color = Color(0xFFFF9A9A), fontSize = 12.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Retour", Icons.AutoMirrored.Filled.ArrowBack, onBack, Modifier.focusRequester(retour))
            if (expire || erreur != null) PillButton("Nouveau code", Icons.Filled.Replay, { essai++ }, primary = true)
        }
    }
}
