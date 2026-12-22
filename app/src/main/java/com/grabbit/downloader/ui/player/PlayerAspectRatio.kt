package com.grabbit.downloader.ui.player

enum class PlayerAspectRatio(val label: String, val value: Float) {
    PORTRAIT_9_16("9:16", 9f / 16f),
    PORTRAIT_4_5("4:5", 4f / 5f),
    SQUARE("1:1", 1f),
    CLASSIC_4_3("4:3", 4f / 3f),
    WIDE_16_9("16:9", 16f / 9f),
    ;

    companion object {
        val DEFAULT = PORTRAIT_9_16
    }
}
