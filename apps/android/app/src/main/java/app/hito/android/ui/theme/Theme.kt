package app.hito.android.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import app.hito.android.R

object HitoColors {
    val Ground: Color = Color(0xFF111110)
    val Field: Color = Color(0xFF1B1B19)
    val Line: Color = Color(0xFF3A3A36)
    val Text: Color = Color(0xFFF2F1ED)
    val Soft: Color = Color(0xFFCFCEC8)
    val Quiet: Color = Color(0xFFA3A29C)
    val Accent: Color = Color(0xFF6F86FF)
    val Focus: Color = Color(0xFF8FA2FF)
    val OnAccent: Color = Color(0xFF0C0C0B)
    val Alert: Color = Color(0xFFFF9F8A)
    val Tile: Color = Color(0xFF2A2A28)
    val CoverMark: Color = Color(0xFF8F8E88)
    val Warning: Color = Color(0xFFE5B567)
    val Raised: Color = Color(0xFF262624)
    val Header: Color = Color(0xFF242422)
    val Chosen: Color = Color(0xFF1F1F1D)
    val Menu: Color = Color(0xFF2E2E2B)
    val Bar: Color = Color(0xFF0C0C0B)
    val BarLine: Color = Color(0xFF2A2A27)
    val Stage: Color = Color(0xFF161615)
    val Selected: Color = Color(0xFF1C2140)
    val SelectedAction: Color = Color(0xFFCFD6FF)
    val Danger: Color = Color(0xFFF6B8A8)
    val Liked: Color = Color(0xFFF0B49A)
    val Rest: Color = Color(0xFF4A4A46)
    val Missing: Color = Color(0xFF8A8984)
    val MissingRing: Color = Color(0xFF6B6A65)
    val Avatar: Color = Color(0xFF1F4A43)
}

val FigtreeFontFamily: FontFamily = FontFamily(
    Font(R.font.figtree_regular, FontWeight.Normal),
    Font(R.font.figtree_medium, FontWeight.Medium),
    Font(R.font.figtree_semibold, FontWeight.SemiBold),
    Font(R.font.figtree_bold, FontWeight.Bold),
    Font(R.font.figtree_extrabold, FontWeight.ExtraBold)
)

object HitoTypography {
    val titleTracking: TextUnit = (-0.28).sp

    val body: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp
    )
    val bodyStrong: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp
    )
    val bodyBold: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp
    )
    val bodyMedium: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp
    )
    val small: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp
    )
    val smallMedium: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp
    )
    val smallStrong: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp
    )
    val smallBold: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp
    )
    val title: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 28.sp,
        letterSpacing = titleTracking
    )
    val display: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 34.sp
    )
    val avatarLetter: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp
    )
    val badgeLetter: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp
    )
    val pin: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp
    )
    val pageTitle: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 22.sp
    )
    val section: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp
    )
    val playing: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp
    )
    val label: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp
    )
    val caption: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp
    )
    val tab: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp
    )
    val tabCurrent: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp
    )
    val heading: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp
    )
    val genreName: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 17.sp
    )
    val result: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp
    )
    val lyric: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp
    )
    val lyricCurrent: TextStyle = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp
    )
}

fun TextStyle.tnum(): TextStyle = copy(fontFeatureSettings = "tnum")

private val HitoColorScheme = darkColorScheme(
    primary = HitoColors.Accent,
    onPrimary = HitoColors.OnAccent,
    secondary = HitoColors.Focus,
    onSecondary = HitoColors.OnAccent,
    background = HitoColors.Ground,
    onBackground = HitoColors.Text,
    surface = HitoColors.Ground,
    onSurface = HitoColors.Text,
    surfaceVariant = HitoColors.Tile,
    onSurfaceVariant = HitoColors.Soft,
    outline = HitoColors.Line,
    error = HitoColors.Alert,
    onError = HitoColors.OnAccent
)

private val HitoMaterialTypography = Typography(
    displayLarge = HitoTypography.display,
    headlineLarge = HitoTypography.title,
    headlineMedium = HitoTypography.pageTitle,
    headlineSmall = HitoTypography.section,
    titleLarge = HitoTypography.playing,
    titleMedium = HitoTypography.heading,
    titleSmall = HitoTypography.genreName,
    bodyLarge = HitoTypography.body,
    bodyMedium = HitoTypography.small,
    bodySmall = HitoTypography.caption,
    labelLarge = HitoTypography.bodyStrong,
    labelMedium = HitoTypography.label,
    labelSmall = HitoTypography.tab
)

@Composable
fun HitoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = HitoColorScheme,
        typography = HitoMaterialTypography
    ) {
        CompositionLocalProvider(
            LocalContentColor provides HitoColors.Text,
            LocalTextStyle provides HitoTypography.body
        ) {
            content()
        }
    }
}
