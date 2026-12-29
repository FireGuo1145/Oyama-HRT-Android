package uk.mahiro.hrt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.ios.Ios
import ui.feice.mochi.m3.Material
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassStyle
import ui.feice.mochi.theme.MochiLookColors
import ui.feice.mochi.theme.MochiLooks
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiTopBarStyle
import ui.feice.mochi.utils.mochiEnableEdgeToEdge
import uk.mahiro.hrt.data.AppGlassMode
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.AppMochiLook
import uk.mahiro.hrt.data.AppThemeMode
import uk.mahiro.hrt.data.HrtStore
import uk.mahiro.hrt.domain.DoseEvent
import uk.mahiro.hrt.ui.BackupSyncScreen
import uk.mahiro.hrt.ui.CalibrationSettingsScreen
import uk.mahiro.hrt.ui.DoseEditorScreen
import uk.mahiro.hrt.ui.HistoryScreen
import uk.mahiro.hrt.ui.ImportExportScreen
import uk.mahiro.hrt.ui.LabsScreen
import uk.mahiro.hrt.ui.OverviewScreen
import uk.mahiro.hrt.ui.PictureScreen
import uk.mahiro.hrt.ui.PkParamsScreen
import uk.mahiro.hrt.ui.PlanScreen
import uk.mahiro.hrt.ui.SettingsScreen
import uk.mahiro.hrt.ui.SuppliesScreen
import uk.mahiro.hrt.ui.WhatIfScreen
import uk.mahiro.hrt.ui.YearReviewScreen

private object Routes {
    const val ROOT = "root"
    const val DOSE_EDITOR = "dose_editor"
    const val PLAN = "plan"
    const val SUPPLIES = "supplies"
    const val WHAT_IF = "what_if"
    const val CALIBRATION = "calibration"
    const val PK_PARAMS = "pk_params"
    const val IMPORT_EXPORT = "import_export"
    const val BACKUP_SYNC = "backup_sync"
    const val PICTURE = "picture"
    const val YEAR_REVIEW = "year_review"
}

// Warm terracotta accent matching Oyama's HRT Tracker
private val OyamaSeedColor = Color(0xFFB55638)

// Optimized liquid glass presets: adaptive=false avoids expensive per-frame window
// luminance readbacks while preserving real-time AGSL refraction & edge highlights.
private val FastLiquidGlass = MochiGlass(style = MochiGlassStyle.Regular, adaptive = false)
private val FastFrostedGlass = MochiGlass(style = MochiGlassStyle.Frosted, adaptive = false)

class MainActivity : ComponentActivity() {
    private lateinit var store: HrtStore

    override fun onCreate(savedInstanceState: Bundle?) {
        mochiEnableEdgeToEdge()
        super.onCreate(savedInstanceState)
        store = HrtStore(applicationContext)
        setContent {
            OyamaHrtApp(store)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::store.isInitialized) {
            store.reloadFromDisk()
        }
    }
}

