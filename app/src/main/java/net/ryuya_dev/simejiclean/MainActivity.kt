package net.ryuya_dev.simejiclean

import android.content.ActivityNotFoundException
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.R.attr
import com.google.android.material.R.style
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.divider.MaterialDivider
import com.google.android.material.materialswitch.MaterialSwitch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val app get() = application as SimejiCleanApplication
    private lateinit var status: TextView
    private lateinit var root: TextView
    private lateinit var detail: TextView
    private lateinit var badge: ImageView
    private lateinit var reload: MaterialButton
    private lateinit var toggle: MaterialSwitch
    private lateinit var privateToggle: MaterialSwitch
    private var syncing = false
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refreshToggle()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        val scroll = ScrollView(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val maxWidth = dp(640)
        scroll.addView(page, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        scroll.addOnLayoutChangeListener { view, left, _, right, _, _, _, _, _ ->
            val available = right - left - view.paddingLeft - view.paddingRight
            val width = if (available > maxWidth) maxWidth else MATCH_PARENT
            if (available > 0 && page.layoutParams.width != width) {
                page.layoutParams.width = width
                page.requestLayout()
            }
        }
        setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        page.addView(label(R.string.app_name, style.TextAppearance_Material3_HeadlineMedium).apply {
            isAccessibilityHeading = true
        })
        page.addView(label(R.string.description))
        addStatus(section(page, 20))
        val settings = section(page)
        toggle = setting(settings, R.string.enabled, R.string.scope) { config, on -> config.copy(enabled = on) }
        settings.addView(MaterialDivider(this), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(12)
            bottomMargin = dp(8)
        })
        privateToggle = setting(settings, R.string.private_no_learn, R.string.private_no_learn_scope) { config, on ->
            config.copy(privateNoLearn = on)
        }
        addMaintenance(section(page))
        addPreferences(section(page))
        page.addView(label(R.string.privacy, style.TextAppearance_Material3_BodySmall).apply {
            setPadding(dp(4), dp(16), dp(4), 0)
        })
        refreshToggle()
        runRoot("id", false)
    }

    private fun addStatus(box: LinearLayout) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        badge = ImageView(this).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        row.addView(badge, dp(32), dp(32))
        status = label(R.string.pending, style.TextAppearance_Material3_TitleLarge).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        row.addView(status, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        box.addView(row)
        detail = label(R.string.pending_note)
        box.addView(detail)
    }

    private fun setting(
        parent: LinearLayout, title: Int, summary: Int,
        change: (ConfigSnapshot, Boolean) -> ConfigSnapshot,
    ): MaterialSwitch {
        val control = MaterialSwitch(this).apply {
            setText(title)
            setTextAppearance(style.TextAppearance_Material3_TitleMedium)
            minHeight = dp(56)
            switchPadding = dp(12)
            isSaveEnabled = false
            setOnCheckedChangeListener { _, on ->
                if (syncing) return@setOnCheckedChangeListener
                val current = app.currentConfig()
                val next = change(current, on)
                if (current != next && !app.saveConfig(next)) showMessage(saveFailureMessage(next))
                refreshToggle()
            }
        }
        parent.addView(control, MATCH_PARENT, WRAP_CONTENT)
        parent.addView(label(summary))
        return control
    }

    private fun addMaintenance(parent: LinearLayout) {
        root = label(R.string.root_request).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        parent.addView(root)
        reload = button(R.string.reload, parent)
        reload.isEnabled = false
        reload.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.reload_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.reload) { _, _ -> runRoot(ReloadCommand.SCRIPT, true) }
                .show()
        }
        button(R.string.reset, parent).setOnClickListener {
            val next = app.currentConfig().copy(epoch = System.currentTimeMillis())
            showMessage(if (app.saveConfig(next)) R.string.reset_done else saveFailureMessage(next))
        }
    }

    private fun addPreferences(parent: LinearLayout) {
        if (Build.VERSION.SDK_INT >= 33) {
            button(R.string.language, parent).setOnClickListener {
                try {
                    startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:$packageName")))
                } catch (_: ActivityNotFoundException) {
                    // 言語設定画面がない端末では現在の表示を維持する。
                }
            }
        }
        layoutInflater.inflate(R.layout.material_you, parent, true)
        val supported = SimejiCleanApplication.isMaterialYouSupported()
        requireViewById<MaterialSwitch>(R.id.dynamic_ui).apply {
            isEnabled = supported
            isChecked = supported && SimejiCleanApplication.isMaterialYouEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, enabled ->
                SimejiCleanApplication.setMaterialYouEnabled(this@MainActivity, enabled)
                recreate()
            }
        }
        requireViewById<TextView>(R.id.material_you_description).setText(
            if (supported) R.string.material_you_summary else R.string.material_you_unavailable,
        )
        button(R.string.licenses, parent).setOnClickListener { startActivity(Intent(this, LicensesActivity::class.java)) }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun themeColor(attribute: Int) = MaterialColors.getColor(this, attribute, Color.GRAY)

    private fun label(id: Int, appearance: Int = style.TextAppearance_Material3_BodyMedium) = TextView(this).apply {
        setText(id)
        setTextAppearance(appearance)
        val heading = appearance == style.TextAppearance_Material3_TitleLarge ||
            appearance == style.TextAppearance_Material3_HeadlineMedium
        setTextColor(themeColor(if (heading) attr.colorOnSurface else attr.colorOnSurfaceVariant))
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun section(page: LinearLayout, top: Int = 12): LinearLayout {
        val card = MaterialCardView(this, null, attr.materialCardViewFilledStyle).apply {
            radius = dp(24).toFloat()
            strokeWidth = 0
            cardElevation = 0f
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        card.addView(box)
        page.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) })
        return box
    }

    private fun button(id: Int, parent: LinearLayout) = MaterialButton(this, null, attr.materialButtonOutlinedStyle).apply {
        setText(id)
        minHeight = dp(48)
        parent.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
    }

    override fun onResume() {
        super.onResume()
        contentResolver.registerContentObserver(ConfigProvider.URI, true, observer)
        app.retrySync()
        refreshToggle()
    }

    override fun onPause() {
        contentResolver.unregisterContentObserver(observer)
        super.onPause()
    }

    private fun saveFailureMessage(config: ConfigSnapshot) =
        if (app.isSyncPending(config)) R.string.config_sync_pending else R.string.config_save_failed

    private fun refreshToggle() {
        if (isDestroyed || !::privateToggle.isInitialized) return
        val config = app.currentConfig()
        syncing = true
        try {
            toggle.isChecked = config.enabled
            privateToggle.isChecked = config.privateNoLearn
        } finally {
            syncing = false
        }
        updateStatus(config)
    }

    private fun updateStatus(config: ConfigSnapshot) {
        val report = app.localStatus()
        val boot = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val current = abs(report.getLong("boot", 0) - boot) < 10_000 &&
            report.getInt("versionCode", -1) == BuildConfig.VERSION_CODE &&
            report.getString("build", "") == BuildConfig.BUILD_TOKEN
        val state = when {
            !config.active -> "off"
            current -> report.getString("state", "pending")
            else -> "pending"
        }
        status.setText(when (state) {
            "ready" -> R.string.ready
            "blocked" -> R.string.blocked
            "unsupported" -> R.string.unsupported
            "protected" -> R.string.guarded
            "off" -> R.string.off
            "error" -> R.string.error
            else -> R.string.pending
        })
        val ok = state == "ready" || state == "blocked"
        detail.setText(when {
            !ok -> R.string.pending_note
            !config.enabled -> R.string.private_no_learn_scope
            !config.privateNoLearn -> R.string.scope
            else -> R.string.description
        })
        detail.visibility = if (state == "off" || (ok && config.enabled && config.privateNoLearn)) View.GONE else View.VISIBLE
        badge.setImageResource(if (ok) android.R.drawable.checkbox_on_background else android.R.drawable.ic_dialog_alert)
        badge.setColorFilter(themeColor(if (ok) androidx.appcompat.R.attr.colorPrimary else attr.colorTertiary))
    }

    private fun showMessage(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()

    private fun runRoot(command: String, restart: Boolean) {
        worker.submit {
            val success = try {
                val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
                try {
                    process.waitFor(12, TimeUnit.SECONDS) && process.exitValue() == 0
                } finally {
                    if (process.isAlive) process.destroyForcibly()
                }
            } catch (_: Exception) {
                false
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (restart) showMessage(if (success) R.string.done else R.string.failed)
                else {
                    root.setText(if (success) R.string.root_ok else R.string.root_no)
                    reload.isEnabled = success
                }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
