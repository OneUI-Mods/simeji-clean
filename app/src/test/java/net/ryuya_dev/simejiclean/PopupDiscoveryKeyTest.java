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

/** {@link PopupDiscovery#inspect} がモジュール版と OS フィンガープリントを含むことを検証するテスト。 */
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

  private static String cacheKey(int version, String fingerprint, List<String> paths,
      int searchLayout, int campaignLayout) throws Exception {
    try (var inputs = PopupDiscovery.inspect(version, fingerprint, paths, searchLayout, campaignLayout)) {
      return inputs.key();
    }
  }

  @Test
  public void collectsOnlyDexSplitsAndClosesTheirArchives() throws Exception {
    var split = Files.createTempFile("split", ".apk");
    var resources = Files.createTempFile("resources", ".apk");
    try {
      try (var out = new ZipOutputStream(Files.newOutputStream(split))) {
        for (String name : List.of("classes2.dex", "classes10.dex", "classes1.dex", "assets/a.dex")) {
          out.putNextEntry(new ZipEntry(name));
          out.closeEntry();
        }
      }
      try (var out = new ZipOutputStream(Files.newOutputStream(resources))) {
        out.putNextEntry(new ZipEntry("resources.arsc"));
        out.closeEntry();
      }
      PopupDiscovery.DexApk source;
      try (var inputs = PopupDiscovery.inspect(24, "fp",
          List.of(resources.toString(), split.toString()), 1, 2)) {
        assertEquals(1, inputs.apks().size());
        source = inputs.apks().get(0);
        assertEquals(List.of("classes10.dex", "classes2.dex"),
            source.entries().stream().map(ZipEntry::getName).toList());
      }
      org.junit.Assert.assertThrows(IllegalStateException.class, () -> source.zip().entries());
    } finally {
      Files.deleteIfExists(split);
      Files.deleteIfExists(resources);
    }
  }

  @Test
  public void cacheKeyInvalidatesOnModuleVersionFingerprintAndDexChange() throws Exception {
    File dir = Files.createTempDirectory("simeji-key-test-").toFile();
    try {
      File apkA = createDummyApk(dir, "base-a.apk", "dex-v1");
      File apkB = createDummyApk(dir, "base-b.apk", "dex-v2");

      String base =
          cacheKey(
              16, "samsung/dev:16/FP1", List.of(apkA.getAbsolutePath()), 100, 200);
      String same =
          cacheKey(
              16, "samsung/dev:16/FP1", List.of(apkA.getAbsolutePath()), 100, 200);
      String nextModule =
          cacheKey(
              17, "samsung/dev:16/FP1", List.of(apkA.getAbsolutePath()), 100, 200);
      String nextOs =
          cacheKey(
              16, "samsung/dev:17/FP2", List.of(apkA.getAbsolutePath()), 100, 200);
      String nextApk =
          cacheKey(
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