@Composable
fun OyamaHrtApp(store: HrtStore) {
    val data = store.data
    val isDark = when (data.themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val effectiveGlassMode = if (!data.liquidGlass) AppGlassMode.OFF else data.glassMode

    val look = remember(data.mochiLook, effectiveGlassMode) {
        val base = when (data.mochiLook) {
            AppMochiLook.MOCHI -> MochiLooks.Mochi
            AppMochiLook.IOS -> MochiLooks.Ios
            AppMochiLook.MATERIAL -> MochiLooks.Material
        }
        base.customize {
            colors = MochiLookColors.seed(OyamaSeedColor, tonalSurfaces = true)
            glass = when (effectiveGlassMode) {
                AppGlassMode.LIQUID -> FastLiquidGlass
                AppGlassMode.FROSTED -> FastFrostedGlass
                AppGlassMode.OFF -> null
            }
            // TranslucentFade avoids stacking a second full-width 22dp RenderEffect blur
            // pass on top of the liquid glass bar & toolbar controls during scroll.
            topBar = if (effectiveGlassMode != AppGlassMode.OFF) {
                MochiTopBarStyle.TranslucentFade
            } else {
                MochiTopBarStyle.SolidFade
            }
        }
    }

    MochiTheme(look = look, isDark = isDark) {
        val nav = rememberMochiNavigator(Routes.ROOT)
        val tabState = rememberMochiTabScaffoldState()
        val toast = rememberMochiToastState()
        val scope = rememberCoroutineScope()
        var editingDose by remember { mutableStateOf<DoseEvent?>(null) }

        val showToast: (String) -> Unit = remember(scope, toast) {
            { msg -> scope.launch { toast.show(msg) } }
        }

        val isZh = data.lang == AppLang.ZH
        val tabs = remember(isZh) {
            persistentListOf(
                MochiTabItem(
                    label = if (isZh) "概览" else "Overview",
                    selectedIcon = { tint -> MochiLucideIcon("house", tint = tint, style = MochiIconStyle.Filled) },
                ) { tint -> MochiLucideIcon("house", tint = tint) },
                MochiTabItem(
                    label = if (isZh) "记录" else "History",
                    selectedIcon = { tint -> MochiLucideIcon("clipboard-list", tint = tint, style = MochiIconStyle.Filled) },
                ) { tint -> MochiLucideIcon("clipboard-list", tint = tint) },
                MochiTabItem(
                    label = if (isZh) "检查" else "Labs",
                    selectedIcon = { tint -> MochiLucideIcon("flask-conical", tint = tint, style = MochiIconStyle.Filled) },
                ) { tint -> MochiLucideIcon("flask-conical", tint = tint) },
                MochiTabItem(
                    label = if (isZh) "设置" else "Settings",
                    selectedIcon = { tint -> MochiLucideIcon("settings", tint = tint, style = MochiIconStyle.Filled) },
                ) { tint -> MochiLucideIcon("settings", tint = tint) },
            )
        }

        ProvideMochiOverscroll {
            MochiNavHost(nav, Modifier.fillMaxSize()) { route ->
                when (route) {
                    Routes.ROOT -> MochiTabScaffold(
                        items = tabs,
                        state = tabState,
                        // Keeping tab bar stable while scrolling prevents per-pixel glass capsule
                        // relayout/re-capture jitter and keeps scrolling smoothly locked at 60/120fps.
                        collapseOnScroll = false,
                    ) { index ->
                        when (index) {
                            0 -> OverviewScreen(
                                store = store,
                                onOpenAddDose = {
                                    editingDose = null
                                    nav.push(Routes.DOSE_EDITOR)
                                },
                                onOpenPlan = { nav.push(Routes.PLAN) },
                                onOpenSupplies = { nav.push(Routes.SUPPLIES) },
                                onOpenWhatIf = { nav.push(Routes.WHAT_IF) },
                                onOpenPicture = { nav.push(Routes.PICTURE) },
                                onOpenYearReview = { nav.push(Routes.YEAR_REVIEW) },
                                onSwitchToLabs = { tabState.select(2) },
                                onShowToast = showToast,
                            )
                            1 -> HistoryScreen(
                                store = store,
                                onOpenAddDose = {
                                    editingDose = null
                                    nav.push(Routes.DOSE_EDITOR)
                                },
                                onEditDose = { ev ->
                                    editingDose = ev
                                    nav.push(Routes.DOSE_EDITOR)
                                },
                                onShowToast = showToast,
                            )
                            2 -> LabsScreen(
                                store = store,
                                onOpenCalibration = { nav.push(Routes.CALIBRATION) },
                                onShowToast = showToast,
                            )
                            else -> SettingsScreen(
                                store = store,
                                onOpenPlan = { nav.push(Routes.PLAN) },
                                onOpenSupplies = { nav.push(Routes.SUPPLIES) },
                                onOpenWhatIf = { nav.push(Routes.WHAT_IF) },
                                onOpenCalibration = { nav.push(Routes.CALIBRATION) },
                                onOpenPkParams = { nav.push(Routes.PK_PARAMS) },
                                onOpenImportExport = { nav.push(Routes.IMPORT_EXPORT) },
                                onOpenBackupSync = { nav.push(Routes.BACKUP_SYNC) },
                                onOpenYearReview = { nav.push(Routes.YEAR_REVIEW) },
                                onOpenPicture = { nav.push(Routes.PICTURE) },
                                onShowToast = showToast,
                            )
                        }
                    }

                    Routes.DOSE_EDITOR -> DoseEditorScreen(
                        store = store,
                        editingEvent = editingDose,
                        onBack = { nav.pop() },
                        onShowToast = showToast,
                    )

                    Routes.PLAN -> PlanScreen(
                        store = store,
                        onShowToast = showToast,
                    )

                    Routes.SUPPLIES -> SuppliesScreen(
                        store = store,
                        onShowToast = showToast,
                    )

                    Routes.WHAT_IF -> WhatIfScreen(store = store)

                    Routes.CALIBRATION -> CalibrationSettingsScreen(store = store)

                    Routes.PK_PARAMS -> PkParamsScreen(
                        store = store,
                        onShowToast = showToast,
                    )

                    Routes.IMPORT_EXPORT -> ImportExportScreen(
                        store = store,
                        onShowToast = showToast,
                    )

                    Routes.BACKUP_SYNC -> BackupSyncScreen(
                        store = store,
                        onShowToast = showToast,
                    )

                    Routes.PICTURE -> PictureScreen(
                        store = store,
                        onShowToast = showToast,
                    )

                    Routes.YEAR_REVIEW -> YearReviewScreen(store = store)
                }
            }
            MochiToastHost(toast)
        }
    }
}
