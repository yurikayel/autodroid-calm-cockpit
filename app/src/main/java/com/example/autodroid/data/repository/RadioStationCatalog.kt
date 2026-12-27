package com.example.autodroid.data.repository

import com.example.autodroid.domain.model.RadioStation

/**
 * Curated list of public internet-radio streams used by [StreamingRadioRepository].
 *
 * Sources (free, no API key, intended for personal streaming; verified reachable on 2026-12-06):
 * - Radio Paradise (https://radioparadise.com), listener-supported, stream list at
 *   https://radioparadise.com/listen/stream-links
 * - FluxFM Chillhop (https://www.fluxfm.de), public web stream.
 *
 * To swap in other stations, edit this list only; ids must stay unique and stable.
 */
object RadioStationCatalog {
    val STATIONS: List<RadioStation> = listOf(
        RadioStation("1", "Radio Paradise", "Main Mix · MP3 128k", "Eclectic", "https://stream.radioparadise.com/mp3-128"),
        RadioStation("2", "Radio Paradise Mellow", "Mellow Mix · AAC 128k", "Mellow", "https://stream.radioparadise.com/mellow-128"),
        RadioStation("3", "Radio Paradise Rock", "Rock Mix · AAC 128k", "Rock", "https://stream.radioparadise.com/rock-128"),
        RadioStation("4", "Radio Paradise World", "World & Etc · AAC 128k", "World", "https://stream.radioparadise.com/world-etc-128"),
        RadioStation("5", "Radio Paradise Global", "Global Mix · AAC 128k", "Global", "https://stream.radioparadise.com/global-128"),
        RadioStation("6", "Radio Paradise Beyond", "Beyond · AAC 128k", "Electronic", "https://stream.radioparadise.com/beyond-128"),
        RadioStation("7", "FluxFM Chillhop", "Web stream · MP3 128k", "Chillhop", "https://streams.fluxfm.de/Chillhop/mp3-128/streams.fluxfm.de/")
    )
}
