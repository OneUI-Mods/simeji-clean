package net.ryuya_dev.simejiclean

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.R.attr
import com.google.android.material.R.style
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.divider.MaterialDivider
import com.google.android.material.snackbar.Snackbar
import java.io.IOException
import kotlin.math.roundToInt
import net.ryuya_dev.simejiclean.LicenseParser.Component

class LicensesActivity : AppCompatActivity() {
    private companion object {
        const val SELECTED = "license_id"
    }

    private lateinit var toolbar: MaterialToolbar
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private var query = ""
    private var showingNotice = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        setContentView(R.layout.license_screen)
        toolbar = requireViewById(R.id.catalog_toolbar)
        content = requireViewById(R.id.catalog_content)
        scroll = requireViewById(R.id.catalog_scroll)
        toolbar.setTitle(R.string.licenses)
        toolbar.setNavigationOnClickListener { finish() }
        val root = toolbar.parent as View
        val darkIcons = ColorUtils.calculateLuminance(color(attr.colorSurface)) > 0.5
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkIcons
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
            )
            val margin = ((view.width - safe.left - safe.right - dp(704)) / 2).coerceAtLeast(0)
            view.setPadding(safe.left + margin, safe.top, safe.right + margin, safe.bottom)
            insets
        }
        root.addOnLayoutChangeListener { view, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) ViewCompat.requestApplyInsets(view)
        }
        ViewCompat.requestApplyInsets(root)
        query = state?.getString("query").orEmpty()
        showingNotice = state?.getBoolean("notice") == true
        try {
            val items = catalog()
            val id = intent.getStringExtra(SELECTED)
            if (id == null) index(items)
            else items.firstOrNull { it.id == id }?.let(::reader) ?: showError()
        } catch (_: IOException) {
            showError()
        }
        if (state != null) scroll.post { scroll.scrollTo(0, state.getInt("offset")) }
    }

    private fun showError() = content.addView(label(getString(R.string.license_reader_error)))

    private fun read(name: String) = assets.open(name).bufferedReader().use { it.readText() }

    private fun catalog() = buildList {
        add(Component(packageName, getString(R.string.app_name), "", "MIT", null, read("APP_LICENSE.txt")))
        val notices = read("THIRD_PARTY_NOTICES.txt")
        val catalog = read("LICENSE_CATALOG.tsv")
        try {
            addAll(LicenseParser.parse(catalog, notices))
        } catch (_: IllegalArgumentException) {
            // 将来の書式変更時にも元の帰属表示を失わない。
            add(Component("notices", getString(R.string.catalog_notices), "", "Notice", null, "$catalog\n\n$notices"))
        }
    }

    private fun index(items: List<Component>) {
        content.addView(label(getString(R.string.catalog_summary, items.size)))
        val results = column()
        val empty = label(getString(R.string.catalog_empty)).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(120)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val (app, libraries) = items.partition { it.id == packageName }
        val filterApp = section(results, R.string.catalog_app, app)
        val filterLibraries = section(results, R.string.catalog_libraries, libraries)
        fun filter() {
            val key = query.trim().lowercase()
            val hasApp = filterApp(key)
            val hasLibraries = filterLibraries(key)
            empty.isVisible = !hasApp && !hasLibraries
        }
        if (items.size >= 4) {
            layoutInflater.inflate(R.layout.license_search, content, true)
            content.requireViewById<EditText>(R.id.license_search).apply {
                setText(query)
                doAfterTextChanged {
                    query = it.toString()
                    scroll.scrollTo(0, 0)
                    filter()
                }
            }
        }
        content.addView(results)
        content.addView(empty, LinearLayout.LayoutParams(-1, -2, 1f))
        filter()
    }

    private data class Row(val search: String, val divider: View, val view: View)

    // 入力のたびにカードを作り直さず、該当行と区切り線の表示だけを更新する。
    private fun section(parent: LinearLayout, heading: Int, items: List<Component>): (String) -> Boolean {
        val section = column()
        parent.addView(section)
        section.addView(label(getString(heading)).apply {
            setTextAppearance(style.TextAppearance_Material3_TitleSmall)
            setTextColor(color(androidx.appcompat.R.attr.colorPrimary))
            isAccessibilityHeading = true
            setPadding(dp(8), dp(20), dp(8), dp(8))
        })
        val group = card(section)
        val rows = items.map { item ->
            val divider = MaterialDivider(this).apply {
                dividerInsetStart = dp(16)
                dividerInsetEnd = dp(16)
            }
            group.addView(divider)
            val line = row(group, item, false)
            line.setOnClickListener {
                WindowCompat.getInsetsController(window, content).hide(WindowInsetsCompat.Type.ime())
                startActivity(Intent(this, LicensesActivity::class.java).putExtra(SELECTED, item.id))
            }
            Row("${item.title} ${item.id} ${item.license}".lowercase(), divider, line)
        }
        return { key ->
            var visible = false
            for (row in rows) {
                val match = key in row.search
                row.divider.isVisible = match && visible
                row.view.isVisible = match
                visible = visible || match
            }
            section.isVisible = visible
            visible
        }
    }

    private fun card(parent: LinearLayout): LinearLayout {
        val card = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            clipToOutline = true
            setCardBackgroundColor(color(attr.colorSurfaceContainerLow))
        }
        val group = column()
        card.addView(group, -1, -2)
        parent.addView(card, -1, -2)
        return group
    }

    private fun row(parent: LinearLayout, item: Component, detail: Boolean): View {
        val row = layoutInflater.inflate(R.layout.license_row, parent, false)
        val title = row.requireViewById<TextView>(R.id.catalog_name)
        val badge = row.requireViewById<TextView>(R.id.catalog_badge)
        val note = row.requireViewById<TextView>(R.id.catalog_note)
        title.text = item.title
        badge.text = item.license
        row.requireViewById<TextView>(R.id.catalog_version).apply {
            text = item.version
            isVisible = item.version.isNotEmpty()
        }
        if (detail) {
            row.background = null
            row.setPadding(dp(16), dp(16), dp(16), dp(16))
            row.requireViewById<View>(R.id.catalog_next).isVisible = false
            title.setTextAppearance(style.TextAppearance_Material3_TitleLarge)
            title.setTextColor(color(attr.colorOnSurface))
            badge.backgroundTintList = ColorStateList.valueOf(color(attr.colorPrimaryContainer))
            badge.setTextColor(color(attr.colorOnPrimaryContainer))
            note.text = item.id
            note.isVisible = true
        }
        if (item.id.startsWith("io.github.libxposed:api:")) {
            if (detail) note.append("\n")
            note.append(getString(R.string.catalog_reference))
            note.isVisible = true
        }
        parent.addView(row)
        return row
    }

    private fun reader(item: Component) {
        toolbar.title = item.title
        row(card(content), item, true)
        val body = layoutInflater.inflate(R.layout.license_body, content, false)
        val text = body.requireViewById<TextView>(R.id.license_text)
        if (item.notice != null) {
            val group = MaterialButtonToggleGroup(this).apply {
                isSingleSelection = true
                isSelectionRequired = true
            }
            val license = option(group, R.string.catalog_body)
            val notice = option(group, R.string.catalog_notices)
            group.check(if (showingNotice) notice else license)
            group.addOnButtonCheckedListener { _, id, checked ->
                if (checked) {
                    showingNotice = id == notice
                    text.text = if (showingNotice) item.notice else item.body
                }
            }
            content.addView(group, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        text.text = if (showingNotice && item.notice != null) item.notice else item.body
        content.addView(body)
        val copy = toolbar.menu.add(android.R.string.copy)
        copy.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        copy.setOnMenuItemClickListener {
            getSystemService(ClipboardManager::class.java)?.let {
                it.setPrimaryClip(ClipData.newPlainText(item.title, text.text.toString()))
                Snackbar.make(content, R.string.catalog_copied, Snackbar.LENGTH_SHORT).show()
            }
            true
        }
    }

    private fun option(group: MaterialButtonToggleGroup, title: Int): Int {
        val button = MaterialButton(this, null, attr.materialButtonOutlinedStyle)
        button.id = View.generateViewId()
        button.setText(title)
        group.addView(button, LinearLayout.LayoutParams(0, -2, 1f))
        return button.id
    }

    private fun label(value: String) = TextView(this).apply {
        setTextAppearance(style.TextAppearance_Material3_BodyMedium)
        setTextColor(color(attr.colorOnSurfaceVariant))
        text = value
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun color(attribute: Int) = MaterialColors.getColor(this, attribute, "Licenses")
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("query", query)
        out.putBoolean("notice", showingNotice)
        out.putInt("offset", scroll.scrollY)
        super.onSaveInstanceState(out)
    }
}
