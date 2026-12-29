package net.ryuya_dev.simejiclean

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.SystemClock

class ConfigProvider : ContentProvider() {
    companion object {
        @JvmField val URI: Uri = Uri.parse("content://${BuildConfig.APPLICATION_ID}.config")
        @JvmField val STATUS_URI: Uri = Uri.withAppendedPath(URI, "status")
        const val HOST = "com.adamrocker.android.input.simeji"
        const val REQUEST_STATUS = BuildConfig.APPLICATION_ID + ".REQUEST_STATUS"
        const val REQUEST_PERMISSION = BuildConfig.APPLICATION_ID + ".permission.REQUEST_STATUS"
    }

    override fun onCreate() = true

    private fun authorize() {
        val caller = Binder.getCallingUid()
        if (caller == Process.myUid()) return
        val host = runCatching { requireContext().packageManager.getApplicationInfo(HOST, 0).uid }.getOrNull()
        if (caller != host) throw SecurityException("Simeji or module app only")
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?,
    ): Cursor {
        authorize()
        val config = ConfigSnapshot.local(ConfigStorage.config(requireContext()))
        // 旧版のホストからも読めるよう、既存の列順を維持する。
        return MatrixCursor(arrayOf("enabled", "epoch", "private_no_learn")).apply {
            addRow(arrayOf<Any>(if (config.enabled) 1 else 0, config.epoch, if (config.privateNoLearn) 1 else 0))
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        authorize()
        require(method == "status" && extras != null) { "Unknown method" }
        val state = extras.getString("state", "error")
        require(state in setOf("ready", "blocked", "off", "unsupported", "error", "protected"))
        ConfigStorage.status(requireContext()).edit()
            .putString("state", state)
            .putString("build", extras.getString("build", ""))
            .putInt("versionCode", extras.getInt("versionCode", -1))
            .putLong("boot", System.currentTimeMillis() - SystemClock.elapsedRealtime())
            .putLong("time", SystemClock.elapsedRealtime())
            .putInt("pid", Binder.getCallingPid())
            .apply()
        val identity = Binder.clearCallingIdentity()
        try {
            requireContext().contentResolver.notifyChange(STATUS_URI, null)
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
        return Bundle.EMPTY
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.item/vnd.simejiclean.config"
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}
