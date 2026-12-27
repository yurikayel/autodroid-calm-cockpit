package com.example.autodroid.core.media

import com.example.autodroid.domain.model.RadioStation

/** App-facing playback commands. Observable state lives in [NowPlayingStore]. */
interface RadioPlayer {
    fun play(station: RadioStation)
    fun pause()
    fun resume()
    fun togglePlayPause()
    fun next()
    fun previous()
}
