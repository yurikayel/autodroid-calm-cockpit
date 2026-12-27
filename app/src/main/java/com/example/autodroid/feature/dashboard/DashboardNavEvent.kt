package com.example.autodroid.feature.dashboard

/** One-shot navigation requests. Delivered once through a Channel, never replayed. */
sealed interface DashboardNavEvent {
    data object Weather : DashboardNavEvent
    data object WeatherRoute : DashboardNavEvent
}

/** One-shot requests the UI must perform with an Activity (system permission dialog). */
sealed interface DashboardPermissionRequest {
    data object RecordAudio : DashboardPermissionRequest
}

/** In-app dialog shown before or after the system RECORD_AUDIO dialog. */
enum class MicPermissionPrompt {
    /** Explain why the mic is needed, then ask again. */
    RATIONALE,

    /** The system will not show the dialog any more: send the driver to app settings. */
    OPEN_SETTINGS
}
