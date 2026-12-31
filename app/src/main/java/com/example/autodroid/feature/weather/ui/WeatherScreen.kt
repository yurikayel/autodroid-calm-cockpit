@file:Suppress("TooManyFunctions") // Extracted sheet lock / map pane / home-detail bodies.

package com.example.autodroid.feature.weather.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.autodroid.R
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.util.WikipediaUrls
import com.example.autodroid.feature.weather.ui.map.WeatherMapSection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Entry point for the weather recommendation feature.
 * Binds the [WeatherViewModel] and observes the [WeatherUiState].
 */
@Composable
fun WeatherScreen(
    viewModel: WeatherViewModel,
    isDarkTheme: Boolean = false
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    WeatherScreenContent(
        uiState = uiState,
        onQueryChanged = viewModel::onQueryChanged,
        onLocationSelected = viewModel::onLocationSelected,
        onMapTapped = viewModel::onMapTapped,
        onDaySelected = viewModel::onDaySelected,
        onBack = viewModel::onBack,
        onRefresh = viewModel::refresh,
        onCurrentLocationClick = viewModel::onCurrentLocationClick,
        onLocationPermissionResult = viewModel::onLocationPermissionResult,
        onShare = viewModel::onShareRequested,
        onShareFinished = viewModel::onShareFinished,
        shareOutcomes = viewModel.shareOutcomes,
        isDarkTheme = isDarkTheme
    )
}

/**
 * Stateless, testable root of the Weather screen.
 *
 * MapLibre’s **layout height** tracks the sheet (not a full-screen map with a sheet painted on
 * top). Home peeks at [SHEET_HOME_PEEK_FRACTION] so the map is ~60%; dragging toward Expanded
 * shrinks the map with [SheetState.requireOffset]. Detail locks at
 * [SHEET_DETAIL_PEEK_FRACTION] (map ~40%, [sheetSwipeEnabled] = false). Home vs detail
 * Crossfades only the sheet body so the map instance is not remounted. Modes are derived from
 * [WeatherUiState.destination].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherScreenContent(
    uiState: WeatherUiState,
    onQueryChanged: (String) -> Unit,
    onLocationSelected: (Location) -> Unit,
    onDaySelected: (Int) -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onMapTapped: (Double, Double) -> Unit = { _, _ -> },
    onCurrentLocationClick: () -> Unit = {},
    onLocationPermissionResult: (Boolean) -> Unit = {},
    onShare: () -> Unit = {},
    onShareFinished: (ShareWeatherOutcome) -> Unit = {},
    shareOutcomes: Flow<ShareWeatherOutcome> = emptyFlow(),
    isDarkTheme: Boolean = false
) {
    val inDetail = uiState.destination is WeatherDestination.Detail
    // Share opens a chooser and Wikipedia a browser: both are hidden while driving.
    val canShare = inDetail && uiState.canShare && !uiState.isDriving
    val snackbarHostState = remember { SnackbarHostState() }
    val shareFailedMessage = stringResource(R.string.share_weather_failed)
    val shareSavedMessage = stringResource(R.string.share_weather_saved_downloads)
    val shareSaveFailedMessage = stringResource(R.string.share_weather_save_failed)

    RequestLocationPermissionEffect(onLocationPermissionResult)

    LaunchedEffect(shareOutcomes) {
        shareOutcomes.collect { outcome ->
            snackbarHostState.showSnackbar(
                shareOutcomeMessage(
                    outcome = outcome,
                    failed = shareFailedMessage,
                    saved = shareSavedMessage,
                    saveFailed = shareSaveFailedMessage
                )
            )
        }
    }

    // Map draws edge-to-edge under the status bar; the sheet adds status-bar padding only when
    // fully expanded. Scaffold applies horizontal + bottom safe areas.
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
        )
    ) { padding ->
        if (inDetail) {
            BackHandler(onBack = onBack)
        }
        MapBottomSheetScaffold(
            uiState = uiState,
            inDetail = inDetail,
            canShare = canShare,
            isDarkTheme = isDarkTheme,
            onBack = onBack,
            onShare = onShare,
            onMapTapped = onMapTapped,
            onQueryChanged = onQueryChanged,
            onLocationSelected = onLocationSelected,
            onDaySelected = onDaySelected,
            onRefresh = onRefresh,
            onCurrentLocationClick = onCurrentLocationClick,
            modifier = Modifier.padding(padding)
        )
    }

    PendingShareCapture(uiState = uiState, onFinished = onShareFinished)
}

/** Requests fine/coarse location on first composition, or reports an already-granted grant. */
@Composable
private fun RequestLocationPermissionEffect(onLocationPermissionResult: (Boolean) -> Unit) {
    val context = LocalContext.current
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        onLocationPermissionResult(granted)
    }

    LaunchedEffect(Unit) {
        when {
            hasLocationPermission(context) -> onLocationPermissionResult(true)
            else -> locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }
}

