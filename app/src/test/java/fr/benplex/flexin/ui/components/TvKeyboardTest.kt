package fr.benplex.flexin.ui.components

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.onRoot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TvKeyboardTest {
    @get:Rule val rule = createComposeRule()

    private fun clavier(): FocusRequester {
        val premiere = FocusRequester()
        rule.setContent { TvKeyboard({}, {}, {}, onDone = {}, firstKey = premiere) }
        rule.runOnIdle { premiere.requestFocus() }
        rule.waitForIdle()
        return premiere
    }

    private fun touche(k: Key) { rule.onRoot().performKeyInput { pressKey(k) }; rule.waitForIdle() }

    @Test fun gaucheDroiteBouclent() {
        clavier()
        rule.onNodeWithText("1").assertIsFocused()
        touche(Key.DirectionLeft); rule.onNodeWithText("0").assertIsFocused()
        touche(Key.DirectionRight); rule.onNodeWithText("1").assertIsFocused()
        touche(Key.DirectionDown); touche(Key.DirectionDown)   // 1 → a → q
        rule.onNodeWithText("q").assertIsFocused()
        touche(Key.DirectionLeft); rule.onNodeWithText("m").assertIsFocused()
        touche(Key.DirectionRight); rule.onNodeWithText("q").assertIsFocused()
    }

    @Test fun hautBasBouclent() {
        clavier()
        // ↑ depuis la première rangée : rangée du bas
        touche(Key.DirectionUp); rule.onNodeWithText("&?#").assertIsFocused()
        // ↓ depuis la rangée du bas : rangée du haut
        touche(Key.DirectionDown); rule.onNodeWithText("1").assertIsFocused()
        // Valider ↓ → dernière touche du haut
        touche(Key.DirectionUp)
        repeat(3) { touche(Key.DirectionRight) }
        rule.onNodeWithText("Valider").assertIsFocused()
        touche(Key.DirectionDown); rule.onNodeWithText("0").assertIsFocused()
        // Espace
        touche(Key.DirectionUp); touche(Key.DirectionLeft); touche(Key.DirectionLeft); touche(Key.DirectionLeft)
        touche(Key.DirectionRight)
        rule.onNodeWithText("Espace").assertIsFocused()
    }
}
