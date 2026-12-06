package com.example.autodroid.feature.radio

import com.example.autodroid.core.media.PlaybackError
import java.io.IOException

/** Maps technical failures to messages that are safe to show in the UI. */
internal fun Throwable.toRadioUserMessage(): String = when (this) {
    is IOException -> "Can't reach the radio directory. Check the connection and try again."
    else -> "Something went wrong loading radio stations. Please try again."
}

internal fun PlaybackError.toUserMessage(): String = when (this) {
    PlaybackError.NETWORK -> "Can't reach this station. Check the connection."
    PlaybackError.UNAVAILABLE -> "This station isn't available right now."
}
