package com.yuejing.reader.feature.library

import com.yuejing.reader.core.data.InsightFailure
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException

internal enum class InsightProblem(val message: String) {
    ACCESS("访问码无效或已失效，请向服务管理员确认后重新输入。"),
    UNAVAILABLE("服务尚未开通全平台搜索。"),
    LIMITED("请求较多，请稍后再试。"),
    DAILY("今日可用额度已用完。"),
    NETWORK("无法连接服务，请检查网络连接。"),
    TIMEOUT("连接超时，请稍后重试。"),
    OTHER("服务暂时无法返回结果，请稍后重试。"),
}

internal fun insightProblem(error: Exception): InsightProblem = when (error) {
    is InsightFailure -> when (error.status) {
        401, 403 -> InsightProblem.ACCESS
        0, 404 -> InsightProblem.UNAVAILABLE
        429 -> if (error.daily) InsightProblem.DAILY else InsightProblem.LIMITED
        408, 504 -> InsightProblem.TIMEOUT
        else -> InsightProblem.OTHER
    }
    is InterruptedIOException -> InsightProblem.TIMEOUT
    is UnknownHostException, is NoRouteToHostException, is ConnectException -> InsightProblem.NETWORK
    else -> InsightProblem.OTHER
}
