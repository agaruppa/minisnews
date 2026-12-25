package io.github.agaruppa.minisnews.net

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Один OkHttp-клиент на приложение (4.1): пул 8 параллельных загрузок, таймауты
 * connect 10 с / read 20 с / call 30 с, gzip и редиректы — штатно.
 *
 * gzip: OkHttp сам добавляет `Accept-Encoding: gzip` и прозрачно распаковывает ответ,
 * поэтому в коде никаких ручных обёрток нет.
 */
object HttpClient {

    const val USER_AGENT = "MinisNews/0.1.0 (Android; +https://github.com/agaruppa/minisnews)"

    /** Размер пула параллельных загрузок каналов (4.1). */
    const val MAX_PARALLEL = 8

    fun create(): OkHttpClient = OkHttpClient.Builder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = MAX_PARALLEL
                maxRequestsPerHost = 4
            }
        )
        .connectionPool(ConnectionPool(MAX_PARALLEL, 5, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()
}
