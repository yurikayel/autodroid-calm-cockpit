package com.example.autodroid.core.media

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.example.autodroid.domain.model.RadioStation

internal fun RadioStation.toMediaItem(): MediaItem {
    val uri = streamUrl.toUri()
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(uri)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(name)
                .setArtist(genre)
                .setStation(name)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                .build()
        )
        .build()
}

/**
 * Resolves items sent by a controller against the trusted [catalog] by `mediaId` only.
 * Any URI the controller supplied is ignored (it could be `file://`/`content://` or an arbitrary
 * host); items whose id is not in the catalog are dropped.
 */
internal fun resolveMediaItems(items: List<MediaItem>, catalog: List<RadioStation>): List<MediaItem> {
    val byId = catalog.associateBy { it.id }
    return items.mapNotNull { item -> byId[item.mediaId]?.toMediaItem() }
}
