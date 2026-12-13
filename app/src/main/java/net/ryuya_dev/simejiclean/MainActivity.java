package net.ryuya_dev.simejiclean;

import android.content.*;
import android.database.ContentObserver;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.*;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import java.util.concurrent.*;

public final class MainActivity extends AppCompatActivity {

  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private TextView status, root, detail;
  private ImageView badge;
  private MaterialButton reload;
  private MaterialSwitch toggle;
  private SimejiCleanApplication application;
  private final SharedPreferences.OnSharedPreferenceChangeListener configChanges =
      (preferences, key) -> {
        if ("enabled".equals(key)) refreshToggle();
      };
  private final ContentObserver observer =
      new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean self) {
          updateStatus();
        }
      };

  private int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    application = (SimejiCleanApplication) getApplication();
    EdgeToEdge.enable(this);
    ScrollView scroll = new ScrollView(this);
    LinearLayout page = new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    page.setPadding(dp(16), dp(16), dp(16), dp(24));
    int maxWidth = dp(640);
    scroll.addView(page, new android.widget.FrameLayout.LayoutParams(
        android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL));
    scroll.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
      int available = right - left - scroll.getPaddingLeft() - scroll.getPaddingRight();
      if (available <= 0) return;
      int width = available > maxWidth ? maxWidth : android.view.ViewGroup.LayoutParams.MATCH_PARENT;
      if (page.getLayoutParams().width != width) {
        page.getLayoutParams().width = width;
        page.requestLayout();
      }
    });
    setContentView(scroll);
    ViewCompat.setOnApplyWindowInsetsListener(
        scroll,
        (v, insets) -> {
          var a =
              insets.getInsets(
                  WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
          v.setPadding(a.left, a.top, a.right, a.bottom);
          return insets;
        });
    TextView title = text(R.string.app_name, com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium);
    title.setAccessibilityHeading(true);
    page.addView(title);
    TextView description = text(R.string.description, com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
    description.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
    page.addView(description);

    LinearLayout box = section(page, 20);
    LinearLayout statusRow = new LinearLayout(this);
    statusRow.setGravity(Gravity.CENTER_VERTICAL);
    badge = new ImageView(this);
    badge.setImageResource(android.R.drawable.ic_dialog_info);
    badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    statusRow.addView(badge, new LinearLayout.LayoutParams(dp(32), dp(32)));
    status = text(R.string.pending, com.google.android.material.R.style.TextAppearance_Material3_TitleLarge);
    status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, -2, 1f);
    sp.setMarginStart(dp(12));
    statusRow.addView(status, sp);
    box.addView(statusRow);
    detail = text(R.string.pending_note, com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
    detail.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
    box.addView(detail);

    LinearLayout settings = section(page, 12);
    toggle = new MaterialSwitch(this);
    toggle.setText(R.string.enabled);
    toggle.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
    toggle.setMinHeight(dp(56));
    toggle.setChecked(application.localConfig().getBoolean("enabled", true));
    settings.addView(toggle, new LinearLayout.LayoutParams(-1, -2));
    TextView scope = text(R.string.scope, com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
    scope.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
    settings.addView(scope);
    toggle.setOnCheckedChangeListener(
        (v, on) -> {
          ConfigSnapshot config = ConfigSnapshot.local(application.localConfig());
          if (config.enabled() == on) return;
          if (!application.saveConfig(new ConfigSnapshot(on, config.epoch()))) {
            refreshToggle();
            Toast.makeText(this, R.string.config_save_failed, Toast.LENGTH_LONG).show();
          } else {
            updateStatus();
          }
        });
    LinearLayout maintenance = section(page, 12);
    root = text(R.string.root_request, com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
    root.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
    root.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    maintenance.addView(root);
    reload = button(R.string.reload, maintenance);
    reload.setEnabled(false);
    reload.setOnClickListener(
        v ->
            new MaterialAlertDialogBuilder(this)
                .setMessage(R.string.reload_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.reload, (d, w) -> runRoot(ReloadCommand.SCRIPT, true))
                .show());
    button(R.string.reset, maintenance)
        .setOnClickListener(
            v -> {
              var current = ConfigSnapshot.local(application.localConfig());
              boolean saved = application.saveConfig(
                  new ConfigSnapshot(current.enabled(), System.currentTimeMillis()));
              Toast.makeText(this, saved ? R.string.reset_done : R.string.config_save_failed,
                  Toast.LENGTH_LONG).show();
            });
    LinearLayout other = section(page, 12);
    if (Build.VERSION.SDK_INT >= 33)
      button(R.string.language, other)
          .setOnClickListener(
              v -> {
                try {
                  startActivity(
                      new Intent(
                          Settings.ACTION_APP_LOCALE_SETTINGS,
                          Uri.parse("package:" + getPackageName())));
                } catch (ActivityNotFoundException ignored) {
                }
              });
    getLayoutInflater().inflate(R.layout.material_you, other, true);
    MaterialSwitch colors = requireViewById(R.id.dynamic_ui);
    boolean supported = SimejiCleanApplication.isMaterialYouSupported();
    colors.setEnabled(supported);
    colors.setChecked(supported && SimejiCleanApplication.isMaterialYouEnabled(this));
    TextView colorSummary = requireViewById(R.id.material_you_description);
    colorSummary.setText(supported ? R.string.material_you_summary : R.string.material_you_unavailable);
    colors.setOnCheckedChangeListener((button, enabled) -> {
      SimejiCleanApplication.setMaterialYouEnabled(this, enabled);
      recreate();
    });
    button(R.string.licenses, other)
        .setOnClickListener(v -> startActivity(new Intent(this, LicensesActivity.class)));
    TextView privacy = text(R.string.privacy, com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
    privacy.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
    privacy.setPadding(dp(4), dp(16), dp(4), 0);
    page.addView(privacy);
    runRoot("id", false);
    updateStatus();
  }

  private TextView text(int id, int appearance) {
    TextView t = new TextView(this);
    t.setText(id);
    t.setTextAppearance(appearance);
    t.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface));
    t.setPadding(0, dp(4), 0, dp(4));
    return t;
  }

  private int themeColor(int attr) {
    return MaterialColors.getColor(this, attr, Color.GRAY);
  }

  private LinearLayout section(LinearLayout page, int top) {
    MaterialCardView card =
        new MaterialCardView(this, null, com.google.android.material.R.attr.materialCardViewFilledStyle);
    card.setRadius(dp(24));
    card.setStrokeWidth(0);
    card.setCardElevation(0f);
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(20), dp(16), dp(20), dp(16));
    card.addView(box);
    LinearLayout.LayoutParams margins = new LinearLayout.LayoutParams(-1, -2);
    margins.setMargins(0, dp(top), 0, 0);
    page.addView(card, margins);
    return box;
  }

  private MaterialButton button(int id, LinearLayout parent) {
    MaterialButton b = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
    b.setText(id);
    b.setMinHeight(dp(48));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.topMargin = dp(8);
    parent.addView(b, lp);
    return b;
  }

  @Override
  protected void onResume() {
    super.onResume();
    getContentResolver().registerContentObserver(ConfigProvider.STATUS_URI, false, observer);
    application.localConfig().registerOnSharedPreferenceChangeListener(configChanges);
    refreshToggle();
  }

  @Override
  protected void onPause() {
    application.localConfig().unregisterOnSharedPreferenceChangeListener(configChanges);
    getContentResolver().unregisterContentObserver(observer);
    super.onPause();
  }

  private void refreshToggle() {
    if (toggle == null || isDestroyed()) return;
    toggle.setChecked(ConfigSnapshot.local(application.localConfig()).enabled());
    updateStatus();
  }

  private void updateStatus() {
    if (status == null || isDestroyed()) return;
    boolean on = application.localConfig().getBoolean("enabled", true);
    var p = application.localStatus();
    long boot = System.currentTimeMillis() - SystemClock.elapsedRealtime();
    String state =
        Math.abs(p.getLong("boot", 0) - boot) < 10000
                && BuildConfig.BUILD_TOKEN.equals(p.getString("build", ""))
            ? p.getString("state", "pending")
            : "pending";
    if (!on) state = "off";
    int id =
        switch (state) {
          case "ready" -> R.string.ready;
          case "blocked" -> R.string.blocked;
          case "unsupported" -> R.string.unsupported;
          case "protected" -> R.string.guarded;
          case "off" -> R.string.off;
          case "error" -> R.string.error;
          default -> R.string.pending;
        };
    status.setText(id);
    boolean ok = state.equals("ready") || state.equals("blocked");
    detail.setText(ok ? R.string.scope : R.string.pending_note);
    badge.setImageResource(
        ok ? android.R.drawable.checkbox_on_background : android.R.drawable.ic_dialog_alert);
    badge.setColorFilter(themeColor(ok ? androidx.appcompat.R.attr.colorPrimary : com.google.android.material.R.attr.colorTertiary));
  }

  private void runRoot(String command, boolean restart) {
    worker.submit(
        () -> {
          boolean ok = false;
          java.lang.Process process = null;
          try {
            process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
            if (process.waitFor(12, TimeUnit.SECONDS)) ok = process.exitValue() == 0;
          } catch (Exception ignored) {
          } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
          }
          boolean result = ok;
          runOnUiThread(
              () -> {
                if (isDestroyed()) return;
                if (restart)
                  Toast.makeText(this, result ? R.string.done : R.string.failed, Toast.LENGTH_LONG)
                      .show();
                else {
                  root.setText(result ? R.string.root_ok : R.string.root_no);
                  reload.setEnabled(result);
                }
              });
        });
  }

  @Override
  protected void onDestroy() {
    worker.shutdownNow();
    super.onDestroy();
  }
}
