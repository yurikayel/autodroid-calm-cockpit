package com.example.autodroid.feature.radio

import com.example.autodroid.core.permissions.rememberNotificationPermissionGate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.autodroid.core.designsystem.AutoIcons
import com.example.autodroid.core.designsystem.LocalCarDimens
import com.example.autodroid.core.media.PlaybackState
import com.example.autodroid.core.designsystem.isWideLayout

@Composable
fun RadioDetailRoute(
    stationId: String,
    onBack: () -> Unit,
    viewModel: RadioDetailViewModel = hiltViewModel<RadioDetailViewModel, RadioDetailViewModel.Factory>(
        key = stationId,
        creationCallback = { factory -> factory.create(stationId) }
    )
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // Asks for POST_NOTIFICATIONS before the first playback (Media3 notification); never blocks it.
    val beforePlayback = rememberNotificationPermissionGate()
    RadioDetailScreen(
        uiState = uiState,
        onRetry = viewModel::load,
        onBack = onBack,
        onPlayPause = {
            beforePlayback()
            viewModel.onPlayPause()
        },
        onNext = {
            beforePlayback()
            viewModel.onNext()
        },
        onPrevious = {
            beforePlayback()
            viewModel.onPrevious()
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioDetailScreen(
    uiState: RadioDetailUiState,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onPlayPause: () -> Unit = {},
    onNext: () -> Unit = {},
    onPrevious: () -> Unit = {}
) {
    val dimens = LocalCarDimens.current
    val showTopBar = !isWideLayout()
    val title = when (uiState) {
        is RadioDetailUiState.Success -> uiState.station.name
        else -> "Station"
    }

    Scaffold(
        topBar = {
            if (showTopBar) {
                TopAppBar(
                    title = {
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.size(dimens.touchTarget)
                        ) {
                            Icon(AutoIcons.ArrowBack, contentDescription = "Back to stations")
                        }
                    }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(dimens.contentPadding)
        ) {
            when (uiState) {
                RadioDetailUiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                RadioDetailUiState.NotFound -> Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text("Station not found.", style = MaterialTheme.typography.titleLarge)
                    if (!showTopBar) BackButton(onBack)
                }

                is RadioDetailUiState.Error -> Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        uiState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.titleLarge
                    )
                    Button(
                        onClick = onRetry,
                        modifier = Modifier.height(dimens.touchTarget)
                    ) {
                        Text("Retry")
                    }
                    if (!showTopBar) BackButton(onBack)
                }

                is RadioDetailUiState.Success -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        GenreAvatar(
                            genre = uiState.station.genre,
                            modifier = Modifier.size(if (showTopBar) 96.dp else 120.dp),
                            compact = showTopBar
                        )
                        Text(
                            text = uiState.station.name,
                            style = MaterialTheme.typography.headlineLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            uiState.station.frequency,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            uiState.station.genre,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        PlaybackStatus(uiState.playback)
                        PlaybackControls(
                            playback = uiState.playback,
                            onPlayPause = onPlayPause,
                            onNext = onNext,
                            onPrevious = onPrevious
                        )
                        if (!showTopBar) {
                            Spacer(modifier = Modifier.height(8.dp))
                            BackButton(onBack)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    Button(
        onClick = onBack,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
    ) {
        Text("Back to stations", color = MaterialTheme.colorScheme.onSecondary)
    }
}

@Composable
private fun PlaybackStatus(playback: PlaybackState) {
    val (label, isError) = when (playback) {
        PlaybackState.Playing -> "Now playing" to false
        PlaybackState.Buffering -> "Buffering…" to false
        PlaybackState.Paused -> "Paused" to false
        PlaybackState.Idle -> "Press play to listen" to false
        is PlaybackState.Error -> playback.reason.toUserMessage() to true
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        }
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            color = if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            }
        )
    }
}

@Composable
private fun PlaybackControls(
    playback: PlaybackState,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit
) {
    val dimens = LocalCarDimens.current
    val active = playback is PlaybackState.Playing || playback is PlaybackState.Buffering
    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onPrevious, modifier = Modifier.size(dimens.touchTarget)) {
            Icon(AutoIcons.SkipPrevious, contentDescription = "Previous station")
        }
        FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(dimens.touchTarget + 16.dp)) {
            Icon(
                imageVector = if (active) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (active) "Pause" else "Play"
            )
        }
        IconButton(onClick = onNext, modifier = Modifier.size(dimens.touchTarget)) {
            Icon(AutoIcons.SkipNext, contentDescription = "Next station")
        }
    }
}
