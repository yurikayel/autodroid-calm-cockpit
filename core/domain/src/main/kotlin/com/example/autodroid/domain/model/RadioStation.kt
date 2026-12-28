package com.example.autodroid.domain.model

data class RadioStation(
    val id: String,
    val name: String,
    /** Short secondary label (dial position, bitrate or network name). */
    val frequency: String,
    val genre: String,
    /** Direct HTTP(S) URL of the audio stream. */
    val streamUrl: String
)
