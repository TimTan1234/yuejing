package com.yuejing.reader.core.designsystem.component

import android.content.Context
import com.yuejing.reader.core.designsystem.R
import java.io.FileNotFoundException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException

// 只保留应用已知的业务提示。书源脚本和网络异常可能包含地址、请求参数和堆栈。
private val knownMessages = setOf(
    "目录为空", "书籍不存在", "章节不存在", "章节地址缺失", "正文为空", "书名或作者不一致",
    "书源已被删除或停用", "书源响应超时", "无法读取文件", "订阅不存在", "订阅内容无有效书源", "网址无效",
    "不是有效的书源 JSON", "导入书源失败：不是有效的书源 JSON", "网络连接失败",
    "无法写入文件", "不是有效的阅境备份文件", "备份来自更新版本的阅境，请先升级",
)

internal fun Throwable.errorResource(): Int {
    for (error in generateSequence(this) { it.cause }.take(8)) {
        when (error) {
            is SocketTimeoutException, is TimeoutException -> return R.string.yj_timeout
            is SSLException -> return R.string.yj_tls
            is SocketException, is UnknownHostException -> return R.string.yj_network
            is SecurityException -> return R.string.yj_permission
            is FileNotFoundException -> return R.string.yj_file
        }
    }
    return if (this is IllegalArgumentException) R.string.yj_format else R.string.yj_failed
}

fun Throwable.userMessage(context: Context): String {
    val resource = errorResource()
    if (resource == R.string.yj_failed || resource == R.string.yj_format) {
        message?.takeIf { it in knownMessages }?.let { return it }
    }
    return context.getString(resource)
}
