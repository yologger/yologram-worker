package link.yologram.worker.global.discord

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "yologram.discord")
data class DiscordProperties(
    // 봇(yologram) 토큰 — Parameter Store 주입. 로그에 남기지 않는다
    val botToken: String = "",
    // 채널 키 → 채널 설정 (채널 추가 = 항목 추가, 코드 변경 없음)
    val channels: Map<String, Channel> = emptyMap(),
    val apiBaseUrl: String = "https://discord.com/api/v10",
    val connectTimeoutMillis: Int = 5_000,
    val readTimeoutMillis: Long = 10_000,
    val writeTimeoutMillis: Long = 10_000,
) {
    data class Channel(
        val channelId: String = "",
        val enabled: Boolean = false,
    )
}
