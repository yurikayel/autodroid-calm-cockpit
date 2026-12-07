package com.example.autodroid.feature.dashboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.autodroid.R
import com.example.autodroid.core.navigation.NextManeuver
import com.example.autodroid.core.navigation.Route
import com.example.autodroid.core.permissions.rememberNotificationPermissionGate
import com.example.autodroid.core.voice.VoiceError
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.autodroid.core.designsystem.AmbientBackground
import com.example.autodroid.core.designsystem.LocalBrand
import com.example.autodroid.core.designsystem.LocalCarDimens
import com.example.autodroid.core.designsystem.VoiceOrb
import com.example.autodroid.core.designsystem.isWideLayout
import com.example.autodroid.core.voice.VoiceState
import com.example.autodroid.domain.model.RadioStation
import com.example.autodroid.domain.model.VehicleState

@Composable
fun DashboardRoute(
    viewModel: DashboardViewModel = hiltViewModel(),
    onNavigateToWeather: () -> Unit
) {
    val vehicleState by viewModel.vehicleState.collectAsStateWithLifecycle()
    val isDriving by viewModel.isDriving.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val transcript by viewModel.voiceTranscript.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceError.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val activeRoute by viewModel.activeRoute.collectAsStateWithLifecycle()
    val nextManeuver by viewModel.nextManeuver.collectAsStateWithLifecycle()
    val micPrompt by viewModel.micPrompt.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnNavigateToWeather by rememberUpdatedState(onNavigateToWeather)
    fun showMicRationale() = activity?.let {
        ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECORD_AUDIO)
    } == true

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.onMicPermissionResult(granted, showMicRationale())
    }
    val beforePlayback = rememberNotificationPermissionGate()

    // One-shot events; collected only while visible, buffered by the ViewModel's channels meanwhile.
    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                viewModel.navEvents.collect { event ->
                    when (event) {
                        DashboardNavEvent.Weather,
                        DashboardNavEvent.WeatherRoute -> currentOnNavigateToWeather()
                    }
                }
            }
            viewModel.permissionRequests.collect { request ->
                when (request) {
                    DashboardPermissionRequest.RecordAudio -> micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    // Picks up a grant made in system settings after "Open settings".
    LifecycleResumeEffect(viewModel) {
        viewModel.onMicPermissionChecked(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
        onPauseOrDispose { }
    }

    // Recognition errors are shown briefly, then cleared.
    LaunchedEffect(voiceError) {
        if (voiceError != null && micPrompt == null) {
            delay(VOICE_ERROR_VISIBLE_MS)
            viewModel.clearVoiceError()
        }
    }

    DriveScreen(
        vehicleState = vehicleState,
        isDriving = isDriving,
        voiceState = voiceState,
        transcript = transcript,
        nowPlaying = nowPlaying,
        onVoiceCommand = { viewModel.triggerVoiceCommand(showMicRationale = showMicRationale()) },
        onVoiceCommandLong = { viewModel.triggerVoiceCommand(isLongPress = true) },
        onPreviousStation = {
            beforePlayback()
            viewModel.previousStation()
        },
        onNextStation = {
            beforePlayback()
            viewModel.nextStation()
        },
        voiceError = voiceError,
        activeRoute = activeRoute,
        nextManeuver = nextManeuver,
        onStopNavigation = viewModel::stopNavigation
    )

    micPrompt?.let { prompt ->
        MicPermissionDialog(
            prompt = prompt,
            onConfirm = {
                when (prompt) {
                    MicPermissionPrompt.RATIONALE -> viewModel.onMicRationaleAccepted()
                    MicPermissionPrompt.OPEN_SETTINGS -> {
                        viewModel.onOpenAppSettings()
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            },
            onDismiss = viewModel::onMicPromptDismissed
        )
    }
}

private const val VOICE_ERROR_VISIBLE_MS = 4_000L

@Composable
fun MicPermissionDialog(
    prompt: MicPermissionPrompt,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val rationale = prompt == MicPermissionPrompt.RATIONALE
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (rationale) R.string.mic_permission_title else R.string.mic_permission_denied_title
                )
            )
        },
        text = {
            Text(
                stringResource(
                    if (rationale) R.string.mic_permission_rationale else R.string.mic_permission_denied_message
                )
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(
                        if (rationale) R.string.mic_permission_allow else R.string.mic_permission_open_settings
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.mic_permission_not_now)) }
        }
    )
}

