package com.vidgrab.app

enum class Status { QUEUED, FETCHING, DOWNLOADING, PROCESSING, DONE, FAILED, CANCELLED }

data class DownloadItem(
    val id: String,
    val url: String,
    val audioOnly: Boolean,
    val maxHeight: Int,
    val title: String = "",
    val thumb: String? = null,
    val progress: Float = 0f,
    val status: Status = Status.QUEUED,
    val message: String = "",
    val savedUri: String? = null,
    val mime: String? = null,
) {
    val isActive: Boolean
        get() = status == Status.QUEUED || status == Status.FETCHING ||
            status == Status.DOWNLOADING || status == Status.PROCESSING
}
