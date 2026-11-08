package io.github.offlineglass.hook.adapters.bilibili

/** Dedicated under-player slots from the host resource table, never generic ad/text matches. */
internal object BilibiliPlaybackAdContract {
    fun isActivity(name: String) = name in setOf(
        "com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity",
        "com.bilibili.ship.theseus.playlist.UnitedPlaylistActivity",
    )

    fun isLayout(name: String) = name in setOf(
        "bili_ad_under_player_container_view",
        "bili_ad_videodetail_underplayer_banner",
    )

    fun isContainer(name: String) = name == "underplayer_container"
}
