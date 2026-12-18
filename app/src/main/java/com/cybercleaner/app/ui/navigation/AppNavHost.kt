package com.cybercleaner.app.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.cybercleaner.app.ui.assistant.AssistantScreen
import com.cybercleaner.app.ui.converter.ConverterScreen
import com.cybercleaner.app.ui.dashboard.DashboardScreen
import com.cybercleaner.app.ui.deepclean.DeepCleanScreen
import com.cybercleaner.app.ui.media.MediaDocumentPreviewScreen
import com.cybercleaner.app.ui.permissions.PermissionsScreen
import com.cybercleaner.app.ui.photos.SmartPhotoCleanerScreen
import com.cybercleaner.app.ui.ram.RamBoosterScreen
import com.cybercleaner.app.ui.theme.AnimatedBackdrop

object Routes {
    const val DASHBOARD = "dashboard"
    const val DEEP_CLEAN = "deep_clean"
    const val PHOTOS = "photos"
    const val MEDIA = "media"
    const val RAM = "ram"
    const val CONVERTER = "converter"
    const val ASSISTANT = "assistant"
    const val PERMISSIONS = "permissions"
}

@Composable
fun AppNavHost() {
    val nav = rememberNavController()
    Box {
        AnimatedBackdrop()
        NavHost(
            navController = nav,
            startDestination = Routes.DASHBOARD,
            enterTransition = { fadeIn(tween(320)) + slideInHorizontally(tween(320)) { it / 8 } },
            exitTransition = { fadeOut(tween(200)) },
            popEnterTransition = { fadeIn(tween(320)) },
            popExitTransition = { fadeOut(tween(220)) + slideOutHorizontally(tween(320)) { it / 8 } },
        ) {
            composable(Routes.DASHBOARD) { DashboardScreen(onNavigate = { nav.navigate(it) }) }
            composable(Routes.DEEP_CLEAN) { DeepCleanScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.PHOTOS) { SmartPhotoCleanerScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.MEDIA) { MediaDocumentPreviewScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.RAM) { RamBoosterScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.CONVERTER) { ConverterScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.PERMISSIONS) { PermissionsScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.ASSISTANT) { AssistantScreen(onBack = { nav.popBackStack() }) }
        }
    }
}
