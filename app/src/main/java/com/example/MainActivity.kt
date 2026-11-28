package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.window.core.layout.WindowWidthSizeClass
import com.example.data.local.AppPreferencesState
import com.example.ui.components.BiometricLockScreen
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.StrataRoute
import com.example.ui.navigation.rememberIsZh
import com.example.ui.navigation.tr
import com.example.ui.screens.admin.DockerScreen
import com.example.ui.screens.admin.UsersScreen
import com.example.ui.screens.auth.AuthScreen
import com.example.ui.screens.files.FilesScreen
import com.example.ui.screens.files.TextEditorScreen
import com.example.ui.screens.instances.InstanceDetailScreen
import com.example.ui.screens.instances.InstancesScreen
import com.example.ui.screens.overview.OverviewScreen
import com.example.ui.screens.schedules.SchedulesScreen
import com.example.ui.screens.settings.AboutScreen
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.theme.StrataTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private var pendingDeepLink by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingDeepLink = intent?.data

        val container = (application as StrataApp).container

        setContent {
            val prefs by container.prefsStore.state.collectAsStateWithLifecycle(initialValue = AppPreferencesState())
            val panels by container.panelRepository.panelsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
            val corruptedPanels by container.panelRepository.corruptedPanelsFlow.collectAsStateWithLifecycle(initialValue = emptySet())
            val isZh = rememberIsZh(prefs.appLanguage)

            var isLocked by remember { mutableStateOf(prefs.biometricLockEnabled) }
            var biometricError by remember { mutableStateOf<String?>(null) }
            var backgroundedAt by remember { mutableLongStateOf(0L) }
            var lastInteractionAt by remember { mutableLongStateOf(System.currentTimeMillis()) }

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner, prefs.biometricLockEnabled, prefs.autoLockMinutes) {
                val obs = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_STOP -> {
                            backgroundedAt = System.currentTimeMillis()
                        }
                        Lifecycle.Event.ON_START -> {
                            if (prefs.biometricLockEnabled && backgroundedAt > 0L) {
                                val elapsedMs = System.currentTimeMillis() - backgroundedAt
                                val thresholdMs = prefs.autoLockMinutes * 60_000L
                                if (elapsedMs >= thresholdMs) {
                                    isLocked = true
                                }
                            }
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }

            // Session inactivity lock (B1.7)
            LaunchedEffect(prefs.biometricLockEnabled, prefs.sessionTimeoutMinutes, isLocked) {
                if (!prefs.biometricLockEnabled || prefs.sessionTimeoutMinutes <= 0 || isLocked) return@LaunchedEffect
                while (isActive) {
                    delay(15_000L)
                    if (System.currentTimeMillis() - lastInteractionAt >= prefs.sessionTimeoutMinutes * 60_000L) {
                        isLocked = true
                    }
                }
            }

            fun triggerBiometricPrompt() {
                val executor = ContextCompat.getMainExecutor(this@MainActivity)
                val prompt = BiometricPrompt(
                    this@MainActivity,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            isLocked = false
                            biometricError = null
                            lastInteractionAt = System.currentTimeMillis()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            biometricError = errString.toString()
                        }
                    }
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(tr(isZh, "验证身份以解锁 Strata", "Unlock Strata"))
                    .setSubtitle(tr(isZh, "验证后方可访问面板与实例控制台", "Authenticate to access server panels and consoles."))
                    .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                    .build()
                prompt.authenticate(info)
            }

            LaunchedEffect(isLocked) {
                if (isLocked && prefs.biometricLockEnabled) {
                    triggerBiometricPrompt()
                }
            }

            StrataTheme(
                themeMode = prefs.themeMode,
                paletteStyle = prefs.paletteStyle
            ) {
                CompositionLocalProvider(LocalIsZh provides isZh) {
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent()
                                        lastInteractionAt = System.currentTimeMillis()
                                    }
                                }
                            }
                    ) {
                        if (isLocked && prefs.biometricLockEnabled) {
                            BiometricLockScreen(
                                onRequestUnlock = { triggerBiometricPrompt() },
                                errorText = biometricError
                            )
                        } else {
                            StrataRootShell(
                                container = container,
                                prefs = prefs,
                                panels = panels,
                                corruptedPanels = corruptedPanels,
                                deepLinkUri = pendingDeepLink,
                                onConsumeDeepLink = { pendingDeepLink = null }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink = intent.data
    }
}

@Composable
private fun StrataRootShell(
    container: AppContainer,
    prefs: AppPreferencesState,
    panels: List<com.example.data.model.PanelProfile>,
    corruptedPanels: Set<String>,
    deepLinkUri: Uri?,
    onConsumeDeepLink: () -> Unit
) {
    val isZh = LocalIsZh.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    val activePanel = remember(panels, prefs.activePanelId) {
        panels.firstOrNull { it.id == prefs.activePanelId } ?: panels.firstOrNull()
    }

    // Handle Deep Links (App Shortcuts + Notification taps)
    LaunchedEffect(deepLinkUri, panels) {
        val uri = deepLinkUri ?: return@LaunchedEffect
        when (uri.host) {
            "auth" -> navController.navigate(StrataRoute.Auth())
            "files" -> navController.navigate(StrataRoute.Files()) { launchSingleTop = true }
            "instance" -> {
                val segments = uri.pathSegments
                if (segments.size >= 3) {
                    val panelId = segments[0]
                    val daemonId = segments[1]
                    val instanceUuid = segments[2]
                    scope.launch { container.panelRepository.switchActivePanel(panelId) }
                    navController.navigate(StrataRoute.InstanceDetail(panelId, daemonId, instanceUuid))
                }
            }
        }
        onConsumeDeepLink()
    }

    val adaptiveInfo = currentWindowAdaptiveInfo()
    val isExpanded = adaptiveInfo.windowSizeClass.windowWidthSizeClass == WindowWidthSizeClass.EXPANDED
    val layoutType = when (adaptiveInfo.windowSizeClass.windowWidthSizeClass) {
        WindowWidthSizeClass.COMPACT -> NavigationSuiteType.NavigationBar
        else -> NavigationSuiteType.NavigationRail
    }

    val isTopLevelRoute = currentDest?.let { dest ->
        dest.hasRoute<StrataRoute.Overview>() ||
            dest.hasRoute<StrataRoute.Instances>() ||
            dest.hasRoute<StrataRoute.Files>() ||
            dest.hasRoute<StrataRoute.Schedules>() ||
            dest.hasRoute<StrataRoute.Settings>()
    } ?: false

    val navContent: @Composable () -> Unit = {
        NavHost(
            navController = navController,
            startDestination = if (panels.isEmpty()) StrataRoute.Auth() else StrataRoute.Overview
        ) {
            composable<StrataRoute.Auth> { entry ->
                val args = entry.toRoute<StrataRoute.Auth>()
                AuthScreen(
                    container = container,
                    editPanelId = args.editPanelId,
                    canNavigateBack = navController.previousBackStackEntry != null,
                    onBack = { navController.popBackStack() },
                    onAuthenticated = {
                        navController.navigate(StrataRoute.Overview) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                )
            }

            composable<StrataRoute.Overview> {
                OverviewScreen(
                    container = container,
                    panels = panels,
                    activePanel = activePanel,
                    onSelectPanel = { id -> scope.launch { container.panelRepository.switchActivePanel(id) } },
                    onAddPanel = { navController.navigate(StrataRoute.Auth()) },
                    onOpenUsers = { panelId -> navController.navigate(StrataRoute.Users(panelId)) },
                    onOpenDocker = { panelId, daemonId, nodeName ->
                        navController.navigate(StrataRoute.Docker(panelId, daemonId, nodeName))
                    },
                    onOpenInstance = { panelId, daemonId, uuid, name ->
                        scope.launch { container.panelRepository.switchActivePanel(panelId) }
                        navController.navigate(StrataRoute.InstanceDetail(panelId, daemonId, uuid, name, 0))
                    }
                )
            }

            composable<StrataRoute.Instances> {
                InstancesScreen(
                    container = container,
                    panel = activePanel,
                    prefs = prefs,
                    isExpandedScreen = isExpanded,
                    onOpenInstance = { panelId, daemonId, uuid, name ->
                        navController.navigate(StrataRoute.InstanceDetail(panelId, daemonId, uuid, name, 0))
                    },
                    onOpenTextEditor = { panelId, daemonId, uuid, path, size ->
                        navController.navigate(StrataRoute.TextEditor(panelId, daemonId, uuid, path, size))
                    },
                    onAddPanel = { navController.navigate(StrataRoute.Auth()) }
                )
            }

            composable<StrataRoute.InstanceDetail> { entry ->
                val args = entry.toRoute<StrataRoute.InstanceDetail>()
                val targetPanel = panels.firstOrNull { it.id == args.panelId } ?: activePanel
                InstanceDetailScreen(
                    container = container,
                    panel = targetPanel,
                    prefs = prefs,
                    daemonId = args.daemonId,
                    instanceUuid = args.instanceUuid,
                    initialName = args.instanceName,
                    initialTab = args.initialTab,
                    embeddedMode = false,
                    onBack = { navController.popBackStack() },
                    onOpenTextEditor = { panelId, daemonId, uuid, path, size ->
                        navController.navigate(StrataRoute.TextEditor(panelId, daemonId, uuid, path, size))
                    }
                )
            }

            composable<StrataRoute.Files> { entry ->
                val args = entry.toRoute<StrataRoute.Files>()
                val targetPanel = args.panelId?.let { id -> panels.firstOrNull { it.id == id } } ?: activePanel
                FilesScreen(
                    container = container,
                    panel = targetPanel,
                    prefs = prefs,
                    initialDaemonId = args.daemonId,
                    initialInstanceUuid = args.instanceUuid,
                    embeddedInTab = false,
                    onOpenTextEditor = { panelId, daemonId, uuid, path, size ->
                        navController.navigate(StrataRoute.TextEditor(panelId, daemonId, uuid, path, size))
                    }
                )
            }

            composable<StrataRoute.TextEditor> { entry ->
                val args = entry.toRoute<StrataRoute.TextEditor>()
                val targetPanel = panels.firstOrNull { it.id == args.panelId } ?: activePanel
                TextEditorScreen(
                    container = container,
                    panel = targetPanel,
                    daemonId = args.daemonId,
                    instanceUuid = args.instanceUuid,
                    remotePath = args.remotePath,
                    fileSize = args.fileSize,
                    onBack = { navController.popBackStack() }
                )
            }

            composable<StrataRoute.Schedules> { entry ->
                val args = entry.toRoute<StrataRoute.Schedules>()
                val targetPanel = args.panelId?.let { id -> panels.firstOrNull { it.id == id } } ?: activePanel
                SchedulesScreen(
                    container = container,
                    panel = targetPanel,
                    initialDaemonId = args.daemonId,
                    initialInstanceUuid = args.instanceUuid,
                    embeddedInTab = false
                )
            }

            composable<StrataRoute.Users> { entry ->
                val args = entry.toRoute<StrataRoute.Users>()
                val targetPanel = panels.firstOrNull { it.id == args.panelId } ?: activePanel
                UsersScreen(
                    container = container,
                    panel = targetPanel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable<StrataRoute.Docker> { entry ->
                val args = entry.toRoute<StrataRoute.Docker>()
                val targetPanel = panels.firstOrNull { it.id == args.panelId } ?: activePanel
                DockerScreen(
                    container = container,
                    panel = targetPanel,
                    daemonId = args.daemonId,
                    nodeName = args.nodeName,
                    onBack = { navController.popBackStack() }
                )
            }

            composable<StrataRoute.Settings> {
                SettingsScreen(
                    container = container,
                    panels = panels,
                    activePanel = activePanel,
                    prefs = prefs,
                    onSelectPanel = { id -> scope.launch { container.panelRepository.switchActivePanel(id) } },
                    onAddPanel = { navController.navigate(StrataRoute.Auth()) },
                    onEditPanel = { panelId -> navController.navigate(StrataRoute.Auth(editPanelId = panelId)) },
                    onOpenAbout = { navController.navigate(StrataRoute.About) }
                )
            }

            composable<StrataRoute.About> {
                AboutScreen(onBack = { navController.popBackStack() })
            }
        }
    }

    if (isTopLevelRoute) {
        NavigationSuiteScaffold(
            layoutType = layoutType,
            navigationSuiteItems = {
                item(
                    selected = currentDest?.hasRoute<StrataRoute.Overview>() == true,
                    onClick = { navController.navigate(StrataRoute.Overview) { launchSingleTop = true } },
                    icon = { Icon(Icons.Outlined.Dashboard, contentDescription = null) },
                    label = { Text(tr(isZh, "概览", "Overview")) }
                )
                item(
                    selected = currentDest?.hasRoute<StrataRoute.Instances>() == true,
                    onClick = { navController.navigate(StrataRoute.Instances) { launchSingleTop = true } },
                    icon = { Icon(Icons.Outlined.Storage, contentDescription = null) },
                    label = { Text(tr(isZh, "实例", "Instances")) }
                )
                item(
                    selected = currentDest?.hasRoute<StrataRoute.Files>() == true,
                    onClick = { navController.navigate(StrataRoute.Files()) { launchSingleTop = true } },
                    icon = { Icon(Icons.Outlined.Folder, contentDescription = null) },
                    label = { Text(tr(isZh, "文件", "Files")) }
                )
                item(
                    selected = currentDest?.hasRoute<StrataRoute.Schedules>() == true,
                    onClick = { navController.navigate(StrataRoute.Schedules()) { launchSingleTop = true } },
                    icon = { Icon(Icons.Outlined.Schedule, contentDescription = null) },
                    label = { Text(tr(isZh, "计划", "Schedules")) }
                )
                item(
                    selected = currentDest?.hasRoute<StrataRoute.Settings>() == true,
                    onClick = { navController.navigate(StrataRoute.Settings) { launchSingleTop = true } },
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    label = { Text(tr(isZh, "设置", "Settings")) }
                )
            }
        ) {
            navContent()
        }
    } else {
        navContent()
    }

    // Keystore decryption error recovery prompt (safe reset without crash loop)
    if (corruptedPanels.isNotEmpty()) {
        val targetId = corruptedPanels.firstOrNull()
        AlertDialog(
            onDismissRequest = {
                corruptedPanels.forEach { container.secureStore.acknowledgeCorruption(it) }
            },
            title = { Text(tr(isZh, "本地凭据需要重新授权", "Credentials Require Re-Authentication")) },
            text = {
                Text(
                    tr(
                        isZh,
                        "检测到系统密钥库变更或加密凭据损坏，为保护安全已自动重置受影响面板的本地凭据。请编辑相关面板重新验证。",
                        "System Keystore state changed or local encrypted credentials could not be decrypted. Affected panel secrets were safely reset; please re-authenticate."
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    corruptedPanels.forEach { container.secureStore.acknowledgeCorruption(it) }
                    if (targetId != null) {
                        navController.navigate(StrataRoute.Auth(editPanelId = targetId))
                    }
                }) {
                    Text(tr(isZh, "立即重新验证", "Re-Authenticate"))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    corruptedPanels.forEach { container.secureStore.acknowledgeCorruption(it) }
                }) {
                    Text(tr(isZh, "稍后", "Later"))
                }
            }
        )
    }
}
