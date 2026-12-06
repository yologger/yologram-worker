package link.yologram.worker.global.discord

import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DiscordConfigTest {

    private val contextRunner = ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(DiscordConfig::class.java))

    @Test
    fun `DiscordNotifier 빈은 항상 등록된다`() {
        contextRunner.run { context ->
            assertTrue(context.containsBean("discordNotifier"))
        }
    }

    @Test
    fun `봇 토큰과 채널별 설정이 바인딩된다`() {
        contextRunner
            .withPropertyValues(
                "yologram.discord.bot-token=test-bot-token",
                "yologram.discord.api-base-url=http://localhost:8080/api/v10",
                "yologram.discord.channels.tech-news.channel-id=111",
                "yologram.discord.channels.tech-news.enabled=true",
                "yologram.discord.channels.politics-news.channel-id=222",
                "yologram.discord.channels.politics-news.enabled=false",
            )
            .run { context ->
                val properties = context.getBean(DiscordProperties::class.java)
                assertEquals("test-bot-token", properties.botToken)
                assertEquals("http://localhost:8080/api/v10", properties.apiBaseUrl)
                assertEquals(2, properties.channels.size)
                assertEquals("111", properties.channels["tech-news"]!!.channelId)
                assertTrue(properties.channels["tech-news"]!!.enabled)
                assertEquals(false, properties.channels["politics-news"]!!.enabled)
            }
    }

    @Test
    fun `설정이 없으면 기본값으로 바인딩된다`() {
        contextRunner.run { context ->
            val properties = context.getBean(DiscordProperties::class.java)
            assertEquals("", properties.botToken)
            assertEquals("https://discord.com/api/v10", properties.apiBaseUrl)
            assertTrue(properties.channels.isEmpty())
        }
    }
}
