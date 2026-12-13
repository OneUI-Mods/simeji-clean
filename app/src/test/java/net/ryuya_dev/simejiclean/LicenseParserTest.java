package net.ryuya_dev.simejiclean;

import static org.junit.Assert.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

public class LicenseParserTest {
  @Test
  public void matchesByFileAndPreservesAttribution() {
    String rows = "g:a:1\tMIT\tb.txt\turl1\ng:b:2\tMIT\ta.txt\turl2\n";
    String text = "Credits\ng:a:1\nMIT\nurl1\n\ng:b:2\nMIT\nurl2\n\n"
        + "\n===== a.txt =====\n\nFirst\n\n===== b.txt =====\n\n Second ";
    var items = LicenseParser.parse(rows, text);
    assertEquals(2, items.size());
    assertEquals(" Second ", items.get(0).body());
    assertEquals("First\n", items.get(1).body());
    assertEquals("Credits\ng:b:2\nMIT\nurl2", items.get(1).notice());
    assertEquals("a", items.get(0).title());
    assertEquals("1", items.get(0).version());
    assertThrows(IllegalArgumentException.class, () -> LicenseParser.parse(rows, "broken"));
    assertThrows(IllegalArgumentException.class, () -> LicenseParser.parse(rows.replace("a.txt", "unknown"), text));
  }

  @Test
  public void generatedCatalogMatchesEveryOriginalDocument() throws IOException {
    Path assets = Path.of("build/generated/licenseAssets");
    String catalog = Files.readString(assets.resolve("LICENSE_CATALOG.tsv"));
    var items = LicenseParser.parse(catalog, Files.readString(assets.resolve("THIRD_PARTY_NOTICES.txt")));
    int count = 0;
    for (String line : catalog.split("\\r?\\n")) {
      if (line.isBlank() || line.startsWith("#")) continue;
      String[] fields = line.split("\t");
      var item = items.get(count++);
      assertEquals(fields[0], item.id());
      assertEquals(fields[1], item.license());
      assertEquals(Files.readString(Path.of("../third_party", fields[2])), item.body());
      assertTrue(item.notice().contains(fields[3]));
    }
    assertEquals(count, items.size());
    assertTrue(count > 0);
  }
}
