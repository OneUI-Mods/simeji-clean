package net.ryuya_dev.simejiclean;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;

public final class ConfigProvider extends ContentProvider {
  public static final Uri URI = Uri.parse("content://" + BuildConfig.APPLICATION_ID + ".config");
  static final Uri STATUS_URI = Uri.withAppendedPath(URI, "status");
  static final String HOST = "com.adamrocker.android.input.simeji";

  @Override
  public boolean onCreate() {
    return true;
  }

  private void authorize() {
    int caller = Binder.getCallingUid();
    if (caller == android.os.Process.myUid()) return;
    try {
      if (caller == getContext().getPackageManager().getApplicationInfo(HOST, 0).uid) return;
    } catch (Exception ignored) {
    }
    throw new SecurityException("Simeji or module app only");
  }

  @Override
  public Cursor query(Uri u, String[] p, String s, String[] a, String sort) {
    authorize();
    // Direct Boot 中でもロック解除前の IME から安全に設定を読み取れるよう DE ストレージを参照する。
    var config = ConfigSnapshot.local(ConfigStorage.config(getContext()));
    MatrixCursor cursor = new MatrixCursor(new String[] {"enabled", "epoch"});
    cursor.addRow(new Object[] {config.enabled() ? 1 : 0, config.epoch()});
    return cursor;
  }

  @Override
  public Bundle call(String method, String arg, Bundle data) {
    authorize();
    if (!"status".equals(method) || data == null)
      throw new IllegalArgumentException("Unknown method");
    var status = ConfigStorage.status(getContext());
    String value = data.getString("state", "error");
    if (!java.util.Set.of("ready", "blocked", "off", "unsupported", "error", "protected")
        .contains(value)) throw new IllegalArgumentException("Unknown status");
    status.edit()
        .putString("state", value)
        .putString("build", data.getString("build", ""))
        .putInt("versionCode", data.getInt("versionCode", -1))
        .putLong("boot", System.currentTimeMillis() - SystemClock.elapsedRealtime())
        .putLong("time", SystemClock.elapsedRealtime())
        .putInt("pid", Binder.getCallingPid())
        .apply();
    long identity = Binder.clearCallingIdentity();
    try {
      getContext().getContentResolver().notifyChange(STATUS_URI, null);
    } finally {
      Binder.restoreCallingIdentity(identity);
    }
    return Bundle.EMPTY;
  }

  @Override
  public String getType(Uri u) {
    return "vnd.android.cursor.item/vnd.simejiclean.config";
  }

  @Override
  public Uri insert(Uri u, ContentValues v) {
    throw new UnsupportedOperationException();
  }

  @Override
  public int update(Uri u, ContentValues v, String s, String[] a) {
    throw new UnsupportedOperationException();
  }

  @Override
  public int delete(Uri u, String s, String[] a) {
    throw new UnsupportedOperationException();
  }
}
