package net.ryuya_dev.simejiclean

import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReloadCommandTest {
    @get:Rule val temp = TemporaryFolder()

    private data class Result(val code: Int, val commands: String)

    private fun run(keyboard: String, settingsStatus: Int, stopStatus: Int, imeStatus: Int): Result {
        val folder = temp.newFolder()
        val log = folder.resolve("commands")
        val scripts = mapOf(
            "settings" to "printf '%s\\n' \"\$TEST_KEYBOARD\"; exit $settingsStatus",
            "am" to "printf 'am %s\\n' \"$*\" >> \"\$TEST_LOG\"; exit $stopStatus",
            "ime" to "printf 'ime %s\\n' \"$*\" >> \"\$TEST_LOG\"; exit $imeStatus",
        )
        for ((name, script) in scripts) {
            val file = folder.resolve(name)
            file.writeText("#!/bin/sh\n$script\n")
            assertTrue(file.setExecutable(true))
        }
        val builder = ProcessBuilder("/bin/sh", "-c", ReloadCommand.SCRIPT)
        builder.environment().putAll(mapOf("PATH" to folder.path, "TEST_KEYBOARD" to keyboard, "TEST_LOG" to log.path))
        val process = builder.start()
        assertTrue(process.waitFor(5, TimeUnit.SECONDS))
        return Result(process.exitValue(), if (log.exists()) log.readText() else "")
    }

    @Test
    fun anotherKeyboardIsNeverSelectedOver() {
        val r = run("other.keyboard/.Ime", 0, 0, 0)
        assertEquals(0, r.code)
        assertFalse(r.commands.contains("ime set"))
        assertTrue(r.commands.contains("am force-stop --user current com.adamrocker.android.input.simeji"))
    }

    @Test
    fun activeSimejiIsRestored() {
        val r = run("com.adamrocker.android.input.simeji/.OpenWnnSimeji", 0, 0, 0)
        assertEquals(0, r.code)
        assertTrue(r.commands.contains("ime set com.adamrocker.android.input.simeji/.OpenWnnSimeji"))
    }

    @Test
    fun fullComponentIsRestored() {
        val r = run("com.adamrocker.android.input.simeji/com.adamrocker.android.input.simeji.OpenWnnSimeji", 0, 0, 0)
        assertTrue(r.commands.contains("ime set"))
    }

    @Test
    fun failedStopDoesNotReportSuccessOrChangeIme() {
        val r = run("com.adamrocker.android.input.simeji/.OpenWnnSimeji", 0, 7, 0)
        assertEquals(7, r.code)
        assertFalse(r.commands.contains("ime set"))
    }

    @Test
    fun failedSettingsReadDoesNotStopKeyboard() {
        val r = run("com.adamrocker.android.input.simeji/.OpenWnnSimeji", 9, 0, 0)
        assertEquals(9, r.code)
        assertEquals("", r.commands)
    }

    @Test
    fun failedRestoreIsReported() {
        assertEquals(8, run("com.adamrocker.android.input.simeji/.OpenWnnSimeji", 0, 0, 8).code)
    }

    @Test
    fun updatedSimejiServiceIsRestored() {
        val r = run("com.adamrocker.android.input.simeji/.Unknown", 0, 0, 0)
        assertTrue(r.commands.contains("ime set"))
    }
}
