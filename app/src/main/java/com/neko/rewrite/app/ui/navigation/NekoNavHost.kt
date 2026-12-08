package com.neko.rewrite.app.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.neko.rewrite.app.NekoApp
import com.neko.rewrite.app.ui.api.ApiConfigScreen
import com.neko.rewrite.app.ui.api.ApiConfigViewModel
import com.neko.rewrite.app.ui.home.HomeScreen
import com.neko.rewrite.app.ui.home.HomeViewModel
import com.neko.rewrite.app.ui.prompt.PromptEditorScreen
import com.neko.rewrite.app.ui.prompt.PromptEditorViewModel
import com.neko.rewrite.app.ui.settings.SettingsHomeScreen
import com.neko.rewrite.app.ui.settings.SettingsViewModel
import com.neko.rewrite.app.ui.studio.PersonaStudioScreen
import com.neko.rewrite.app.ui.studio.PersonaStudioViewModel
import com.neko.rewrite.app.ui.studio.StudioHistoryDrawerSheet
import kotlinx.coroutines.launch

enum class HomeTab(
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME(
        title = "首页",
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home
    ),
    STUDIO(
        title = "工坊",
        selectedIcon = Icons.Rounded.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome
    ),
    SETTINGS(
        title = "设置",
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings
    )
}

enum class SubDestination {
    API_CONFIG,
    PROMPT_EDITOR
}

private val SubStackSaver: Saver<List<SubDestination>, String> = Saver(
    save = { stack -> stack.joinToString(",") { it.name } },
    restore = { raw ->
        raw.split(",")
            .filter { it.isNotEmpty() }
            .mapNotNull { name -> runCatching { SubDestination.valueOf(name) }.getOrNull() }
    }
)

@Composable
fun NekoNavHost(
    homeViewModel: HomeViewModel = viewModel(),
    studioViewModel: PersonaStudioViewModel = viewModel(),
    settingsViewModel: SettingsViewModel = viewModel(),
    apiConfigViewModel: ApiConfigViewModel = viewModel(),
    promptEditorViewModel: PromptEditorViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    // Reload repository on ON_RESUME so Quick Settings Tile toggles immediately update StateFlow.
    DisposableEffect(lifecycleOwner, context) {
        val repository = NekoApp.repositoryOf(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                repository.reload()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var currentTab by rememberSaveable { mutableStateOf(HomeTab.HOME) }
    var subStack by rememberSaveable(stateSaver = SubStackSaver) { mutableStateOf(emptyList()) }
    var showStudioSpecGuide by rememberSaveable { mutableStateOf(false) }

    val saveableStateHolder = rememberSaveableStateHolder()
    val settingsSnackbarHostState = remember { SnackbarHostState() }
    val studioUiState by studioViewModel.uiState.collectAsStateWithLifecycle()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val activeSub = subStack.lastOrNull()
    val studioDrawerEnabled = activeSub == null && currentTab == HomeTab.STUDIO

    LaunchedEffect(studioDrawerEnabled) {
        if (!studioDrawerEnabled && drawerState.isOpen) {
            drawerState.close()
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        coroutineScope.launch { drawerState.close() }
    }

    val pushSub: (SubDestination) -> Unit = { dest ->
        if (subStack.lastOrNull() != dest) {
            subStack = subStack + dest
        }
    }

    val popSub: () -> Unit = {
        if (subStack.isNotEmpty()) {
            subStack = subStack.dropLast(1)
        }
    }

    val bottomBar: @Composable () -> Unit = {
        NavigationBar {
            HomeTab.entries.forEach { tab ->
                val selected = currentTab == tab
                NavigationBarItem(
                    selected = selected,
                    onClick = { currentTab = tab },
                    icon = {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = tab.title
                        )
                    },
                    label = { Text(tab.title) }
                )
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = studioDrawerEnabled,
        drawerContent = {
            StudioHistoryDrawerSheet(
                groupedSessions = studioUiState.groupedSessions,
                activeSessionId = studioUiState.activeSessionId,
                onNewChat = {
                    studioViewModel.startNewChat()
                    coroutineScope.launch { drawerState.close() }
                },
                onSelectSession = { sessionId ->
                    studioViewModel.selectSession(sessionId)
                    coroutineScope.launch { drawerState.close() }
                },
                onRenameSession = studioViewModel::renameSession,
                onDeleteSession = studioViewModel::deleteSession,
                onOpenSpecGuide = {
                    coroutineScope.launch { drawerState.close() }
                    showStudioSpecGuide = true
                }
            )
        }
    ) {
        AnimatedContent(
            targetState = activeSub,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                if (targetState != null && initialState == null) {
                    (slideInHorizontally(tween(240)) { it / 3 } + fadeIn(tween(220)))
                        .togetherWith(slideOutHorizontally(tween(240)) { -it / 5 } + fadeOut(tween(180)))
                } else if (targetState == null && initialState != null) {
                    (slideInHorizontally(tween(240)) { -it / 5 } + fadeIn(tween(220)))
                        .togetherWith(slideOutHorizontally(tween(240)) { it / 3 } + fadeOut(tween(180)))
                } else {
                    fadeIn(tween(180)).togetherWith(fadeOut(tween(180)))
                }
            },
            label = "NekoRootNav"
        ) { subRoute ->
            when (subRoute) {
                null -> {
                    saveableStateHolder.SaveableStateProvider(key = currentTab.name) {
                        when (currentTab) {
                            HomeTab.HOME -> HomeScreen(
                                viewModel = homeViewModel,
                                bottomBar = bottomBar,
                                onOpenApiConfig = { pushSub(SubDestination.API_CONFIG) },
                                onOpenPromptEditor = { pushSub(SubDestination.PROMPT_EDITOR) }
                            )

                            HomeTab.STUDIO -> PersonaStudioScreen(
                                viewModel = studioViewModel,
                                uiState = studioUiState,
                                bottomBar = bottomBar,
                                showSpecGuideSheet = showStudioSpecGuide,
                                onDismissSpecGuideSheet = { showStudioSpecGuide = false },
                                onOpenDrawer = {
                                    coroutineScope.launch { drawerState.open() }
                                },
                                onOpenApiConfig = { pushSub(SubDestination.API_CONFIG) },
                                onOpenPromptEditor = { pushSub(SubDestination.PROMPT_EDITOR) }
                            )

                            HomeTab.SETTINGS -> SettingsHomeScreen(
                                viewModel = settingsViewModel,
                                snackbarHostState = settingsSnackbarHostState,
                                bottomBar = bottomBar,
                                onOpenApiConfig = { pushSub(SubDestination.API_CONFIG) },
                                onOpenPromptEditor = { pushSub(SubDestination.PROMPT_EDITOR) }
                            )
                        }
                    }
                }

                SubDestination.API_CONFIG -> ApiConfigScreen(
                    viewModel = apiConfigViewModel,
                    onNavigateBack = popSub
                )

                SubDestination.PROMPT_EDITOR -> PromptEditorScreen(
                    viewModel = promptEditorViewModel,
                    onOpenStudioTab = {
                        subStack = emptyList()
                        currentTab = HomeTab.STUDIO
                    },
                    onNavigateBack = popSub
                )
            }
        }
    }
}
