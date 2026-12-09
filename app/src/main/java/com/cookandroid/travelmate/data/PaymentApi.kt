package com.cookandroid.travelmate.data

import android.util.Base64
import com.cookandroid.travelmate.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL

/**
 * 토스페이먼츠 결제 승인/취소 (테스트 키 전용).
 *
 * 원래 결제 승인은 시크릿 키를 가진 서버가 해야 한다. 대학 프로젝트라 서버 없이
 * 테스트 시크릿 키(test_sk_, 실제 돈이 오가지 않음)를 앱에서 쓴다. 실제 서비스에서는 반드시 서버로 옮길 것.
 */
class PaymentApi(
    val clientKey: String = BuildConfig.TOSS_CLIENT_KEY,
    private val secretKey: String = BuildConfig.TOSS_SECRET_KEY,
) {
    val isConfigured: Boolean get() = clientKey.isNotEmpty() && secretKey.isNotEmpty()

    data class ConfirmResult(val status: String, val receiptUrl: String, val method: String)

    /** 결제창에서 돌아온 결제를 승인한다 (결제 요청 후 10분 안에 해야 함). */
    suspend fun confirm(paymentKey: String, orderId: String, amount: Long): ConfirmResult = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("paymentKey", paymentKey)
            put("orderId", orderId)
            put("amount", amount)
        }
        val json = request("https://api.tosspayments.com/v1/payments/confirm", body.toString(), "결제 승인")
        val status = json["status"].text()
        check(status == "DONE") { "결제가 완료되지 않았어요 (상태: $status)" }
        ConfirmResult(
            status = status,
            receiptUrl = json["receipt"]?.jsonObject?.get("url").text(),
            method = json["method"].text(),
        )
    }

    /** 결제를 전액 취소한다 (예약 실패 시 환불). */
    suspend fun cancel(paymentKey: String, reason: String) = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("cancelReason", reason.take(200)) }
        request("https://api.tosspayments.com/v1/payments/$paymentKey/cancel", body.toString(), "결제 취소")
        Unit
    }

    private fun request(url: String, json: String, what: String): JsonObject {
        check(isConfigured) { "토스페이먼츠 테스트 키가 없어요. local.properties에 TOSS_CLIENT_KEY와 TOSS_SECRET_KEY를 넣어 주세요." }
        val auth = Base64.encodeToString("$secretKey:".toByteArray(), Base64.NO_WRAP)
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Authorization", "Basic $auth")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { it.write(json.toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val parsed = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            if (code !in 200..299) {
                val message = parsed?.get("message").text().ifEmpty { "HTTP $code" }
                error("$what 실패: $message")
            }
            return parsed ?: error("$what 결과를 읽지 못했어요.")
        } finally {
            conn.disconnect()
        }
    }

    private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
}
