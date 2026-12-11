package fr.benplex.flexin.ui.profile

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import fr.benplex.flexin.Flexin
import fr.benplex.flexin.ui.theme.FlexinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Garde-fou : la page Paramètres s'affiche et on peut passer d'une rubrique à l'autre sans plantage. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfileScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun parcourirLesRubriques() {
        Flexin.init(ApplicationProvider.getApplicationContext())
        rule.setContent { FlexinTheme { ProfileScreen(onLogout = {}, onBack = {}) } }
        rule.waitForIdle()
        rule.onNodeWithText("Langue audio").assertExists()
        repeat(2) { rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }; rule.waitForIdle() }
        check(rule.onAllNodesWithText("Cet appareil").fetchSemanticsNodes().size == 2)
    }
}