/** Renders the offscreen flyer capture when share is in progress and detail data exists. */
@Composable
private fun PendingShareCapture(
    uiState: WeatherUiState,
    onFinished: (ShareWeatherOutcome) -> Unit
) {
    val location = uiState.selectedLocation
    val forecast = uiState.forecast
    if (uiState.shareInProgress && !uiState.isDriving && location != null && forecast != null) {
        ShareWeatherCapture(
            location = location,
            days = forecast.dailyForecasts,
            selectedDayIndex = uiState.selectedDayIndex,
            rankedActivities = uiState.rankedActivities,
            onComplete = onFinished
        )
    }
}

/**
 * Map + Material 3 bottom sheet. The map’s height is [SheetState.requireOffset] (the gap above
 * the sheet) plus a corner overlap so tiles show through the sheet’s rounded top. Home peeks
 * at [SHEET_HOME_PEEK_FRACTION] and can expand; detail locks at [SHEET_DETAIL_PEEK_FRACTION]
 * with swipe disabled. Home↔detail Crossfade lives in the sheet so MapLibre is not remounted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MapBottomSheetScaffold(
    uiState: WeatherUiState,
    inDetail: Boolean,
    canShare: Boolean,
    isDarkTheme: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onMapTapped: (Double, Double) -> Unit,
    onQueryChanged: (String) -> Unit,
    onLocationSelected: (Location) -> Unit,
    onDaySelected: (Int) -> Unit,
    onRefresh: () -> Unit,
    onCurrentLocationClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val confirmValueChange = rememberDetailSheetLock(inDetail)
    val sheetState = rememberStandardBottomSheetState(
        initialValue = SheetValue.PartiallyExpanded,
        confirmValueChange = confirmValueChange,
        skipHiddenState = true
    )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)
    val sheetShape = RoundedCornerShape(topStart = SheetTopCorner, topEnd = SheetTopCorner)
    val peekFraction = if (inDetail) SHEET_DETAIL_PEEK_FRACTION else SHEET_HOME_PEEK_FRACTION
    val windowHeight = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp()
    }
    val peekHeight = windowHeight * peekFraction
    val mapHeight = rememberSheetMapHeight(
        sheetState = sheetState,
        peekFraction = peekFraction,
        cornerOverlap = SheetTopCorner
    )
    val sheetFullyExpanded = !inDetail && sheetState.currentValue == SheetValue.Expanded
    val sheetPeeked = sheetState.currentValue == SheetValue.PartiallyExpanded
    val uriHandler = LocalUriHandler.current
    val selectedName = uiState.selectedLocation?.name
    // Browser hand-off is a distraction while driving, so no Wikipedia link then.
    val wikipediaUrl = remember(selectedName, uiState.isDriving) {
        if (uiState.isDriving) null else WikipediaUrls.articleUrl(selectedName)
    }
    val onOpenWikipedia = remember(uriHandler) {
        { url: String -> runCatching { uriHandler.openUri(url) }; Unit }
    }

    // Snap to the destination peek (40% home / 60% detail) without waiting for a drag.
    LaunchedEffect(inDetail) {
        sheetState.partialExpand()
    }
    LaunchedEffect(inDetail, sheetState.currentValue) {
        if (inDetail && sheetState.currentValue != SheetValue.PartiallyExpanded) {
            sheetState.partialExpand()
        }
    }

    BottomSheetScaffold(
        modifier = modifier.fillMaxSize(),
        scaffoldState = scaffoldState,
        containerColor = Color.Transparent,
        sheetPeekHeight = peekHeight,
        sheetSwipeEnabled = !inDetail,
        sheetShape = sheetShape,
        sheetContainerColor = MaterialTheme.colorScheme.surface,
        sheetTonalElevation = 2.dp,
        sheetShadowElevation = 4.dp,
        sheetDragHandle = if (inDetail) {
            null
        } else {
            {
                BottomSheetDefaults.DragHandle(
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                )
            }
        },
        sheetContent = {
            SheetBodyCrossfade(
                uiState = uiState,
                inDetail = inDetail,
                peekHeight = peekHeight,
                canShare = canShare,
                sheetFullyExpanded = sheetFullyExpanded,
                sheetPeeked = sheetPeeked,
                wikipediaUrl = wikipediaUrl,
                onBack = onBack,
                onShare = onShare,
                onOpenWikipedia = onOpenWikipedia,
                onQueryChanged = onQueryChanged,
                onLocationSelected = onLocationSelected,
                onDaySelected = onDaySelected,
                onRefresh = onRefresh,
                onCurrentLocationClick = onCurrentLocationClick
            )
        }
    ) {
        SheetMapPane(
            uiState = uiState,
            mapHeight = mapHeight,
            // Pan/zoom and tap-to-search are browsing; lock the map while driving.
            interactive = !sheetFullyExpanded && !uiState.isDriving,
            isDarkTheme = isDarkTheme,
            onMapTapped = onMapTapped
        )
    }
}

/** Rejects expand/hide while detail is showing so the sheet stays locked at 60%. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberDetailSheetLock(inDetail: Boolean): (SheetValue) -> Boolean {
    val sheetLocked = rememberUpdatedState(inDetail)
    return remember {
        { newValue: SheetValue ->
            if (sheetLocked.value) newValue == SheetValue.PartiallyExpanded else true
        }
    }
}

/** MapLibre pane whose height is the gap above the sheet plus the rounded-corner leftover. */
@Composable
private fun SheetMapPane(
    uiState: WeatherUiState,
    mapHeight: Dp,
    interactive: Boolean,
    isDarkTheme: Boolean,
    onMapTapped: (Double, Double) -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        WeatherMapSection(
            camera = uiState.mapCamera,
            pin = uiState.mapPin,
            isResolvingTap = uiState.isResolvingMapTap,
            onMapTap = onMapTapped,
            interactive = interactive,
            darkTheme = isDarkTheme,
            modifier = Modifier
                .fillMaxWidth()
                .height(mapHeight)
                .align(Alignment.TopCenter)
                .clipToBounds()
        )
    }
}

