package net.ryuya_dev.simejiclean

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class LicenseParserTest {
    @Test
    fun matchesByFileAndPreservesAttribution() {
        val rows = "g:a:1\tMIT\tb.txt\turl1\ng:b:2\tMIT\ta.txt\turl2\n"
        val text = "Credits\n\n\n===== a.txt =====\n\nFirst\n\n===== b.txt =====\n\n Second "
        val items = LicenseParser.parse(rows, text)
        assertEquals(2, items.size)
        assertEquals(" Second ", items[0].body)
        assertEquals("First\n", items[1].body)
        assertEquals("Credits\ng:a:1\nMIT\nurl1", items[0].notice)
        assertEquals("Credits\ng:b:2\nMIT\nurl2", items[1].notice)
        assertEquals("a", items[0].title)
        assertEquals("1", items[0].version)
        assertThrows(IllegalArgumentException::class.java) { LicenseParser.parse(rows, "broken") }
        assertThrows(IllegalArgumentException::class.java) { LicenseParser.parse(rows.replace("a.txt", "unknown"), text) }
    }

    @Test
    fun generatedCatalogMatchesEveryOriginalDocument() {
        val assets = File("build/generated/licenseAssets")
        val catalog = assets.resolve("LICENSE_CATALOG.tsv").readText()
        val notices = assets.resolve("THIRD_PARTY_NOTICES.txt").readText()
        val items = LicenseParser.parse(catalog, notices)
        val header = notices.substringBefore("=====").trim()
        val lines = catalog.lines().filterNot { it.isBlank() || it.startsWith('#') }
        assertTrue(lines.isNotEmpty())
        assertEquals(lines.size, items.size)
        lines.zip(items).forEach { (line, item) ->
            val (id, license, file, url) = line.split('\t')
            assertEquals(id, item.id)
            assertEquals(license, item.license)
            assertEquals(File("../third_party", file).readText(), item.body)
            assertFalse(header.contains(id))
            assertEquals("$header\n$id\n$license\n$url", item.notice)
        }
    }
}
