package net.ryuya_dev.simejiclean;

import android.os.Bundle;
import android.widget.*;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.*;
import java.nio.charset.StandardCharsets;

public final class LicensesActivity extends AppCompatActivity {
  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    EdgeToEdge.enable(this);
    ScrollView scroll = new ScrollView(this);
    TextView text = new TextView(this);
    text.setTextIsSelectable(true);
    float density = getResources().getDisplayMetrics().density;
    int readingPadding = Math.round(24 * density);
    text.setPadding(readingPadding, readingPadding, readingPadding, readingPadding);
    text.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
    text.setLineSpacing(4 * density, 1);
    int maximumWidth = Math.round(720 * density);
    scroll.addView(text, new FrameLayout.LayoutParams(-1, -2, android.view.Gravity.CENTER_HORIZONTAL));
    scroll.addOnLayoutChangeListener((view, left, top, right, bottom, a, b, c, d) -> {
      int available = right - left - view.getPaddingLeft() - view.getPaddingRight();
      int width = available > maximumWidth ? maximumWidth : -1;
      if (text.getLayoutParams().width != width) {
        text.getLayoutParams().width = width;
        text.requestLayout();
      }
    });
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    var toolbar = new com.google.android.material.appbar.MaterialToolbar(this);
    toolbar.setTitle(R.string.licenses);
    toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
    toolbar.setNavigationContentDescription(android.R.string.cancel);
    toolbar.setNavigationOnClickListener(view -> finish());
    root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    setContentView(root);
    ViewCompat.setOnApplyWindowInsetsListener(
        root,
        (v, i) -> {
          var b =
              i.getInsets(
                  WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
          v.setPadding(b.left, b.top, b.right, b.bottom);
          return i;
        });
    try {
      StringBuilder s = new StringBuilder();
      for (String name : new String[] {"APP_LICENSE.txt", "THIRD_PARTY_NOTICES.txt"})
        try (var in = getAssets().open(name)) {
          java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
          byte[] buffer = new byte[8192];
          int count;
          while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
          s.append(new String(out.toByteArray(), StandardCharsets.UTF_8)).append("\n\n");
        }
      text.setText(s);
    } catch (Exception e) {
      text.setText(e.getClass().getSimpleName());
    }
  }
}
