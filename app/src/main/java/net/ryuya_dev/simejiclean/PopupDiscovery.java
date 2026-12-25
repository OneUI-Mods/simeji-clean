package net.ryuya_dev.simejiclean;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.widget.PopupWindow;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.json.*;

/** APK・モジュール版・OS フィンガープリント連動の探索キャッシュ。 */
final class PopupDiscovery {
  private static final int SCHEMA_VERSION = 3;
  private static final String PREFS_NAME = "net.ryuya_dev.simejiclean.discovery";

  record Profile(
      Class<?> popup,
      Method gate,
      Method closer,
      Method accessor,
      int cancel,
      List<Executable> callers) {}

  record CampaignProfile(Method filter, Field trigger, List<Executable> callers) {
    boolean isKeyboardCampaign(Object popup) throws IllegalAccessException {
      return popup != null && filter.getDeclaringClass() == popup.getClass()
          && trigger.getInt(popup) == CampaignPopupDiscovery.KEYBOARD;
    }
  }

  record Bindings(Profile search, CampaignProfile campaign) {}

  private static final Pattern DEX_NAME = Pattern.compile("classes(?:[2-9]|[1-9][0-9]+)?\\.dex");

  record DexApk(ZipFile zip, List<? extends ZipEntry> entries) {}

  record TargetInputs(int searchLayout, int campaignLayout, List<DexApk> apks, String key)
      implements AutoCloseable {
    @Override
    public void close() {
      for (DexApk apk : apks) {
        try {
          apk.zip().close();
        } catch (IOException error) {
          HookEntry.log("DISCOVERY_CLOSE_FAILED");
        }
      }
    }
  }

  private static TargetInputs resolveInputs(Context context, ApplicationInfo app) throws Exception {
    var resources = context.getResources();
    int searchLayout = resources.getIdentifier("layout_sug_view_container", "layout", app.packageName);
    int campaignLayout = resources.getIdentifier("dialog_by_operate", "layout", app.packageName);
    if (searchLayout == 0 && campaignLayout == 0)
      throw new IllegalStateException("Popup layouts unavailable");
    List<String> apks = new ArrayList<>();
    apks.add(app.sourceDir);
    if (app.splitSourceDirs != null) apks.addAll(Arrays.asList(app.splitSourceDirs));
    return inspect(BuildConfig.VERSION_CODE, Build.FINGERPRINT, apks, searchLayout, campaignLayout);
  }

