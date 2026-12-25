package io.github.becomeillusory.fanqiemusic.smb

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 把连接/保存时遇到的错误翻译成人话：先说发生了什么，再说下一步怎么办。 */
object SmbErrors {

    data class HumanError(val message: String, val detail: String)

    fun map(error: Throwable): HumanError {
        val detail = buildString {
            var e: Throwable? = error
            var depth = 0
            while (e != null && depth < 4) {
                if (depth > 0) append(" ← ")
                append(e.javaClass.simpleName)
                e.message?.takeIf { it.isNotBlank() }?.let { append(": ").append(it.take(200)) }
                e = e.cause
                depth++
            }
        }
        val text = detail.uppercase()
        val message = when {
            error is UnknownHostException || "UNKNOWNHOST" in text ->
                "找不到这个地址，请检查飞牛的地址有没有填错"
            error is SocketTimeoutException || "TIMED OUT" in text || "TIMEOUT" in text ->
                "连不上飞牛，请检查手机和飞牛是不是连在同一个 Wi-Fi，飞牛有没有开机"
            error is ConnectException || error is NoRouteToHostException ||
                "CONNECTION REFUSED" in text || "UNREACHABLE" in text ->
                "连不上飞牛，请检查手机和飞牛是不是连在同一个 Wi-Fi，飞牛的共享有没有打开"
            "STATUS_LOGON_FAILURE" in text || "STATUS_WRONG_PASSWORD" in text ||
                "STATUS_ACCOUNT_DISABLED" in text || "AUTHENTICATION" in text ->
                "账号或密码不对，请重新填写飞牛的账号和密码"
            "STATUS_BAD_NETWORK_NAME" in text || "STATUS_NETWORK_NAME_DELETED" in text ->
                "找不到这个共享文件夹，请在飞牛的共享设置里确认名字有没有填对"
            "STATUS_ACCESS_DENIED" in text || "STATUS_PRIVILEGE_NOT_HELD" in text ->
                "这个账号没有往这个文件夹里存东西的权限，请在飞牛里给它开写入权限"
            "STATUS_OBJECT_NAME_NOT_FOUND" in text || "STATUS_OBJECT_PATH_NOT_FOUND" in text ||
                "STATUS_NO_SUCH_FILE" in text ->
                "保存的文件夹找不到了，请重新选择一个保存文件夹"
            "STATUS_DISK_FULL" in text || "STATUS_QUOTA_EXCEEDED" in text ->
                "飞牛的存储空间满了，清理一些空间后再试"
            "STATUS_FILE_LOCK_CONFLICT" in text || "STATUS_SHARING_VIOLATION" in text ->
                "这个文件正被其他程序占用，稍后再试一次"
            else ->
                "保存时出了点问题，请检查网络后再试一次"
        }
        return HumanError(message, detail)
    }
}
