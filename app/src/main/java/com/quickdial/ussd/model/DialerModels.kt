package com.quickdial.ussd.model

import com.google.gson.annotations.SerializedName
import java.util.UUID

enum class DialerType {
    DIRECT,
    MULTI_STEP
}

enum class StepMode {
    AUTO_TEXT,
    AUTO_SAVED_PIN,
    MANUAL_POPUP
}

enum class ExtractDirection {
    AFTER,
    BEFORE
}

data class ReplyStep(
    val mode: StepMode = StepMode.AUTO_TEXT,
    val value: String = ""
)

data class DialerProfile(
    val id: String = UUID.randomUUID().toString(),
    var name: String = "",
    var code: String = "",
    var type: DialerType = DialerType.DIRECT,
    var steps: MutableList<ReplyStep> = mutableListOf(),
    var simSlot: Int = 0, // 0 = Default, 1 = SIM 1, 2 = SIM 2
    var includeInAutoAll: Boolean = true,
    var useExtractor: Boolean = false,
    var anchorWord: String = "",
    var extractDirection: ExtractDirection = ExtractDirection.AFTER,
    @SerializedName(value = "wordCount", alternate = ["wordIndex"])
    var wordCount: Int = 1,
    var lastMessage: String = "",
    var lastCheckedAt: String = ""
)
