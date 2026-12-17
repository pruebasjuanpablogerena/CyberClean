package com.cybercleaner.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.cybercleaner.app.ui.assistant.AssistantScreen
import com.cybercleaner.app.ui.converter.ConverterScreen
import com.cybercleaner.app.ui.dashboard.DashboardScreen
import com.cybercleaner.app.ui.deepclean.DeepCleanScreen
import com.cybercleaner.app.ui.media.MediaDocumentPreviewScreen
import com.cybercleaner.app.ui.photos.SmartPhotoCleanerScreen
import com.cybercleaner.app.ui.permissions.PermissionsScreen
import com.cybercleaner.app.ui.ram.RamBoosterScreen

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
    NavHost(navController = nav, startDestination = Routes.DASHBOARD) {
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
