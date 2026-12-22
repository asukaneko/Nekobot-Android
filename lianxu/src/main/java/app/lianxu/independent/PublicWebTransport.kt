package app.lianxu.independent

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okio.BufferedSink
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** The DNS answers checked here are the addresses OkHttp connects to, including on redirects. */
internal object PublicWeb {
    fun url(text: String): HttpUrl {
        val url = text.toHttpUrlOrNull() ?: throw IOException("请输入完整的公开 HTTPS 地址")
        val host = url.host
        if (text.length > 2048 || !url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            host.endsWith('.') || host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host.endsWith(".home.arpa") || (!host.contains('.') && !host.contains(':')))
            throw IOException("仅支持公开 HTTPS 地址")
        if (':' in host || host.all { it.isDigit() || it == '.' }) {
            if (!publicAddress(InetAddress.getByName(host))) throw IOException("不能访问本地或保留地址")
        }
        return url
    }

    fun publicAddress(address: InetAddress): Boolean {
        val bytes = address.address.map { it.toInt() and 255 }
        if (bytes.size == 16) {
            // Only global unicast; exclude protocol assignments, transition tunnels and documentation.
            return bytes[0] in 0x20..0x3f && !(bytes[0] == 0x20 &&
                (bytes[1] == 2 || bytes[1] == 1 && (bytes[2] <= 1 || bytes[2] == 0xd && bytes[3] == 0xb8))) &&
                !(bytes[0] == 0x3f && bytes[1] == 0xff && bytes[2] < 0x10)
        }
        if (bytes.size != 4) return false
        val (a,b,c) = bytes
        return a in 1..223 && a != 10 && a != 127 && !(a == 100 && b in 64..127) &&
            !(a == 169 && b == 254) && !(a == 172 && b in 16..31) &&
            !(a == 192 && (b == 168 || b == 0 && c in listOf(0,2) || b == 88 && c == 99)) &&
            !(a == 198 && (b in 18..19 || b == 51 && c == 100)) && !(a == 203 && b == 0 && c == 113)
    }

    /**
     * RFC 2544 的 198.18.0.0/15 是主流代理 TUN 模式（Clash/Mihomo/sing-box）分配 Fake-IP 的默认段。
     * 域名经过 VPN 解析时只会拿到这类地址，连接由本地 TUN 接管，因此按域名放行；字面 IP 仍在 [url] 阶段被拒。
     */
    fun vpnFakeIpv4(address: InetAddress): Boolean {
        val bytes = address.address
        return bytes.size == 4 && (bytes[0].toInt() and 255) == 198 &&
            (bytes[1].toInt() and 255) in 18..19
    }

    /** IPv6 Fake-IP 常用 ULA 段 fc00::/7 伴生返回；单独出现时仍按保留地址处理。 */
    fun isIpv6Ula(address: InetAddress): Boolean {
        val bytes = address.address
        return bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc
    }

    fun publicDns(resolver: Dns = Dns.SYSTEM): Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = resolver.lookup(hostname)
            val fakeIp = addresses.any(::vpnFakeIpv4)
            // 混进回环、内网、链路本地等记录就是重绑定攻击：一律整条拒绝，绝不只挑「看起来公网」的那个。
            val dangerous = addresses.any { address ->
                !publicAddress(address) && !vpnFakeIpv4(address) && !(fakeIp && isIpv6Ula(address))
            }
            val allowed = addresses.filter { publicAddress(it) || vpnFakeIpv4(it) }
            if (dangerous || allowed.isEmpty()) {
                // 只记域名与数量，不写 URL 查询串、密钥或解析结果。
                Diagnostics.event("public_web.dns_denied", mapOf("host" to hostname.take(128), "count" to addresses.size))
                throw PublicAddressDenied()
            }
            return allowed
        }
    }
}

internal class PublicAddressDenied : java.net.UnknownHostException("不能访问本地或保留地址")

internal enum class RequestSafety { ReadOnly, MayCharge, SingleAttempt }

private fun interruptedRead(e: IOException): Boolean =
    e is java.net.SocketException || e is java.io.InterruptedIOException || e is java.io.EOFException ||
        (e is java.net.ProtocolException && e.message?.contains("unexpected end of stream",ignoreCase=true)==true)

/** Short-lived responses, no cookies, implicit redirects, auth or transparent retries. */
internal class PublicWebTransport(internal val client: OkHttpClient = OkHttpClient.Builder()
    .proxy(Proxy.NO_PROXY).dns(PublicWeb.publicDns()).followRedirects(false).followSslRedirects(false)
    .retryOnConnectionFailure(false).protocols(listOf(Protocol.HTTP_1_1))
    .callTimeout(25, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).connectTimeout(8, TimeUnit.SECONDS).build()) {

    suspend fun <T> use(request: Request, safety: RequestSafety = RequestSafety.SingleAttempt, block: suspend (Response) -> T): T = withContext(Dispatchers.IO) {
        val started = AtomicBoolean(false)
        // Distinguish a failed connection from an ambiguous outcome after sending a paid POST.
        val call = client.newBuilder().eventListener(object : EventListener() {
            override fun requestHeadersStart(call: Call) { started.set(true) }
        }).build().newCall(request)
        coroutineScope {
            val guard = launch(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                val response = try { call.execute() } catch (e: IOException) {
                    if (e is PublicAddressDenied) throw e
                    if (!started.get() && (e is java.net.ConnectException || e is java.net.SocketTimeoutException || e is java.net.UnknownHostException))
                        throw ResearchTransportFailure("网络暂时未连接")
                    if (safety == RequestSafety.ReadOnly && interruptedRead(e))
                        throw ResearchTransportFailure("读取网页时连接中断")
                    if (safety == RequestSafety.MayCharge && started.get()) throw ResearchUncertainRequest()
                    throw IOException("请求未完成，请检查网络或服务")
                }
                response.use {
                    if (safety == RequestSafety.ReadOnly && it.code in setOf(500,502,503,504)) throw ResearchTransportFailure("服务暂时未响应")
                    if (safety == RequestSafety.MayCharge && it.code in setOf(500,502,503,504)) throw ResearchUncertainRequest()
                    block(it)
                }
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (safety == RequestSafety.ReadOnly && interruptedRead(e))
                    throw ResearchTransportFailure("读取网页时连接中断")
                if (safety == RequestSafety.MayCharge && started.get() && interruptedRead(e))
                    throw ResearchUncertainRequest()
                throw e
            } finally { guard.cancel() }
        }
    }

    companion object {
        fun json(text: String): RequestBody = object : RequestBody() {
            private val bytes = text.toByteArray(Charsets.UTF_8)
            override fun contentType() = "application/json; charset=utf-8".toMediaType()
            override fun contentLength() = bytes.size.toLong()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) { sink.write(bytes) }
        }

        fun bytes(response: Response, limit: Long): ByteArray {
            val body = response.body ?: throw IOException("返回内容为空")
            val source = body.source()
            if (body.contentLength() > limit || source.request(limit + 1)) throw IOException("返回内容超过大小限制")
            return source.readByteArray()
        }
        fun requireSuccess(response: Response) {
            if (!response.isSuccessful) throw IOException(when(response.code) {
                401,403 -> "访问被拒绝，请检查授权或额度"
                429 -> "请求受限，请稍后手动再试"
                else -> "服务返回 HTTP "+response.code
            })
        }
    }
}
