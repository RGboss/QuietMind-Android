package com.aivoice.copilot.data.remote

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

class ApiProvider {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .addInterceptor(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
        .build()

    @Volatile
    private var cachedUrl: String? = null

    @Volatile
    private var cachedApi: CopilotApi? = null

    @Synchronized
    fun api(rawBaseUrl: String): CopilotApi {
        val baseUrl = normalizeBaseUrl(rawBaseUrl)
        val existing = cachedApi
        if (existing != null && cachedUrl == baseUrl) return existing
        val created = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(CopilotApi::class.java)
        cachedUrl = baseUrl
        cachedApi = created
        return created
    }

    companion object {
        fun normalizeBaseUrl(raw: String): String {
            var url = raw.trim().ifBlank { "http://127.0.0.1:8004" }
            if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                url = "http://$url"
            }
            return if (url.endsWith("/")) url else "$url/"
        }

        fun isValidBaseUrl(raw: String): Boolean {
            val normalized = normalizeBaseUrl(raw)
            val withoutScheme = normalized.substringAfter("://")
            val hostPort = withoutScheme.substringBefore("/")
            val host = hostPort.substringBefore(":")
            return host.isNotBlank() && !host.contains(" ")
        }
    }
}
