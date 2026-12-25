package net.ryuya_dev.simejiclean;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** 送信中の変更は最後の一件にまとめる。送信中もフック側のロックを保持しない。 */
final class StatusReporter {
  private final ExecutorService worker;
  private final Predicate<String> send;
  private String latest;
  private String delivered;
  private boolean running;
  private boolean closed;
  private volatile long retryAt;

  StatusReporter(ExecutorService worker, Predicate<String> send) {
    this.worker = worker;
    this.send = send;
  }

  synchronized void report(String state) {
    if (closed) return;
    if (!state.equals(latest)) {
      latest = state;
      retryAt = 0;
    }
    if (running || state.equals(delivered) || (retryAt != 0 && System.nanoTime() < retryAt)) return;
    running = true;
    try {
      worker.execute(this::drain);
    } catch (RuntimeException error) {
      running = false;
      retryAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    }
  }

  synchronized String latest() {
    return latest;
  }

  void retryIfDue() {
    long deadline = retryAt;
    if (deadline == 0 || System.nanoTime() < deadline) return;
    synchronized (this) {
      if (retryAt != 0) report(latest);
    }
  }

  private void drain() {
    while (true) {
      String state;
      synchronized (this) {
        state = latest;
        if (state == null || state.equals(delivered)) {
          running = false;
          return;
        }
      }
      boolean success;
      try {
        success = send.test(state);
      } catch (RuntimeException | LinkageError error) {
        success = false;
      }
      synchronized (this) {
        if (success) delivered = state;
        if (state.equals(latest)) {
          retryAt = success ? 0 : System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
          running = false;
          return;
        }
      }
    }
  }

  /** 終端状態は送信してから停止し、ホット更新の場合だけ未送信の状態を破棄する。 */
  synchronized void close(boolean discard) {
    closed = true;
    retryAt = 0;
    if (discard) {
      latest = null;
      worker.shutdownNow();
    } else {
      worker.shutdown();
    }
  }
}
