package com.yuejing.reader.core.model

enum class SourceCheckStatus {
    UNCHECKED,
    UNSUPPORTED,
    OK,
    PARTIAL,
    TEMPORARY,
    RESTRICTED,
    SUSPECT,
    INVALID,
}

enum class SourceCheckStep {
    PREPARE,
    SEARCH,
    DETAIL,
    TOC,
    CONTENT,
}

enum class SourceCheckErrorCode {
    UNSUPPORTED_TYPE,
    INVALID_JSON,
    MISSING_RULE,
    INVALID_URL,
    SEARCH_ENTRY_NOT_FOUND,
    HTTP_NOT_FOUND,
    HTTP_BLOCKED,
    HTTP_AUTH,
    HTTP_SERVER_ERROR,
    HTTP_OTHER,
    CAPTCHA_OR_VERIFY,
    NETWORK_TIMEOUT,
    NETWORK_ERROR,
    JS_ERROR,
    SEARCH_EMPTY,
    TOC_EMPTY,
    CONTENT_EMPTY,
    UNKNOWN,
}

data class SourceCheckInfo(
    val status: SourceCheckStatus,
    val failedStep: SourceCheckStep? = null,
    val errorCode: SourceCheckErrorCode? = null,
    val errorMessage: String? = null,
    val searchLatencyMs: Long? = null,
    val totalLatencyMs: Long? = null,
    val failureCount: Int = 0,
    val checkedAt: Long? = null,
    val recentStatuses: List<SourceCheckStatus> = emptyList(),
) {
    val isAbnormal: Boolean
        get() = status == SourceCheckStatus.TEMPORARY || status == SourceCheckStatus.RESTRICTED ||
            status == SourceCheckStatus.PARTIAL ||
            status == SourceCheckStatus.SUSPECT ||
            status == SourceCheckStatus.INVALID

    val canDisableAsInvalid: Boolean
        get() = status == SourceCheckStatus.INVALID
}

data class BookSourceItem(
    val id: String,
    val name: String,
    val url: String,
    val group: String?,
    val enabled: Boolean,
    val supported: Boolean,
    val hasJs: Boolean,
    val subscriptionId: String?,
    val weight: Int,
    val checkInfo: SourceCheckInfo = SourceCheckInfo(
        status = if (supported) SourceCheckStatus.UNCHECKED else SourceCheckStatus.UNSUPPORTED,
    ),
)

data class SourceSubscription(
    val id: String,
    val name: String,
    val url: String,
    val lastFetchedAt: Long?,
    val sourceCount: Int,
)

data class SourceImportResult(val added: Int, val updated: Int, val invalid: Int, val removed: Int = 0)
