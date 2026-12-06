package com.linguagloss.anywhere

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.linguagloss.anywhere.ui.HomeScreen
import com.linguagloss.anywhere.ui.LinguaGlossTheme
import com.linguagloss.anywhere.ui.MainViewModel
import com.linguagloss.anywhere.ui.OnboardingScreen
import com.linguagloss.anywhere.ui.PrivacyScreen

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { LinguaGlossTheme { Root(vm) } }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshModels()
    }
}

@Composable
private fun Root(vm: MainViewModel) {
    val settings by vm.settings.collectAsState()
    var showPrivacy by rememberSaveable { mutableStateOf(false) }
    val s = settings
    if (s == null) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }
    when {
        !s.onboardingDone -> OnboardingScreen(s, vm)
        showPrivacy -> PrivacyScreen(vm) { showPrivacy = false }
        else -> HomeScreen(s, vm) { showPrivacy = true }
    }
}
