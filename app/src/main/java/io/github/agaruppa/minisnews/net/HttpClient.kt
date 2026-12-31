package io.github.agaruppa.minisnews.net

import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Один OkHttp-клиент на приложение (4.1): пул 8 параллельных загрузок, таймауты
 * connect 10 с / read 20 с / call 30 с, gzip, сессионные куки и редиректы — штатно.
 *
 * gzip: OkHttp сам добавляет `Accept-Encoding: gzip` и прозрачно распаковывает ответ,
 * поэтому в коде никаких ручных обёрток нет.
 */
object HttpClient {

    const val USER_AGENT = "MinisNews/0.1.12 (Android; +https://github.com/agaruppa/minisnews)"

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
        .cookieJar(InMemoryCookieJar())
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()
}

/**
 * Ограниченное потокобезопасное хранилище сессионных кук в памяти (RFC 6265):
 * нужно для сайтов с обычным сессионным/региональным редиректом (`302` + `Set-Cookie`).
 */
internal class InMemoryCookieJar(private val maxCookies: Int = 500) : CookieJar {

    private data class Key(val domain: String, val path: String, val name: String)

    private val store = LinkedHashMap<Key, Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val now = System.currentTimeMillis()
        for (cookie in cookies) {
            val key = Key(cookie.domain, cookie.path, cookie.name)
            if (cookie.expiresAt <= now) {
                store.remove(key)
            } else {
                store.remove(key)
                store[key] = cookie
            }
        }
        prune(now)
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val expired = ArrayList<Key>()
        val matched = ArrayList<Cookie>()
        for ((key, cookie) in store) {
            if (cookie.expiresAt <= now) {
                expired.add(key)
            } else if (cookie.matches(url)) {
                matched.add(cookie)
            }
        }
        for (key in expired) store.remove(key)
        return matched
    }

    private fun prune(now: Long) {
        val iter = store.entries.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            if (e.value.expiresAt <= now || store.size > maxCookies) {
                iter.remove()
            }
        }
    }
}
