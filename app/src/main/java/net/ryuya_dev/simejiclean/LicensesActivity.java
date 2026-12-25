package net.ryuya_dev.simejiclean;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.R.attr;
import com.google.android.material.R.style;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.divider.MaterialDivider;
import com.google.android.material.snackbar.Snackbar;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

public final class LicensesActivity extends AppCompatActivity {
  private static final String SELECTED = "license_id";
  private MaterialToolbar toolbar;
  private ScrollView scroll;
  private LinearLayout content;
  private String query = "";
  private boolean showingNotice;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    EdgeToEdge.enable(this);
    setContentView(R.layout.license_screen);
    toolbar = requireViewById(R.id.catalog_toolbar);
    content = requireViewById(R.id.catalog_content);
    scroll = requireViewById(R.id.catalog_scroll);
    toolbar.setTitle(R.string.licenses);
    toolbar.setNavigationOnClickListener(view -> finish());
    View root = (View) toolbar.getParent();
    boolean darkIcons = ColorUtils.calculateLuminance(color(attr.colorSurface)) > 0.5;
    var bars = WindowCompat.getInsetsController(getWindow(), root);
    bars.setAppearanceLightStatusBars(darkIcons);
    bars.setAppearanceLightNavigationBars(darkIcons);
    ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
      var safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
          | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
      int margin = Math.max(0, (view.getWidth() - safe.left - safe.right - dp(704)) / 2);
      view.setPadding(safe.left + margin, safe.top, safe.right + margin, safe.bottom);
      return insets;
    });
    root.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
      if (r - l != oldR - oldL) ViewCompat.requestApplyInsets(view);
    });
    ViewCompat.requestApplyInsets(root);
    if (state != null) {
      query = state.getString("query", "");
      showingNotice = state.getBoolean("notice");
    }
    try {
      var items = catalog();
      String id = getIntent().getStringExtra(SELECTED);
      if (id == null) {
        index(items);
      } else {
        var selected = items.stream().filter(item -> id.equals(item.id())).findFirst();
        if (selected.isPresent()) reader(selected.get());
        else content.addView(label(getString(R.string.license_reader_error)));
      }
    } catch (IOException error) {
      content.addView(label(getString(R.string.license_reader_error)));
    }
    if (state != null) scroll.post(() -> scroll.scrollTo(0, state.getInt("offset")));
  }

  private String read(String name) throws IOException {
    try (var input = new InputStreamReader(getAssets().open(name), StandardCharsets.UTF_8)) {
      var text = new StringBuilder();
      char[] buffer = new char[8192];
      int count;
      while ((count = input.read(buffer)) != -1) text.append(buffer, 0, count);
      return text.toString();
    }
  }

  private List<LicenseParser.Component> catalog() throws IOException {
    var items = new ArrayList<LicenseParser.Component>();
    items.add(new LicenseParser.Component(getPackageName(), getString(R.string.app_name), "", "MIT",
        null, read("APP_LICENSE.txt")));
    String notices = read("THIRD_PARTY_NOTICES.txt");
    String catalog = read("LICENSE_CATALOG.tsv");
    try {
      items.addAll(LicenseParser.parse(catalog, notices));
    } catch (IllegalArgumentException error) {
      // 将来の書式変更時にも元の帰属表示を失わない。
      items.add(new LicenseParser.Component("notices", getString(R.string.catalog_notices),
          "", "Notice", null, catalog + "\n\n" + notices));
    }
    return items;
  }

  private void index(List<LicenseParser.Component> items) {
    content.addView(label(getString(R.string.catalog_summary, items.size())));
    var results = column();
    var empty = label(getString(R.string.catalog_empty));
    empty.setGravity(Gravity.CENTER);
    empty.setMinimumHeight(dp(120));
    empty.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    var app = new ArrayList<LicenseParser.Component>();
    var libraries = new ArrayList<LicenseParser.Component>();
    for (var item : items) {
      (item.id().equals(getPackageName()) ? app : libraries).add(item);
    }
    var filterApp = section(results, R.string.catalog_app, app);
    var filterLibraries = section(results, R.string.catalog_libraries, libraries);
    Runnable filter = () -> {
      String key = query.trim().toLowerCase(Locale.ROOT);
      boolean hasApp = filterApp.test(key);
      boolean hasLibraries = filterLibraries.test(key);
      empty.setVisibility(hasApp || hasLibraries ? View.GONE : View.VISIBLE);
    };
    if (items.size() >= 4) {
      getLayoutInflater().inflate(R.layout.license_search, content, true);
      EditText search = content.requireViewById(R.id.license_search);
      search.setText(query);
      search.addTextChangedListener(new TextWatcher() {
        public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
        public void onTextChanged(CharSequence value, int start, int before, int count) {}
        public void afterTextChanged(Editable value) {
          query = value.toString();
          scroll.scrollTo(0, 0);
          filter.run();
        }
      });
    }
    content.addView(results);
    content.addView(empty, new LinearLayout.LayoutParams(-1, -2, 1));
    filter.run();
  }

  private record Row(String search, View divider, View view) {}

  // 入力のたびにカードを作り直さず、該当行と区切り線の表示だけを更新する。
  private Predicate<String> section(
      LinearLayout parent, int heading, List<LicenseParser.Component> items) {
    var section = column();
    parent.addView(section);
    TextView title = label(getString(heading));
    title.setTextAppearance(style.TextAppearance_Material3_TitleSmall);
    title.setTextColor(color(androidx.appcompat.R.attr.colorPrimary));
    title.setAccessibilityHeading(true);
    title.setPadding(dp(8), dp(20), dp(8), dp(8));
    section.addView(title);
    var group = card(section);
    var rows = new ArrayList<Row>();
    for (var item : items) {
      var divider = new MaterialDivider(this);
      divider.setDividerInsetStart(dp(16));
      divider.setDividerInsetEnd(dp(16));
      group.addView(divider);
      var line = row(group, item, false);
      line.setOnClickListener(view -> {
        WindowCompat.getInsetsController(getWindow(), content).hide(WindowInsetsCompat.Type.ime());
        startActivity(new Intent(this, LicensesActivity.class).putExtra(SELECTED, item.id()));
      });
      String search = item.title() + " " + item.id() + " " + item.license();
      rows.add(new Row(search.toLowerCase(Locale.ROOT), divider, line));
    }
    return key -> {
      boolean visible = false;
      for (var row : rows) {
        boolean match = row.search().contains(key);
        row.divider().setVisibility(match && visible ? View.VISIBLE : View.GONE);
        row.view().setVisibility(match ? View.VISIBLE : View.GONE);
        visible |= match;
      }
      section.setVisibility(visible ? View.VISIBLE : View.GONE);
      return visible;
    };
  }

  private LinearLayout card(LinearLayout parent) {
    var card = new MaterialCardView(this);
    card.setRadius(dp(20));
    card.setCardElevation(0);
    card.setStrokeWidth(0);
    card.setClipToOutline(true);
    card.setCardBackgroundColor(color(attr.colorSurfaceContainerLow));
    var group = column();
    card.addView(group, -1, -2);
    parent.addView(card, -1, -2);
    return group;
  }

  private View row(LinearLayout parent, LicenseParser.Component item, boolean detail) {
    var row = getLayoutInflater().inflate(R.layout.license_row, parent, false);
    TextView title = row.requireViewById(R.id.catalog_name);
    TextView badge = row.requireViewById(R.id.catalog_badge);
    TextView version = row.requireViewById(R.id.catalog_version);
    TextView note = row.requireViewById(R.id.catalog_note);
    title.setText(item.title());
    badge.setText(item.license());
    version.setText(item.version());
    version.setVisibility(item.version().isEmpty() ? View.GONE : View.VISIBLE);
    if (detail) {
      row.setBackground(null);
      row.setPadding(dp(16), dp(16), dp(16), dp(16));
      row.requireViewById(R.id.catalog_next).setVisibility(View.GONE);
      title.setTextAppearance(style.TextAppearance_Material3_TitleLarge);
      title.setTextColor(color(attr.colorOnSurface));
      badge.setBackgroundTintList(ColorStateList.valueOf(color(attr.colorPrimaryContainer)));
      badge.setTextColor(color(attr.colorOnPrimaryContainer));
      note.setText(item.id());
      note.setVisibility(View.VISIBLE);
    }
    if (item.id().startsWith("io.github.libxposed:api:")) {
      if (detail) note.append("\n");
      note.append(getString(R.string.catalog_reference));
      note.setVisibility(View.VISIBLE);
    }
    parent.addView(row);
    return row;
  }

  private void reader(LicenseParser.Component item) {
    toolbar.setTitle(item.title());
    row(card(content), item, true);
    var body = getLayoutInflater().inflate(R.layout.license_body, content, false);
    TextView text = body.requireViewById(R.id.license_text);
    if (item.notice() != null) {
      var group = new MaterialButtonToggleGroup(this);
      group.setSingleSelection(true);
      group.setSelectionRequired(true);
      int license = option(group, R.string.catalog_body);
      int notice = option(group, R.string.catalog_notices);
      group.check(showingNotice ? notice : license);
      group.addOnButtonCheckedListener((buttons, id, checked) -> {
        if (checked) {
          showingNotice = id == notice;
          text.setText(showingNotice ? item.notice() : item.body());
        }
      });
      var params = new LinearLayout.LayoutParams(-1, -2);
      params.topMargin = dp(12);
      content.addView(group, params);
    }
    text.setText(showingNotice && item.notice() != null ? item.notice() : item.body());
    content.addView(body);
    var copy = toolbar.getMenu().add(android.R.string.copy);
    copy.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
    copy.setOnMenuItemClickListener(action -> {
      var clipboard = getSystemService(ClipboardManager.class);
      if (clipboard != null) {
        clipboard.setPrimaryClip(ClipData.newPlainText(item.title(), text.getText().toString()));
        Snackbar.make(content, R.string.catalog_copied, Snackbar.LENGTH_SHORT).show();
      }
      return true;
    });
  }

  private int option(MaterialButtonToggleGroup group, int title) {
    var button = new MaterialButton(this, null, attr.materialButtonOutlinedStyle);
    button.setId(View.generateViewId());
    button.setText(title);
    group.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
    return button.getId();
  }

  private TextView label(String value) {
    TextView label = new TextView(this);
    label.setTextAppearance(style.TextAppearance_Material3_BodyMedium);
    label.setTextColor(color(attr.colorOnSurfaceVariant));
    label.setText(value);
    return label;
  }

  private LinearLayout column() {
    LinearLayout column = new LinearLayout(this);
    column.setOrientation(LinearLayout.VERTICAL);
    return column;
  }

  private int color(int attribute) {
    return MaterialColors.getColor(this, attribute, "Licenses");
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    out.putString("query", query);
    out.putBoolean("notice", showingNotice);
    out.putInt("offset", scroll.getScrollY());
    super.onSaveInstanceState(out);
  }
}
