package com.linguagloss.anywhere.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Guardas de privacidad sobre el código fuente de :app. Fallan si alguien añade
 * logs, analítica, servicios externos o permisos de más.
 */
class PrivacyGuardTest {
    private val root = File(System.getProperty("project.root") ?: "..")
    private val appMain = File(root, "app/src/main")

    private fun sources() = appMain.walkTopDown()
        .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.toList()

    @Test fun appSourcesExist() { assertTrue(sources().isNotEmpty(), "no se encontró ${appMain.absolutePath}") }

    @Test fun noLoggingAnywhere() {
        val forbidden = listOf("android.util.Log", "Log.d(", "Log.i(", "Log.w(", "Log.e(", "Log.v(",
            "println(", "printStackTrace", "Timber", "System.out", "System.err")
        for (f in sources()) {
            val text = f.readText()
            for (token in forbidden) assertFalse(text.contains(token), "${f.name} usa '$token'")
        }
    }

    @Test fun noAnalyticsOrServers() {
        val forbidden = listOf("firebase", "crashlytics", "supabase", "vercel", "sentry", "amplitude",
            "mixpanel", "okhttp", "retrofit")
        val files = sources() + File(root, "app/build.gradle.kts") + File(appMain, "AndroidManifest.xml")
        for (f in files) {
            val text = f.readText().lowercase()
            for (token in forbidden) assertFalse(text.contains(token.lowercase()), "${f.name} menciona '$token'")
        }
    }

    @Test fun onlyGroqProviderOpensNetworkConnections() {
        val users = sources().filter { it.readText().contains(".openConnection(") }
        assertEquals(listOf("GroqTranslationProvider.kt"), users.map { it.name })
        val provider = users.single().readText()
        assertTrue(provider.contains("https://api.groq.com/openai/v1/"))
        assertTrue(provider.contains("instanceFollowRedirects = false"))
    }

    @Test fun manifestPermissionsAreMinimal() {
        val manifest = File(appMain, "AndroidManifest.xml").readText()
        val perms = Regex("""<uses-permission[^>]*android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
        // INTERNET solo para descargar modelos de ML Kit. Nada de SYSTEM_ALERT_WINDOW, contactos, SMS, etc.
        assertEquals(setOf("android.permission.INTERNET"), perms)
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertTrue(manifest.contains("android.permission.BIND_ACCESSIBILITY_SERVICE"))
    }

    @Test fun serviceConfigDoesNotRequestExtraCapabilities() {
        val cfg = File(appMain, "res/xml/accessibility_service_config.xml").readText()
        assertFalse(cfg.contains("canPerformGestures=\"true\""))
        assertFalse(cfg.contains("flagRequestFilterKeyEvents"))
        assertFalse(cfg.contains("typeNotificationStateChanged"))
    }

    /**
     * canTakeScreenshot se usa solo para leer unos píxeles del color de las burbujas.
     * La captura nunca se guarda, se comparte ni se muestra, y solo un archivo puede pedirla.
     */
    @Test fun screenshotIsOnlyUsedToSampleBubbleColors() {
        val users = sources().filter { it.readText().contains("takeScreenshot(") }.map { it.name }
        assertEquals(listOf("BubbleColorSampler.kt"), users)
        val forbidden = listOf(".compress(", "FileOutputStream", "openFileOutput", "MediaStore", "FileProvider",
            "writeBytes(", "writeText(", "ACTION_SEND", "getExternalFilesDir", "cacheDir", "filesDir")
        for (f in sources()) {
            val text = f.readText()
            for (token in forbidden) assertFalse(text.contains(token), "${f.name} usa '$token' (las capturas no deben persistirse)")
        }
        val sampler = sources().first { it.name == "BubbleColorSampler.kt" }.readText()
        assertTrue(sampler.contains("recycle()"), "la captura debe liberarse de inmediato")
    }

    @Test fun serviceNeverPerformsActionsOnOtherApps() {
        val service = sources().filter { it.path.contains("service") }.joinToString("\n") { it.readText() }
        for (token in listOf("performAction(", "ACTION_CLICK", "ACTION_SET_TEXT", "dispatchGesture", "performGlobalAction"))
            assertFalse(service.contains(token), "el servicio usa '$token'")
    }
}
