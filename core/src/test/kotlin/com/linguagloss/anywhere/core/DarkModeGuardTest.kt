package com.linguagloss.anywhere.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Guardas del modo oscuro de la interfaz Compose (pantallas de :app/ui). Evitan reintroducir
 * el fallo original: texto negro sobre fondo oscuro por falta de Surface / colores fijos.
 */
class DarkModeGuardTest {
    private val root = File(System.getProperty("project.root") ?: "..")
    private val ui = File(root, "app/src/main/java/com/linguagloss/anywhere/ui")
    private val screens = listOf("HomeScreen.kt", "OnboardingScreen.kt", "PrivacyScreen.kt", "Components.kt", "MainViewModel.kt")

    private fun src(name: String) = File(ui, name).readText()

    @Test fun themeRootIsASurfaceWithOnBackgroundContent() {
        val theme = src("Theme.kt")
        assertTrue(theme.contains("Surface("), "la raíz del tema debe ser una Surface")
        assertTrue(theme.contains("contentColor = MaterialTheme.colorScheme.onBackground"))
        assertTrue(theme.contains("darkColorScheme(") && theme.contains("lightColorScheme("))
        assertTrue(theme.contains("isSystemInDarkTheme()"))
    }

    @Test fun uiNeverHardCodesColors() {
        val forbidden = Regex("""Color\.(Black|White|Unspecified)|Color\(0x|Color\.Black|\.copy\(alpha""")
        for (name in screens) {
            val allowed = if (name == "Components.kt") 1 else 0   // solo el texto deshabilitado del selector usa alpha
            val hits = forbidden.findAll(src(name)).count()
            assertTrue(hits <= allowed, "$name usa colores fijos o alpha sobre contenedores ($hits)")
        }
    }

    @Test fun cardsDeclareContainerAndContentColors() {
        val c = src("Components.kt")
        assertTrue(c.contains("containerColor = MaterialTheme.colorScheme.surfaceContainerHigh"))
        assertTrue(c.contains("contentColor = MaterialTheme.colorScheme.onSurface"))
        assertFalse(c.contains("surfaceVariant.copy"), "un container con alpha pierde su color de contenido")
    }

    @Test fun screensUseSemanticBackgrounds() {
        for (name in listOf("HomeScreen.kt", "OnboardingScreen.kt", "PrivacyScreen.kt")) {
            val t = src(name)
            if (t.contains(".background(")) assertTrue(t.contains("MaterialTheme.colorScheme.background"), "$name pinta un fondo no semántico")
        }
    }
}