/** Crossfades home vs detail inside the sheet so the map instance is not remounted. */
@Composable
private fun SheetBodyCrossfade(
    uiState: WeatherUiState,
    inDetail: Boolean,
    peekHeight: Dp,
    canShare: Boolean,
    sheetFullyExpanded: Boolean,
    sheetPeeked: Boolean,
    wikipediaUrl: String?,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onOpenWikipedia: (String) -> Unit,
    onQueryChanged: (String) -> Unit,
    onLocationSelected: (Location) -> Unit,
    onDaySelected: (Int) -> Unit,
    onRefresh: () -> Unit,
    onCurrentLocationClick: () -> Unit
) {
    Crossfade(
        targetState = inDetail,
        animationSpec = tween(BODY_CROSSFADE_MS, easing = FastOutSlowInEasing),
        modifier = Modifier.fillMaxWidth(),
        label = "home_detail_crossfade"
    ) { detail ->
        if (detail) {
            DetailSheetBody(
                uiState = uiState,
                peekHeight = peekHeight,
                canShare = canShare,
                wikipediaUrl = wikipediaUrl,
                onBack = onBack,
                onShare = onShare,
                onOpenWikipedia = onOpenWikipedia,
                onDaySelected = onDaySelected
            )
        } else {
            HomeSheetBody(
                uiState = uiState,
                canShare = canShare,
                sheetFullyExpanded = sheetFullyExpanded,
                sheetPeeked = sheetPeeked,
                onBack = onBack,
                onShare = onShare,
                onQueryChanged = onQueryChanged,
                onLocationSelected = onLocationSelected,
                onRefresh = onRefresh,
                onCurrentLocationClick = onCurrentLocationClick
            )
        }
    }
}

