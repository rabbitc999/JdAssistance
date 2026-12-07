package com.rabbitc.jdassistance.ai.provider

/** 统一错误分类；402 余额不足不重试，网络错误有限重试。 */
sealed class AiException(message: String) : Exception(message) {
    class BadRequest(message: String) : AiException(message)
    class Auth(message: String) : AiException(message)
    class Balance(message: String) : AiException(message)
    class Timeout(message: String) : AiException(message)
    class TooLarge(message: String) : AiException(message)
    class Unprocessable(message: String) : AiException(message)
    class RateLimited(message: String) : AiException(message)
    class Server(message: String) : AiException(message)
    class Network(message: String) : AiException(message)
    class EmptyReply(message: String) : AiException(message)
    class Config(message: String) : AiException(message)

    val retryable: Boolean get() = this is Timeout || this is RateLimited || this is Server || this is Network
}

fun classifyHttpError(code: Int, body: String = ""): AiException {
    val hint = body.take(200)
    return when (code) {
        400 -> AiException.BadRequest("请求格式错误（400）：$hint")
        401 -> AiException.Auth("认证失败（401）：检查 API Key")
        402 -> AiException.Balance("余额不足（402）：请先充值，不会自动重试")
        403 -> AiException.Auth("没有权限（403）：检查 Key 的可用范围")
        408 -> AiException.Timeout("请求超时（408）")
        413 -> AiException.TooLarge("请求过大（413）：减少历史轮数或简历片段")
        422 -> AiException.Unprocessable("参数不被接受（422）：$hint")
        429 -> AiException.RateLimited("请求过于频繁（429）：稍后再试")
        in 500..599 -> AiException.Server("服务暂时不可用（$code）")
        else -> AiException.Network("请求失败（$code）")
    }
}
