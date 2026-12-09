package com.cookandroid.travelmate.ui.booking

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.os.Message
import android.util.Log
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject

/** 결제창 결과. */
sealed interface PaymentOutcome {
    data class Success(val paymentKey: String, val orderId: String, val amount: Long) : PaymentOutcome
    data class Failure(val code: String, val message: String) : PaymentOutcome
}

/** 결제창 요청 내용. orderId는 영문/숫자/-/_ 6~64자, customerKey는 22자 이상. */
data class PaymentRequest(
    val clientKey: String,
    val customerKey: String,
    val orderId: String,
    val orderName: String,
    val amount: Long,
    val customerEmail: String,
    val customerName: String,
)

// 결제 후 돌아올 주소. 실제로 접속하지 않고 앱이 가로챈다. 토스가 .local 같은 주소는 거절해서
// 테스트용으로 예약된 example.com 도메인을 쓴다.
private const val TAG = "TossPayment"
private const val BASE = "https://travelmate.example.com"
private const val SUCCESS_URL = "$BASE/success"
private const val FAIL_URL = "$BASE/fail"

/**
 * 토스페이먼츠 결제창(JavaScript SDK v2)을 WebView로 띄운다.
 * 결제가 끝나면 successUrl/failUrl로 이동하는데, 그 주소를 가로채서 결과를 앱으로 넘긴다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TossPaymentScreen(request: PaymentRequest, onResult: (PaymentOutcome) -> Unit) {
    val cancel = { onResult(PaymentOutcome.Failure("USER_CANCEL", "결제를 취소했어요.")) }
    // 카드사 인증 화면이 새 창(팝업)으로 열리면 여기에 쌓아 두고, 뒤로 가기로 하나씩 닫는다.
    val popups = remember { mutableStateListOf<WebView>() }
    var container by remember { mutableStateOf<FrameLayout?>(null) }

    fun closeTopPopup() {
        val top = popups.removeLastOrNull() ?: return
        container?.removeView(top)
        top.destroy()
    }
    BackHandler { if (popups.isNotEmpty()) closeTopPopup() else cancel() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("결제 (테스트)") },
                navigationIcon = { TextButton(onClick = cancel) { Text("취소") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    var done = false
                    /** 성공/실패 주소면 결과를 한 번만 넘기고 true. */
                    fun handleResultUrl(url: Uri): Boolean {
                        val text = url.toString()
                        val outcome = when {
                            text.startsWith(SUCCESS_URL) -> PaymentOutcome.Success(
                                paymentKey = url.getQueryParameter("paymentKey").orEmpty(),
                                orderId = url.getQueryParameter("orderId").orEmpty(),
                                amount = url.getQueryParameter("amount")?.toLongOrNull() ?: -1,
                            )
                            text.startsWith(FAIL_URL) -> PaymentOutcome.Failure(
                                code = url.getQueryParameter("code").orEmpty(),
                                message = url.getQueryParameter("message") ?: "결제에 실패했어요.",
                            )
                            else -> return false
                        }
                        Log.d(TAG, "result url: $text")
                        if (!done) {
                            done = true
                            onResult(outcome)
                        }
                        return true
                    }

                    val frame = FrameLayout(context)
                    container = frame

                    /** 결제창과 카드사 팝업 창에 똑같이 쓰는 설정. */
                    fun WebView.setUpForPayment() {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // 카드사 인증 화면은 window.open으로 새 창을 여는 경우가 많다.
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportMultipleWindows(true)
                        // 일부 카드사 화면은 http 리소스를 섞어 쓴다.
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        CookieManager.getInstance().apply {
                            setAcceptCookie(true)
                            setAcceptThirdPartyCookies(this@setUpForPayment, true)
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                                val url = req.url
                                Log.d(TAG, "navigate: ${url.toString().take(150)}")
                                if (handleResultUrl(url)) return true
                                if (url.scheme == "http" || url.scheme == "https") return false
                                // 카드사·간편결제 앱 호출 (intent://, ispmobile:// 등)
                                openExternalApp(view, url.toString())
                                return true
                            }

                            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                // 리다이렉트가 위에서 걸러지지 않은 경우를 위한 안전장치
                                if (handleResultUrl(Uri.parse(url))) view.stopLoading()
                                else super.onPageStarted(view, url, favicon)
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                                Log.d(TAG, "console: ${m.message()} (${m.sourceId().take(100)}:${m.lineNumber()})")
                                return true
                            }

                            // 새 창(팝업) 요청: 새 WebView를 만들어 결제창 위에 겹쳐 보여 준다.
                            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                                Log.d(TAG, "popup opened")
                                val popup = WebView(view.context)
                                popup.setUpForPayment()
                                popup.setBackgroundColor(Color.WHITE)
                                frame.addView(popup, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                                popups.add(popup)
                                (resultMsg.obj as WebView.WebViewTransport).webView = popup
                                resultMsg.sendToTarget()
                                return true
                            }

                            // 팝업이 스스로 닫히면(window.close) 화면에서 뺀다.
                            override fun onCloseWindow(window: WebView) {
                                Log.d(TAG, "popup closed")
                                popups.remove(window)
                                frame.removeView(window)
                                window.destroy()
                            }
                        }
                    }

                    val main = WebView(context)
                    main.setUpForPayment()
                    frame.addView(main, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                    main.loadDataWithBaseURL(BASE, paymentHtml(request), "text/html", "UTF-8", null)
                    frame
                },
            )
        }
    }
}