/** Locked 60% detail: overlay header on the hero, then day chips and ranked activities. */
@Composable
private fun DetailSheetBody(
    uiState: WeatherUiState,
    peekHeight: Dp,
    canShare: Boolean,
    wikipediaUrl: String?,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onOpenWikipedia: (String) -> Unit,
    onDaySelected: (Int) -> Unit
) {
    DetailContent(
        uiState = uiState,
        onDaySelected = onDaySelected,
        modifier = Modifier
            .fillMaxWidth()
            .height(peekHeight),
        header = {
            WeatherSheetHeader(
                title = uiState.selectedLocation?.name.orEmpty(),
                inDetail = true,
                canShare = canShare,
                shareInProgress = uiState.shareInProgress,
                sheetFullyExpanded = false,
                overlayOnHero = true,
                isDriving = uiState.isDriving,
                onBack = onBack,
                onShare = onShare,
                wikipediaUrl = wikipediaUrl,
                onOpenWikipedia = onOpenWikipedia,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(top = 8.dp, bottom = 4.dp)
            )
        }
    )
}

/** Expandable home sheet: search chrome plus [HomeContent]. */
@Composable
private fun HomeSheetBody(
    uiState: WeatherUiState,
    canShare: Boolean,
    sheetFullyExpanded: Boolean,
    sheetPeeked: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onQueryChanged: (String) -> Unit,
    onLocationSelected: (Location) -> Unit,
    onRefresh: () -> Unit,
    onCurrentLocationClick: () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        WeatherSheetHeader(
            title = "",
            inDetail = false,
            canShare = canShare,
            shareInProgress = uiState.shareInProgress,
            sheetFullyExpanded = sheetFullyExpanded,
            isDriving = uiState.isDriving,
            onBack = onBack,
            onShare = onShare,
            searchQuery = uiState.query,
            isSearching = uiState.isSearching,
            searchEnabled = uiState.isSearchInputEnabled,
            keyboardPaused = uiState.noKeyboard,
            onQueryChange = onQueryChanged,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 4.dp)
        )
        HomeContent(
            uiState = uiState,
            onLocationSelected = onLocationSelected,
            onRefresh = onRefresh,
            onCurrentLocationClick = onCurrentLocationClick,
            sheetPeeked = sheetPeeked
        )
    }
}

/**
 * Live map height: [SheetState.requireOffset] is the sheet’s top Y (home peek → ~60% map,
 * detail lock → ~40%, Expanded → ~0). [cornerOverlap] keeps a leftover so tiles paint through
 * the sheet’s rounded corners instead of a full-size map hidden underneath.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberSheetMapHeight(
    sheetState: SheetState,
    peekFraction: Float,
    cornerOverlap: Dp
): Dp {
    val density = LocalDensity.current
    val windowHeightPx = LocalWindowInfo.current.containerSize.height.toFloat()
    val fallbackPx = windowHeightPx * (1f - peekFraction)
    val overlapPx = with(density) { cornerOverlap.toPx() }
    val heightPx by produceState(
        initialValue = mapLayoutHeightPx(fallbackPx, overlapPx),
        key1 = sheetState,
        key2 = fallbackPx,
        key3 = overlapPx
    ) {
        value = mapLayoutHeightPx(fallbackPx, overlapPx)
        snapshotFlow {
            val offset = runCatching { sheetState.requireOffset() }.getOrDefault(fallbackPx)
            mapLayoutHeightPx(offset, overlapPx)
        }.collect { value = it }
    }
    return with(density) { heightPx.toDp() }
}

/** Sheet top Y plus corner overlap; expanded sheet (offset ~0) leaves only the leftover. */
internal fun mapLayoutHeightPx(sheetOffsetPx: Float, cornerOverlapPx: Float): Float =
    sheetOffsetPx.coerceAtLeast(0f) + cornerOverlapPx.coerceAtLeast(0f)

/** True when fine or coarse location permission is already granted. */
private fun hasLocationPermission(context: android.content.Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    return fine || coarse
}

/** Snackbar copy for share success, Downloads save, or failure. */
private fun shareOutcomeMessage(
    outcome: ShareWeatherOutcome,
    failed: String,
    saved: String,
    saveFailed: String
): String = when {
    !outcome.shared -> failed
    outcome.savedToDownloads -> saved
    else -> saveFailed
}

private const val BODY_CROSSFADE_MS = 280
/** Home peek: ~40% sheet so ~60% of the map stays visible. */
private const val SHEET_HOME_PEEK_FRACTION = 0.40f
/** Locked detail height: ~60% sheet so ~40% of the map stays visible. */
private const val SHEET_DETAIL_PEEK_FRACTION = 0.60f
private val SheetTopCorner = 24.dp

