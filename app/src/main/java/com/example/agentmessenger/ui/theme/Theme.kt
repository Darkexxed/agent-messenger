package com.example.agentmessenger.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColors = darkColorScheme(
    primary = Color(0xFFBDDFF7), onPrimary = Color(0xFF173247),
    secondary = Color(0xFFB7CADB), tertiary = Color(0xFFC7CCE9),
    background = Color(0xFF101820), surface = Color(0xFF19242F),
    surfaceVariant = Color(0xFF243341), onSurface = Color(0xFFF0F5FA),
    onSurfaceVariant = Color(0xFFADBDCC), outline = Color(0xFF43596B),
    secondaryContainer = Color(0xFF2B465C), onSecondaryContainer = Color(0xFFE6F2FF),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF422127), onErrorContainer = Color(0xFFFFDAD6)
)
private val LightColors = lightColorScheme(
    primary = Color(0xFF365F7C), onPrimary = Color.White,
    primaryContainer = Color(0xFFD0E8FA), onPrimaryContainer = Color(0xFF173247),
    secondary = Color(0xFF4D6578), tertiary = Color(0xFF5A6383),
    background = Color(0xFFF4F8FC), surface = Color.White,
    surfaceVariant = Color(0xFFE7EFF6), onSurface = Color(0xFF182C3D),
    onSurfaceVariant = Color(0xFF52687B), outline = Color(0xFFB3C4D3),
    secondaryContainer = Color(0xFFD0E8FA), onSecondaryContainer = Color(0xFF173247),
    error = Color(0xFFA82A37), errorContainer = Color(0xFFFFE4E6), onErrorContainer = Color(0xFF681520)
)
val LocalPaleAccent = staticCompositionLocalOf { Color(0xFFBDDFF7) }

fun appearancePreferences(context: Context): SharedPreferences =
    context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

@Composable
fun AgentMessengerTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { appearancePreferences(context) }
    var dark by remember { mutableStateOf(preferences.getBoolean("dark_mode", true)) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "dark_mode") dark = preferences.getBoolean("dark_mode", true)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    CompositionLocalProvider(LocalPaleAccent provides if (dark) Color(0xFFBDDFF7) else Color(0xFFD0E8FA)) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = Typography, content = content)
    }
}
