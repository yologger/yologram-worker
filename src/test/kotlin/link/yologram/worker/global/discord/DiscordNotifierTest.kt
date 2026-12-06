package link.yologram.worker.global.discord

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.mock.http.client.reactive.MockClientHttpRequest
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFunction
import org.springframework.web.reactive.function.client.ExchangeStrategies
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiscordNotifierTest {

    private val objectMapper = ObjectMapper()

    private val properties = DiscordProperties(
        botToken = "test-bot-token",
        apiBaseUrl = "https://discord.example.com/api/v10",
        channels = mapOf(
            "tech-news" to DiscordProperties.Channel(channelId = "111", enabled = true),
            "disabled-channel" to DiscordProperties.Channel(channelId = "222", enabled = false),
            "no-id-channel" to DiscordProperties.Channel(channelId = "", enabled = true),
        )
    )

    /** 발송된 요청을 (method, url, Authorization, body JSON) 형태로 기록 */
    private data class CapturedRequest(val method: HttpMethod, val url: String, val authorization: String?, val body: String)

    private fun capture(request: ClientRequest): CapturedRequest {
        val mockRequest = MockClientHttpRequest(request.method(), request.url())
        request.writeTo(mockRequest, ExchangeStrategies.withDefaults()).block()
        return CapturedRequest(
            method = request.method(),
            url = request.url().toString(),
            authorization = request.headers().getFirst(HttpHeaders.AUTHORIZATION),
            body = mockRequest.bodyAsString.block() ?: "",
        )
    }

    private fun notifierCapturing(
        captured: MutableList<CapturedRequest>,
        props: DiscordProperties = properties,
        status: HttpStatus = HttpStatus.OK,
    ): DiscordNotifier {
        val exchange = ExchangeFunction { request ->
            captured.add(capture(request))
            Mono.just(ClientResponse.create(status).build())
        }
        return DiscordNotifier(WebClient.builder().exchangeFunction(exchange).build(), props)
    }

    private fun notifierCountingRequests(counter: AtomicInteger, props: DiscordProperties = properties): DiscordNotifier {
        val exchange = ExchangeFunction {
            counter.incrementAndGet()
            Mono.just(ClientResponse.create(HttpStatus.OK).build())
        }
        return DiscordNotifier(WebClient.builder().exchangeFunction(exchange).build(), props)
    }

    @Test
    fun `메시지를 봇 API 채널 메시지 경로로 Authorization 헤더와 함께 발송한다`() {
        val captured = CopyOnWriteArrayList<CapturedRequest>()

        notifierCapturing(captured).send("tech-news", "새 테크 뉴스 1건")

        assertEquals(1, captured.size)
        val request = captured.single()
        assertEquals(HttpMethod.POST, request.method)
        assertEquals("https://discord.example.com/api/v10/channels/111/messages", request.url)
        assertEquals("Bot test-bot-token", request.authorization)
        assertEquals(objectMapper.readTree("""{"content":"새 테크 뉴스 1건"}"""), objectMapper.readTree(request.body))
    }

    @Test
    fun `api-base-url 끝 슬래시가 있어도 경로가 중복되지 않는다`() {
        val captured = CopyOnWriteArrayList<CapturedRequest>()

        notifierCapturing(captured, properties.copy(apiBaseUrl = "https://discord.example.com/api/v10/"))
            .send("tech-news", "메시지")

        assertEquals("https://discord.example.com/api/v10/channels/111/messages", captured.single().url)
    }

    @Test
    fun `api-base-url 기본값은 Discord API v10이다`() {
        assertEquals("https://discord.com/api/v10", DiscordProperties().apiBaseUrl)
    }

    @Test
    fun `빈 메시지는 발송하지 않는다`() {
        val counter = AtomicInteger()

        notifierCountingRequests(counter).send("tech-news", "  ")

        assertEquals(0, counter.get())
    }

    @Test
    fun `2000자 초과 메시지는 분할 발송하고 각 요청의 content가 한도 이내다`() {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        val content = (1..300).joinToString("\n") { "라인 $it - 0123456789" } // 2,000자 훌쩍 초과

        notifierCapturing(captured).send("tech-news", content)

        val expectedChunks = DiscordNotifier.splitMessage(content)
        assertTrue(expectedChunks.size >= 2)
        assertEquals(expectedChunks.size, captured.size)
        assertTrue(captured.all { it.url == "https://discord.example.com/api/v10/channels/111/messages" })
        assertTrue(captured.all { it.authorization == "Bot test-bot-token" })
    }

    @Test
    fun `발송 실패해도 예외를 전파하지 않는다`() {
        val exchange = ExchangeFunction { Mono.error(RuntimeException("connection refused")) }
        val notifier = DiscordNotifier(WebClient.builder().exchangeFunction(exchange).build(), properties)

        notifier.send("tech-news", "실패해도 안전") // 예외 없이 통과하면 성공
    }

    @Test
    fun `Discord가 4xx 응답해도 예외를 전파하지 않는다`() {
        val captured = CopyOnWriteArrayList<CapturedRequest>()

        notifierCapturing(captured, status = HttpStatus.FORBIDDEN).send("tech-news", "권한 없음") // 예외 없이 통과하면 성공

        assertEquals(1, captured.size)
    }

    @Test
    fun `미등록 채널이면 발송하지 않는다`() {
        val counter = AtomicInteger()

        notifierCountingRequests(counter).send("politics", "미등록 채널")

        assertEquals(0, counter.get())
    }

    @Test
    fun `비활성(enabled=false) 채널이면 발송하지 않는다`() {
        val counter = AtomicInteger()

        notifierCountingRequests(counter).send("disabled-channel", "비활성 채널")

        assertEquals(0, counter.get())
    }

    @Test
    fun `활성 채널이어도 channel-id가 없으면 발송하지 않는다`() {
        val counter = AtomicInteger()

        notifierCountingRequests(counter).send("no-id-channel", "채널 ID 없음")

        assertEquals(0, counter.get())
    }

    @Test
    fun `bot-token이 없으면 발송하지 않는다`() {
        val counter = AtomicInteger()

        notifierCountingRequests(counter, properties.copy(botToken = "")).send("tech-news", "토큰 없음")

        assertEquals(0, counter.get())
    }

    @Test
    fun `embed를 봇 API로 1회 발송한다`() {
        val captured = CopyOnWriteArrayList<CapturedRequest>()

        notifierCapturing(captured).sendEmbed(
            channel = "tech-news",
            title = "코루틴 딥다이브",
            url = "https://tech.example.com/posts/1",
            description = "요약 내용",
            sourceName = "테크 블로그",
        )

        assertEquals(1, captured.size)
        val request = captured.single()
        assertEquals("https://discord.example.com/api/v10/channels/111/messages", request.url)
        assertEquals("Bot test-bot-token", request.authorization)
        assertEquals(
            objectMapper.readTree(
                """{"content":"📨 **테크 블로그**","embeds":[{"title":"코루틴 딥다이브","url":"https://tech.example.com/posts/1","description":"요약 내용","color":40447}]}"""
            ),
            objectMapper.readTree(request.body),
        )
    }

    @Test
    fun `embed 발송 실패해도 예외를 전파하지 않는다`() {
        val exchange = ExchangeFunction { Mono.error(RuntimeException("connection refused")) }
        val notifier = DiscordNotifier(WebClient.builder().exchangeFunction(exchange).build(), properties)

        notifier.sendEmbed(channel = "tech-news", title = "t", url = "https://a/1", description = "d") // 예외 없이 통과하면 성공
    }

    @Test
    fun `splitMessage는 2000자 이하면 그대로 반환한다`() {
        val chunks = DiscordNotifier.splitMessage("짧은 메시지")

        assertEquals(listOf("짧은 메시지"), chunks)
    }

    @Test
    fun `splitMessage는 줄 단위로 분할하며 각 청크가 한도를 넘지 않는다`() {
        val content = (1..300).joinToString("\n") { "라인 $it - 0123456789" }

        val chunks = DiscordNotifier.splitMessage(content)

        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.length <= DiscordNotifier.MAX_CONTENT_LENGTH })
        // 내용 유실 없음 (개행 재조합하면 원본과 동일)
        assertEquals(content, chunks.joinToString("\n"))
    }

    @Test
    fun `splitMessage는 한 줄이 한도를 넘으면 그 줄을 절단한다`() {
        val longLine = "a".repeat(DiscordNotifier.MAX_CONTENT_LENGTH + 500)

        val chunks = DiscordNotifier.splitMessage(longLine)

        assertTrue(chunks.all { it.length <= DiscordNotifier.MAX_CONTENT_LENGTH })
    }
}
