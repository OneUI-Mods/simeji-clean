package net.ryuya_dev.simejiclean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Test;

/** {@link PopupDiscovery#buildCacheKey} がモジュール版と OS フィンガープリントを含むことを検証するテスト。 */
public final class PopupDiscoveryKeyTest {
  private static File createDummyApk(File dir, String name, String dexPayload) throws Exception {
    File apk = new File(dir, name);
    try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(apk))) {
      out.putNextEntry(new ZipEntry("classes.dex"));
      out.write(dexPayload.getBytes(StandardCharsets.UTF_8));
      out.closeEntry();
    }
    return apk;
  }

  @Test
  public void cacheKeyInvalidatesOnModuleVersionFingerprintAndDexChange() throws Exception {
    File dir = Files.createTempDirectory("simeji-key-test-").toFile();
    try {
      File apkA = createDummyApk(dir, "base-a.apk", "dex-v1");
      File apkB = createDummyApk(dir, "base-b.apk", "dex-v2");

      String base =
          PopupDiscovery.buildCacheKey(
              16, "samsung/dev:16/FP1", List.of(apkA.getAbsolutePath()), 100, 200);
      String same =
          PopupDiscovery.buildCacheKey(
              16, "samsung/dev:16/FP1", List.of(apkA.getAbsolutePath()), 100, 200);
      String nextModule =
          PopupDiscovery.buildCacheKey(
              17, "samsung/dev:16/FP1", List.of(apkA.getAbsolutePath()), 100, 200);
      String nextOs =
          PopupDiscovery.buildCacheKey(
              16, "samsung/dev:17/FP2", List.of(apkA.getAbsolutePath()), 100, 200);
      String nextApk =
          PopupDiscovery.buildCacheKey(
              16, "samsung/dev:16/FP1", List.of(apkB.getAbsolutePath()), 100, 200);

      assertEquals(base, same);
      assertNotEquals(base, nextModule);
      assertNotEquals(base, nextOs);
      assertNotEquals(base, nextApk);
    } finally {
      for (File child : dir.listFiles() != null ? dir.listFiles() : new File[0]) child.delete();
      dir.delete();
    }
  }
}
