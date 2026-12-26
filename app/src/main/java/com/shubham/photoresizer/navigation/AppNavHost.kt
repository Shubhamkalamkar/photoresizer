package com.shubham.photoresizer.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.shubham.photoresizer.BuildConfig
import com.shubham.photoresizer.core.common.model.AppLanguage
import com.shubham.photoresizer.core.common.model.ToolId
import com.shubham.photoresizer.feature.compress.CompressScreen
import com.shubham.photoresizer.feature.compress.CompressViewModel
import com.shubham.photoresizer.feature.convert.ConvertScreen
import com.shubham.photoresizer.feature.convert.ConvertViewModel
import com.shubham.photoresizer.feature.edit.EditScreen
import com.shubham.photoresizer.feature.edit.EditViewModel
import com.shubham.photoresizer.feature.history.HistoryScreen
import com.shubham.photoresizer.feature.history.HistoryViewModel
import com.shubham.photoresizer.feature.home.HomeScreen
import com.shubham.photoresizer.feature.home.HomeViewModel
import com.shubham.photoresizer.feature.home.OnboardingScreen
import com.shubham.photoresizer.feature.presets.PresetsScreen
import com.shubham.photoresizer.feature.presets.PresetsViewModel
import com.shubham.photoresizer.feature.resize.ResizeScreen
import com.shubham.photoresizer.feature.resize.ResizeViewModel
import com.shubham.photoresizer.feature.settings.SettingsScreen
import com.shubham.photoresizer.feature.settings.SettingsViewModel
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Serializable
data object OnboardingRoute

@Serializable
data object HomeRoute

@Serializable
data object CompressRoute

@Serializable
data object ResizeRoute

@Serializable
data object ConvertRoute

@Serializable
data object EditRoute

@Serializable
data object PresetsRoute

@Serializable
data object HistoryRoute

@Serializable
data object SettingsRoute

@Composable
fun PhotoUtilityNavHost(
    startOnOnboarding: Boolean,
    onApplyLocale: (AppLanguage) -> Unit,
) {
    val navController = rememberNavController()
    val startDestination: Any = if (startOnOnboarding) OnboardingRoute else HomeRoute

    NavHost(
        navController = navController,
        startDestination = startDestination,
    ) {
        composable<OnboardingRoute> {
            val viewModel: HomeViewModel = koinViewModel()
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            OnboardingScreen(
                selectedLanguage = state.selectedLanguage,
                onSelectLanguage = { lang ->
                    viewModel.selectLanguage(lang, onApplyLocale)
                },
                onContinue = {
                    viewModel.completeOnboarding()
                    navController.navigate(HomeRoute) {
                        popUpTo<OnboardingRoute> { inclusive = true }
                    }
                },
            )
        }

        composable<HomeRoute> {
            val viewModel: HomeViewModel = koinViewModel()
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            HomeScreen(
                uiState = state,
                onToolClick = { toolId ->
                    when (toolId) {
                        ToolId.COMPRESS -> navController.navigate(CompressRoute)
                        ToolId.RESIZE -> navController.navigate(ResizeRoute)
                        ToolId.CONVERT -> navController.navigate(ConvertRoute)
                        ToolId.EDIT -> navController.navigate(EditRoute)
                        ToolId.PRESETS -> navController.navigate(PresetsRoute)
                        ToolId.HISTORY -> navController.navigate(HistoryRoute)
                        ToolId.SETTINGS -> navController.navigate(SettingsRoute)
                        else -> Unit
                    }
                },
                onDismissNotice = viewModel::dismissInterruptedNotice,
            )
        }

        composable<CompressRoute> {
            val viewModel: CompressViewModel = koinViewModel()
            CompressScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<ResizeRoute> {
            val viewModel: ResizeViewModel = koinViewModel()
            ResizeScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<ConvertRoute> {
            val viewModel: ConvertViewModel = koinViewModel()
            ConvertScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<EditRoute> {
            val viewModel: EditViewModel = koinViewModel()
            EditScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<PresetsRoute> {
            val viewModel: PresetsViewModel = koinViewModel()
            PresetsScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
                onOpenCompress = { navController.navigate(CompressRoute) },
                onOpenResize = { navController.navigate(ResizeRoute) },
            )
        }

        composable<HistoryRoute> {
            val viewModel: HistoryViewModel = koinViewModel()
            HistoryScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
            )
        }

        composable<SettingsRoute> {
            val viewModel: SettingsViewModel = koinViewModel()
            SettingsScreen(
                viewModel = viewModel,
                appVersionName = BuildConfig.VERSION_NAME,
                onApplyLocale = onApplyLocale,
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }
}
