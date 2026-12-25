package net.ryuya_dev.simejiclean;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public class StatusReporterTest {
  @Test
  public void keepsOnlyLatestChangeDuringDeliveryAndFlushesTerminalState() throws Exception {
    var worker = Executors.newSingleThreadExecutor();
    var sent = new ArrayList<String>();
    var started = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var reporter =
        new StatusReporter(
            worker,
            state -> {
              sent.add(state);
              started.countDown();
              try {
                return release.await(5, TimeUnit.SECONDS);
              } catch (InterruptedException interrupted) {
                throw new AssertionError(interrupted);
              }
            });
    try {
      reporter.report("ready");
      assertTrue(started.await(5, TimeUnit.SECONDS));
      reporter.report("blocked");
      reporter.report("off");
      reporter.report("unsupported");
      reporter.report("unsupported");
      reporter.close(false);
      reporter.report("ready");
      release.countDown();
      assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
      assertEquals(List.of("ready", "unsupported"), sent);
    } finally {
      release.countDown();
      worker.shutdownNow();
    }
  }
}