private fun openExternalApp(view: WebView, url: String) {
    val context = view.context
    try {
        val intent = if (url.startsWith("intent:")) {
            Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // 앱이 없으면 대체 주소(fallback)로 가고, 그것도 없으면 Play 스토어로 보내는 대신 안내만 한다.
            // (테스트용 에뮬레이터에는 카드사·간편결제 앱이 없어서 스토어로 가면 결제가 멈춘다.)
            val fallback = intent.getStringExtra("browser_fallback_url")
            if (fallback != null) {
                view.loadUrl(fallback)
            } else {
                android.widget.Toast.makeText(
                    context,
                    "이 단계는 휴대폰에 카드사 앱이나 백신 앱이 있어야 해요. 에뮬레이터라면 결제창을 닫고 '결제창 건너뛰고 발권 (개발용)'을 써 주세요.",
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }
        }
    } catch (_: Exception) {
        // 열 수 없는 주소는 무시
    }
}

/** 결제창을 여는 HTML. 값은 JSON으로 넣어 스크립트 문법이 깨지지 않게 한다. */
private fun paymentHtml(r: PaymentRequest): String {
    val params = JSONObject()
        .put("method", "CARD")
        .put("amount", JSONObject().put("currency", "KRW").put("value", r.amount))
        .put("orderId", r.orderId)
        .put("orderName", r.orderName.take(100))
        .put("successUrl", SUCCESS_URL)
        .put("failUrl", FAIL_URL)
        .put("customerEmail", r.customerEmail.take(100))
        .put("customerName", r.customerName.take(100))
    val clientKey = JSONObject.quote(r.clientKey)
    val customerKey = JSONObject.quote(r.customerKey)
    return """
        <!DOCTYPE html>
        <html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1" />
        <script src="https://js.tosspayments.com/v2/standard"></script>
        </head>
        <body style="font-family:sans-serif;padding:24px">
        <p id="msg">결제창을 여는 중…</p>
        <script>
          (async function () {
            try {
              const tossPayments = TossPayments($clientKey);
              const payment = tossPayments.payment({ customerKey: $customerKey });
              await payment.requestPayment($params);
            } catch (e) {
              console.log("requestPayment error: " + (e.code || "") + " / " + (e.message || e) + " / " + JSON.stringify(e));
              const code = encodeURIComponent(e.code || "SCRIPT_ERROR");
              const message = encodeURIComponent(e.message || String(e));
              location.href = "$FAIL_URL?code=" + code + "&message=" + message;
            }
          })();
        </script>
        </body></html>
    """.trimIndent()
}