@Composable
fun DriveScreen(
    vehicleState: VehicleState,
    isDriving: Boolean,
    voiceState: VoiceState,
    transcript: String,
    nowPlaying: RadioStation,
    onVoiceCommand: () -> Unit,
    onVoiceCommandLong: () -> Unit,
    onPreviousStation: () -> Unit,
    onNextStation: () -> Unit,
    voiceError: VoiceError? = null,
    activeRoute: Route? = null,
    nextManeuver: NextManeuver? = null,
    onStopNavigation: () -> Unit = {}
) {
    val brand = LocalBrand.current
    val navigationTile: (@Composable (Modifier) -> Unit)? = activeRoute?.let { route ->
        { modifier -> NavigationTile(route, nextManeuver, onStopNavigation, modifier) }
    }
    val caption = voiceError?.message ?: transcript.takeIf { voiceState != VoiceState.IDLE && it.isNotBlank() }
    val dimens = LocalCarDimens.current
    val wide = isWideLayout()

    AmbientBackground(
        brand = brand,
        speedKmh = vehicleState.speedKmh ?: 0f,
        focusMode = isDriving
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(dimens.contentPadding)
        ) {
            if (wide) {
                WideDriveLayout(
                    navigationTile = navigationTile,
                    vehicleState = vehicleState,
                    isDriving = isDriving,
                    nowPlaying = nowPlaying,
                    onPreviousStation = onPreviousStation,
                    onNextStation = onNextStation,
                    voiceState = voiceState,
                    onVoiceCommand = onVoiceCommand,
                    onVoiceCommandLong = onVoiceCommandLong
                )
            } else {
                CompactDriveLayout(
                    navigationTile = navigationTile,
                    brandName = brand.displayName,
                    vehicleState = vehicleState,
                    isDriving = isDriving,
                    nowPlaying = nowPlaying,
                    voiceState = voiceState,
                    onPreviousStation = onPreviousStation,
                    onNextStation = onNextStation,
                    onVoiceCommand = onVoiceCommand,
                    onVoiceCommandLong = onVoiceCommandLong
                )
            }

            // Sit above the bottom media + orb row (touchTarget + gap).
            AnimatedVisibility(
                visible = caption != null,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = dimens.touchTarget + dimens.bentoGap + 24.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f),
                    tonalElevation = 4.dp
                ) {
                    Text(
                        text = caption.orEmpty(),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun WideDriveLayout(
    navigationTile: (@Composable (Modifier) -> Unit)?,
    vehicleState: VehicleState,
    isDriving: Boolean,
    nowPlaying: RadioStation,
    onPreviousStation: () -> Unit,
    onNextStation: () -> Unit,
    voiceState: VoiceState,
    onVoiceCommand: () -> Unit,
    onVoiceCommandLong: () -> Unit
) {
    val dimens = LocalCarDimens.current
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(dimens.bentoGap)
    ) {
        SpeedHeroTile(
            vehicleState = vehicleState,
            isDriving = isDriving,
            modifier = Modifier.weight(1.2f).fillMaxHeight()
        )
        Column(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(dimens.bentoGap)
        ) {
            DrivingStatusPill(isDriving = isDriving)
            navigationTile?.invoke(Modifier.fillMaxWidth())
            AnimatedVisibility(visible = !isDriving, enter = fadeIn(), exit = fadeOut()) {
                EnergyTile(
                    fuelPercent = vehicleState.fuelLevelPercent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(dimens.energyRingSize * 1.8f)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            // Full-width media first — 76dp prev/next + 76dp orb cannot share a half-column.
            NowPlayingTile(
                station = nowPlaying,
                onPrevious = onPreviousStation,
                onNext = onNextStation,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                VoiceOrb(
                    voiceState = voiceState,
                    onClick = onVoiceCommand,
                    onLongClick = onVoiceCommandLong,
                    size = dimens.touchTarget
                )
            }
        }
    }
}

@Composable
private fun CompactDriveLayout(
    navigationTile: (@Composable (Modifier) -> Unit)?,
    brandName: String,
    vehicleState: VehicleState,
    isDriving: Boolean,
    nowPlaying: RadioStation,
    voiceState: VoiceState,
    onPreviousStation: () -> Unit,
    onNextStation: () -> Unit,
    onVoiceCommand: () -> Unit,
    onVoiceCommandLong: () -> Unit
) {
    val dimens = LocalCarDimens.current
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(dimens.bentoGap)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (isDriving) {
                Arrangement.End
            } else {
                Arrangement.SpaceBetween
            },
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!isDriving) {
                Text(
                    text = brandName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1
                )
            }
            DrivingStatusPill(isDriving = isDriving)
        }
        navigationTile?.invoke(Modifier.fillMaxWidth())
        SpeedHeroTile(
            vehicleState = vehicleState,
            isDriving = isDriving,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .heightIn(max = 320.dp)
                .widthIn(max = 400.dp)
                .align(Alignment.CenterHorizontally)
        )
        AnimatedVisibility(visible = !isDriving) {
            EnergyTile(
                fuelPercent = vehicleState.fuelLevelPercent,
                compact = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimens.bentoGap)
        ) {
            NowPlayingTile(
                station = nowPlaying,
                onPrevious = onPreviousStation,
                onNext = onNextStation,
                modifier = Modifier.weight(1f)
            )
            VoiceOrb(
                voiceState = voiceState,
                onClick = onVoiceCommand,
                onLongClick = onVoiceCommandLong,
                size = dimens.touchTarget
            )
        }
    }
}
