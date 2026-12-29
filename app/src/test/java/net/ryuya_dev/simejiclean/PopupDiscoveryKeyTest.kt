package net.ryuya_dev.simejiclean

import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PopupDiscoveryKeyTest {
    @get:Rule val folder = TemporaryFolder()

    private fun apk(name: String, vararg entries: String, payload: String = ""): String {
        val file = folder.newFile(name)
        ZipOutputStream(file.outputStream()).use { out ->
            for (entry in entries) {
                out.putNextEntry(ZipEntry(entry))
                out.write(payload.toByteArray())
                out.closeEntry()
            }
        }
        return file.absolutePath
    }

    @Test
    fun collectsOnlyDexSplitsAndClosesTheirArchives() {
        val split = apk("split.apk", "classes2.dex", "classes10.dex", "classes1.dex", "assets/a.dex")
        val resources = apk("resources.apk", "resources.arsc")
        val source = PopupDiscovery.inspect(24, "fp", listOf(resources, split), 1, 2).use { inputs ->
            assertEquals(1, inputs.apks.size)
            inputs.apks.single().also {
                assertEquals(listOf("classes10.dex", "classes2.dex"), it.entries.map(ZipEntry::getName))
            }
        }
        assertThrows(IllegalStateException::class.java) { source.zip.entries() }
    }

    @Test
    fun cacheKeyInvalidatesOnModuleVersionFingerprintAndDexChange() {
        val first = apk("base-a.apk", "classes.dex", payload = "dex-v1")
        val second = apk("base-b.apk", "classes.dex", payload = "dex-v2")
        fun key(version: Int = 16, fingerprint: String = "samsung/dev:16/FP1", path: String = first) =
            PopupDiscovery.inspect(version, fingerprint, listOf(path), 100, 200).use { it.key }
        val base = key()
        assertEquals(base, key())
        assertNotEquals(base, key(version = 17))
        assertNotEquals(base, key(fingerprint = "samsung/dev:17/FP2"))
        assertNotEquals(base, key(path = second))
    }
}