  /** ZIP の列挙からキャッシュ復元・再探索まで、すべて探索スレッドで行う。 */
  static Bindings load(Context context, ClassLoader loader, ApplicationInfo app) throws Exception {
    try (var inputs = resolveInputs(context, app)) {
      var cache = context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS_NAME, 0);
      Bindings cached = loadCached(cache, loader, inputs);
      return cached != null ? cached : discoverAndCache(cache, loader, inputs);
    }
  }

  private static Bindings loadCached(
      SharedPreferences cache, ClassLoader loader, TargetInputs inputs) {
    if (!inputs.key().equals(cache.getString("key", ""))) return null;
    try {
      JSONObject evidence = new JSONObject(cache.getString("evidence", ""));
      JSONObject search = evidence.optJSONObject("search");
      JSONObject campaign = evidence.optJSONObject("campaign");
      Bindings bindings =
          new Bindings(
              search != null ? resolve(decode(search), loader) : null,
              campaign != null ? resolveCampaign(decodeCampaign(campaign), loader) : null);
      if (bindings.search() == null && bindings.campaign() == null)
        throw new IllegalStateException("Empty popup cache");
      HookEntry.log("DISCOVERY_CACHE_HIT");
      return bindings;
    } catch (Exception | LinkageError error) {
      cache.edit().clear().commit();
      HookEntry.log("DISCOVERY_CACHE_REJECTED");
      return null;
    }
  }

  private static Bindings discoverAndCache(
      SharedPreferences cache, ClassLoader loader, TargetInputs inputs)
      throws Exception {
    List<ClassDef> classes = new ArrayList<>();
    for (DexApk apk : inputs.apks()) {
      for (ZipEntry entry : apk.entries()) {
        try (var stream = new BufferedInputStream(apk.zip().getInputStream(entry))) {
          classes.addAll(DexBackedDexFile.fromInputStream(Opcodes.getDefault(), stream).getClasses());
        }
      }
    }
    var searchTarget =
        optional("search", () -> DexPopupDiscovery.findTarget(classes, inputs.searchLayout()));
    var campaignTarget =
        optional("campaign", () -> CampaignPopupDiscovery.findTarget(classes, inputs.campaignLayout()));
    var callers = DexPopupDiscovery.collectCallers(
        classes,
        searchTarget == null ? null : searchTarget.gate(),
        campaignTarget == null ? null : campaignTarget.filter());
    // 呼び出し元が不正な機能だけを除外し、もう一方の登録は続ける。
    var searchEvidence = searchTarget == null ? null
        : optional("search", () -> searchTarget.withCallers(callers.search()));
    var campaignEvidence = campaignTarget == null ? null
        : optional("campaign", () -> campaignTarget.withCallers(callers.campaign()));
    Profile search =
        searchEvidence == null ? null : optional("search", () -> resolve(searchEvidence, loader));
    CampaignProfile campaign =
        campaignEvidence == null
            ? null
            : optional("campaign", () -> resolveCampaign(campaignEvidence, loader));
    if (search == null && campaign == null) throw new IllegalStateException("No supported popups");
    JSONObject evidence = new JSONObject();
    if (search != null) evidence.put("search", encode(searchEvidence));
    if (campaign != null) evidence.put("campaign", encodeCampaign(campaignEvidence));
    // 解析結果の欠落を防ぐため同期 commit() で永続化する。
    cache.edit().putString("key", inputs.key()).putString("evidence", evidence.toString()).commit();
    HookEntry.log("DISCOVERY_FOUND search=" + (search != null) + " campaign=" + (campaign != null));
    return new Bindings(search, campaign);
  }

  private static <T> T optional(String name, Callable<T> action) {
    try {
      return action.call();
    } catch (Exception | LinkageError error) {
      HookEntry.log("POPUP_UNAVAILABLE " + name + ": " + error.getClass().getSimpleName());
      return null;
    }
  }

  /**
   * モジュール版・OS フィンガープリント・レイアウト ID・全 APK の DEX メタデータから
   * キャッシュキーを生成する。
   */
  static TargetInputs inspect(
      int moduleVersionCode,
      String fingerprint,
      List<String> apks,
      int searchLayout,
      int campaignLayout)
      throws Exception {
    StringBuilder text =
        new StringBuilder("schema=")
            .append(SCHEMA_VERSION)
            .append(";mod=")
            .append(moduleVersionCode)
            .append(";fp=")
            .append(fingerprint == null ? "" : fingerprint)
            .append(";search=")
            .append(searchLayout)
            .append(";campaign=")
            .append(campaignLayout);
    List<DexApk> sources = new ArrayList<>();
    try {
      for (String path : apks) {
        File file = new File(path);
        text.append('\n').append(path).append(':').append(file.length()).append(':')
            .append(file.lastModified());
        ZipFile zip = new ZipFile(file);
        boolean retained = false;
        try {
          List<ZipEntry> entries = new ArrayList<>();
          var files = zip.entries();
          while (files.hasMoreElements()) {
            ZipEntry entry = files.nextElement();
            if (DEX_NAME.matcher(entry.getName()).matches()) entries.add(entry);
          }
          if (entries.isEmpty()) continue;
          entries.sort(Comparator.comparing(ZipEntry::getName));
          for (ZipEntry entry : entries)
            text.append(':').append(entry.getName()).append(':').append(entry.getCrc())
                .append(':').append(entry.getSize());
          // キャッシュミス時も同じ ZIP とエントリを使い、再列挙しない。
          sources.add(new DexApk(zip, entries));
          retained = true;
        } finally {
          if (!retained) zip.close();
        }
      }
      byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest(text.toString().getBytes(StandardCharsets.UTF_8));
      return new TargetInputs(searchLayout, campaignLayout, sources, Base64.getEncoder().encodeToString(digest));
    } catch (Throwable error) {
      new TargetInputs(searchLayout, campaignLayout, sources, "").close();
      throw error;
    }
  }

  private static Profile resolve(DexPopupDiscovery.Evidence evidence, ClassLoader loader)
      throws Exception {
    Class<?> popup = type(evidence.popup(), loader);
    Method gate = (Method) executable(evidence.gate(), loader),
        closer = (Method) executable(evidence.closer(), loader),
        accessor = (Method) executable(evidence.accessor(), loader);
    if (gate.getReturnType() != int.class
        || gate.getParameterCount() != 1
        || !gate.getParameterTypes()[0].isInterface()
        || !gate.getParameterTypes()[0].isAssignableFrom(popup))
      throw new IllegalStateException("Gate contract changed");
    boolean window = false;
    for (Field field : popup.getDeclaredFields())
      window |= PopupWindow.class.isAssignableFrom(field.getType());
    if (!window
        || !Arrays.equals(closer.getParameterTypes(), new Class<?>[] {Class.class})
        || closer.getReturnType() != void.class
        || !Modifier.isStatic(accessor.getModifiers())
        || accessor.getParameterCount() != 0
        || accessor.getReturnType() != gate.getDeclaringClass()
        || closer.getDeclaringClass() != gate.getDeclaringClass())
      throw new IllegalStateException("Popup manager contract changed");
    Field cancel = gate.getDeclaringClass().getDeclaredField(evidence.cancelField());
    cancel.setAccessible(true);
    if (cancel.getType() != int.class
        || !Modifier.isStatic(cancel.getModifiers())
        || !Modifier.isFinal(cancel.getModifiers())
        || cancel.getInt(null) != 3) throw new IllegalStateException("Native cancellation changed");
    List<Executable> callers = new ArrayList<>();
    for (var signature : evidence.callers()) callers.add(executable(signature, loader));
    if (callers.isEmpty() || callers.size() > 32)
      throw new IllegalStateException("Caller contract changed");
    return new Profile(popup, gate, closer, accessor, 3, List.copyOf(callers));
  }

  private static CampaignProfile resolveCampaign(CampaignPopupDiscovery.Evidence evidence,
      ClassLoader loader) throws Exception {
    Method filter = (Method) executable(evidence.filter(), loader);
    Class<?> popup = filter.getDeclaringClass();
    if (filter.getReturnType() != boolean.class || filter.getParameterCount() != 0
        || Modifier.isStatic(filter.getModifiers())
        || !android.content.DialogInterface.OnCancelListener.class.isAssignableFrom(popup))
      throw new IllegalStateException("Campaign filter contract changed");
    Field trigger = popup.getDeclaredField(evidence.trigger());
    if (trigger.getType() != int.class || Modifier.isStatic(trigger.getModifiers()))
      throw new IllegalStateException("Campaign trigger contract changed");
    trigger.setAccessible(true);
    Field keyboard = popup.getDeclaredField(CampaignPopupDiscovery.KEYBOARD_CONSTANT);
    keyboard.setAccessible(true);
    if (keyboard.getType() != int.class || !Modifier.isStatic(keyboard.getModifiers())
        || !Modifier.isFinal(keyboard.getModifiers())
        || keyboard.getInt(null) != CampaignPopupDiscovery.KEYBOARD)
      throw new IllegalStateException("Keyboard campaign trigger changed");
    List<Executable> callers = new ArrayList<>();
    for (var signature : evidence.callers()) callers.add(executable(signature, loader));
    if (callers.isEmpty() || callers.size() > 32)
      throw new IllegalStateException("Campaign caller contract changed");
    return new CampaignProfile(filter, trigger, List.copyOf(callers));
  }

  private static Executable executable(DexPopupDiscovery.Signature sig, ClassLoader loader)
      throws Exception {
    Class<?> owner = type(sig.owner(), loader);
    Class<?>[] params = new Class<?>[sig.parameters().size()];
    for (int i = 0; i < params.length; i++) params[i] = type(sig.parameters().get(i), loader);
    Executable result;
    if (sig.name().equals("<init>")) result = owner.getDeclaredConstructor(params);
    else {
      Method method = owner.getDeclaredMethod(sig.name(), params);
      if (method.getReturnType() != type(sig.returns(), loader))
        throw new IllegalStateException("Return type changed");
      result = method;
    }
    result.setAccessible(true);
    return result;
  }

  private static Class<?> type(String descriptor, ClassLoader loader)
      throws ClassNotFoundException {
    return switch (descriptor) {
      case "V" -> void.class;
      case "Z" -> boolean.class;
      case "B" -> byte.class;
      case "C" -> char.class;
      case "S" -> short.class;
      case "I" -> int.class;
      case "J" -> long.class;
      case "F" -> float.class;
      case "D" -> double.class;
      default ->
          Class.forName(
              descriptor.startsWith("L")
                  ? descriptor.substring(1, descriptor.length() - 1).replace('/', '.')
                  : descriptor.replace('/', '.'),
              false,
              loader);
    };
  }

  private static JSONObject signature(DexPopupDiscovery.Signature sig) throws JSONException {
    return new JSONObject()
        .put("owner", sig.owner())
        .put("name", sig.name())
        .put("parameters", new JSONArray(sig.parameters()))
        .put("returns", sig.returns());
  }

  private static DexPopupDiscovery.Signature signature(JSONObject object) throws JSONException {
    List<String> parameters = new ArrayList<>();
    JSONArray a = object.getJSONArray("parameters");
    for (int i = 0; i < a.length(); i++) parameters.add(a.getString(i));
    return new DexPopupDiscovery.Signature(
        object.getString("owner"),
        object.getString("name"),
        List.copyOf(parameters),
        object.getString("returns"));
  }

  private static JSONObject encode(DexPopupDiscovery.Evidence e) throws JSONException {
    JSONArray callers = new JSONArray();
    for (var s : e.callers()) callers.put(signature(s));
    return new JSONObject()
        .put("popup", e.popup())
        .put("gate", signature(e.gate()))
        .put("cancel", e.cancelField())
        .put("closer", signature(e.closer()))
        .put("accessor", signature(e.accessor()))
        .put("callers", callers);
  }

  private static DexPopupDiscovery.Evidence decode(JSONObject o) throws JSONException {
    List<DexPopupDiscovery.Signature> callers = new ArrayList<>();
    JSONArray a = o.getJSONArray("callers");
    for (int i = 0; i < a.length(); i++) callers.add(signature(a.getJSONObject(i)));
    return new DexPopupDiscovery.Evidence(
        o.getString("popup"),
        signature(o.getJSONObject("gate")),
        o.getString("cancel"),
        signature(o.getJSONObject("closer")),
        signature(o.getJSONObject("accessor")),
        List.copyOf(callers));
  }

  private static JSONObject encodeCampaign(CampaignPopupDiscovery.Evidence evidence) throws JSONException {
    JSONArray callers = new JSONArray();
    for (var signature : evidence.callers()) callers.put(signature(signature));
    return new JSONObject().put("filter", signature(evidence.filter()))
        .put("trigger", evidence.trigger()).put("callers", callers);
  }

  private static CampaignPopupDiscovery.Evidence decodeCampaign(JSONObject json) throws JSONException {
    JSONArray array = json.getJSONArray("callers");
    List<DexPopupDiscovery.Signature> callers = new ArrayList<>();
    for (int i = 0; i < array.length(); i++) callers.add(signature(array.getJSONObject(i)));
    return new CampaignPopupDiscovery.Evidence(signature(json.getJSONObject("filter")),
        json.getString("trigger"), List.copyOf(callers));
  }

  private PopupDiscovery() {}
}
