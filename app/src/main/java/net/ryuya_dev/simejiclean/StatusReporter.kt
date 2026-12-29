package net.ryuya_dev.simejiclean

import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/** 送信中の変更は最後の一件にまとめ、送信時にフック側のロックを保持しない。 */
internal class StatusReporter(private val worker: ExecutorService, private val send: (String) -> Boolean) {
    @Volatile var latest: String? = null
        private set
    private var delivered: String? = null
    private var running = false
    private var closed = false
    @Volatile private var retryAt = 0L

    @Synchronized
    fun report(state: String) {
        if (closed) return
        if (state != latest) {
            latest = state
            retryAt = 0
        }
        if (running || state == delivered || (retryAt != 0L && System.nanoTime() < retryAt)) return
        running = true
        try {
            worker.execute(::drain)
        } catch (_: RuntimeException) {
            running = false
            retryAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        }
    }

    fun retryIfDue() {
        val deadline = retryAt
        if (deadline == 0L || System.nanoTime() < deadline) return
        synchronized(this) {
            if (retryAt != 0L) latest?.let(::report)
        }
    }

    private fun drain() {
        while (true) {
            val state = synchronized(this) {
                latest?.takeUnless { it == delivered } ?: run {
                    running = false
                    return
                }
            }
            val success = runCatching { send(state) }.getOrDefault(false)
            synchronized(this) {
                if (success) delivered = state
                if (state == latest) {
                    retryAt = if (success) 0 else System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                    running = false
                    return
                }
            }
        }
    }

    /** 終端状態は送信してから停止し、ホット更新の場合だけ未送信の状態を破棄する。 */
    @Synchronized
    fun close(discard: Boolean) {
        closed = true
        retryAt = 0
        if (discard) {
            latest = null
            worker.shutdownNow()
        } else {
            worker.shutdown()
        }
    }
}
