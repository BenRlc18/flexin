package fr.benplex.flexin.ui.login

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.ui.theme.FlexinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Garde-fou : le QR code se dessine et le panneau « connexion par code » s'affiche sans plantage (même sans réseau). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QrLoginTest {
    @get:Rule val rule = createComposeRule()

    @Test fun qrEtPanneau() {
        Flexin.init(ApplicationProvider.getApplicationContext())
        rule.setContent { FlexinTheme { Column { QrCode("https://flexin.example.com/#/lien?code=123456", 128.dp); QrLoginPanel(onLoggedIn = {}, onBack = {}) } } }
        rule.waitForIdle()
        rule.onNodeWithText("Connexion par code").assertExists()
    }
}
