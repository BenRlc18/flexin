package fr.benplex.flexin.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme

object Flex {
    val Fond = Color(0xFF070B14)
    val Surface = Color(0xFF141B2B)
    val Texte = Color(0xFFE8EDF7)
    val TexteDoux = Color(0xFFC3CBDB)
    val TexteDiscret = Color(0xFF9AA6BD)
    val Separateur = Color(0xFF5D6A84)
    val Accent = Color(0xFF7CC4FF)
    val Etoile = Color(0xFFF5C518)
    val Verre = Color(0x29FFFFFF)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FlexinTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Flex.Accent,
            background = Flex.Fond,
            surface = Flex.Surface,
            onSurface = Flex.Texte,
            onBackground = Flex.Texte,
        ),
        typography = Typography(
            displaySmall = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold),
            headlineSmall = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            titleMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            bodyLarge = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
            bodyMedium = TextStyle(fontSize = 10.sp),
            labelLarge = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
        ),
        content = content,
    )
}
