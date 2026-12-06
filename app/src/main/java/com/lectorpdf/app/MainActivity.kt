package com.lectorpdf.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalContext
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Lang.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext) // solo guarda el contexto; barato
        AppPrefs.theme = loadTheme()
        val incoming = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data
        setContent { AppTheme { App(incoming) } }
    }
}

val BrandRed = Color(0xFFE0202B) // contraste 4.8:1 con blanco (AA)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = when (AppPrefs.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    // Iconos de la barra de estado siempre claros (la barra superior es roja); los de navegación según el tema.
    val activity = LocalContext.current as? ComponentActivity
    LaunchedEffect(dark) {
        val clear = android.graphics.Color.TRANSPARENT
        activity?.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(clear),
            navigationBarStyle = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear),
        )
    }
    val scheme = if (dark) {
        // Gris grafito (#212121) en vez de negro puro: menos contraste duro, más legible.
        darkColorScheme(
            primary = Color(0xFFFF8A80), onPrimary = Color.Black,
            primaryContainer = Color(0xFF93000A), onPrimaryContainer = Color(0xFFFFDAD6),
            secondaryContainer = Color(0xFF5C1A17), onSecondaryContainer = Color(0xFFFFDAD6),
            background = Color(0xFF212121), surface = Color(0xFF212121),
            onBackground = Color(0xFFEDEDED), onSurface = Color(0xFFEDEDED),
            onSurfaceVariant = Color(0xFF8A8A8A), // fecha/tamaño: 5:1 sobre #212121 (AA)
            surfaceVariant = Color(0xFF333333), outlineVariant = Color(0xFF2C2C2C), // separadores de la lista
            surfaceContainer = Color(0xFF2E2E2E), surfaceContainerLow = Color(0xFF262626),
            surfaceContainerHigh = Color(0xFF303030), surfaceContainerHighest = Color(0xFF383838),
        )
    } else {
        // Sin esto Material usa su morado por defecto en los FAB y en la pestaña activa.
        lightColorScheme(
            primary = BrandRed, onPrimary = Color.White,
            primaryContainer = Color(0xFFFFDAD6), onPrimaryContainer = Color(0xFF410002),
            secondaryContainer = Color(0xFFFFDAD6), onSecondaryContainer = Color(0xFF410002),
            background = Color.White, surface = Color.White,
            surfaceContainer = Color(0xFFF8F1F0), surfaceContainerLow = Color(0xFFFBF7F6),
            surfaceVariant = Color(0xFFF1E4E2),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun redBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = BrandRed, titleContentColor = Color.White,
    navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
)

@Composable
fun App(incoming: Uri?) {
    // ponytail: sin navigation-compose; dos pantallas caben en un if.
    var openUri by rememberSaveable { mutableStateOf(incoming) }
    val holder = rememberSaveableStateHolder() // la pestaña y la búsqueda sobreviven al abrir un PDF
    // Como el cambio de pantalla de Android: el lector entra desde la derecha con un fundido; al volver, sale igual.
    AnimatedContent(
        targetState = openUri,
        transitionSpec = {
            val ease = tween<IntOffset>(300, easing = FastOutSlowInEasing)
            if (targetState != null) {
                (slideInHorizontally(ease) { it / 4 } + fadeIn(tween(220)) togetherWith fadeOut(tween(300), 0.6f))
                    .apply { targetContentZIndex = 1f }
            } else {
                (fadeIn(tween(300), 0.6f) togetherWith slideOutHorizontally(ease) { it / 4 } + fadeOut(tween(220)))
                    .apply { targetContentZIndex = 0f }
            }
        },
        label = "viewer",
    ) { current ->
        if (current != null) {
            BackHandler { openUri = null }
            // Por la extensión del nombre; si no tiene (algunas apps comparten sin nombre), por el tipo MIME.
            val cr = LocalContext.current.contentResolver
            val type = remember(current) {
                displayName(cr, current)?.let(::docType) ?: docTypeOfMime(cr.getType(current)) ?: DocType.PDF
            }
            if (type == DocType.PDF) ViewerScreen(current, onBack = { openUri = null })
            else DocScreen(current, type, onBack = { openUri = null })
        } else {
            holder.SaveableStateProvider("home") { HomeScreen(onOpen = { openUri = it }) }
        }
    }
}
