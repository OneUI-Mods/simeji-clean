package net.ryuya_dev.simejiclean;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.widget.PopupWindow;
import java.io.File;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.zip.ZipFile;
import org.jf.dexlib2.*;
import org.jf.dexlib2.iface.ClassDef;
import org.json.*;

/** APK-directory-keyed discovery cache; class names are results, not built-in hook targets. */
final class PopupDiscovery {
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

  static Bindings load(Context context, ClassLoader loader, ApplicationInfo app) throws Exception {
    var resources = context.getResources();
    int searchLayout = resources.getIdentifier("layout_sug_view_container", "layout", app.packageName);
    int campaignLayout = resources.getIdentifier("dialog_by_operate", "layout", app.packageName);
    if (searchLayout == 0 && campaignLayout == 0)
      throw new IllegalStateException("Popup layouts unavailable");
    List<String> apks = new ArrayList<>();
    apks.add(app.sourceDir);
    if (app.splitSourceDirs != null) apks.addAll(Arrays.asList(app.splitSourceDirs));
    String key = key(apks, searchLayout, campaignLayout);
    var cache =
        context
            .createDeviceProtectedStorageContext()
            .getSharedPreferences("net.ryuya_dev.simejiclean.discovery", 0);
    if (key.equals(cache.getString("key", ""))) {
      try {
        JSONObject evidence = new JSONObject(cache.getString("evidence", ""));
        JSONObject search = evidence.optJSONObject("search");
        JSONObject campaign = evidence.optJSONObject("campaign");
        Bindings bindings = new Bindings(
            search != null ? resolve(decode(search), loader) : null,
            campaign != null ? resolveCampaign(decodeCampaign(campaign), loader) : null);
        if (bindings.search() == null && bindings.campaign() == null)
          throw new IllegalStateException("Empty popup cache");
        HookEntry.log("DISCOVERY_CACHE_HIT");
        return bindings;
      } catch (Exception | LinkageError error) {
        cache.edit().clear().apply();
        HookEntry.log("DISCOVERY_CACHE_REJECTED");
      }
    }
    List<ClassDef> classes = new ArrayList<>();
    for (String apk : apks) {
      boolean dex;
      try (ZipFile zip = new ZipFile(apk)) {
        dex =
            zip.stream()
                .anyMatch(e -> e.getName().matches("classes(?:[2-9][0-9]*|1[0-9]+)?\\.dex"));
      }
      if (!dex) continue;
      var container = DexFileFactory.loadDexContainer(new File(apk), Opcodes.getDefault());
      for (String entry : container.getDexEntryNames())
        classes.addAll(container.getEntry(entry).getDexFile().getClasses());
    }
    var searchEvidence = optional("search", () -> DexPopupDiscovery.find(classes, searchLayout));
    var campaignEvidence = optional("campaign", () -> CampaignPopupDiscovery.find(classes, campaignLayout));
    Profile search = searchEvidence == null ? null :
        optional("search", () -> resolve(searchEvidence, loader));
    CampaignProfile campaign = campaignEvidence == null ? null :
        optional("campaign", () -> resolveCampaign(campaignEvidence, loader));
    if (search == null && campaign == null) throw new IllegalStateException("No supported popups");
    JSONObject evidence = new JSONObject();
    if (search != null) evidence.put("search", encode(searchEvidence));
    if (campaign != null) evidence.put("campaign", encodeCampaign(campaignEvidence));
    cache.edit().putString("key", key).putString("evidence", evidence.toString()).apply();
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

  private static String key(List<String> apks, int searchLayout, int campaignLayout) throws Exception {
    StringBuilder text = new StringBuilder("schema=2;search=").append(searchLayout)
        .append(";campaign=").append(campaignLayout);
    for (String path : apks) {
      File file = new File(path);
      text.append('\n')
          .append(path)
          .append(':')
          .append(file.length())
          .append(':')
          .append(file.lastModified());
      try (ZipFile zip = new ZipFile(file)) {
        var entries =
            zip.stream()
                .filter(e -> e.getName().endsWith(".dex"))
                .sorted(Comparator.comparing(java.util.zip.ZipEntry::getName))
                .collect(java.util.stream.Collectors.toList());
        for (var e : entries)
          text.append(':')
              .append(e.getName())
              .append(':')
              .append(e.getCrc())
              .append(':')
              .append(e.getSize());
      }
    }
    return android.util.Base64.encodeToString(
        MessageDigest.getInstance("SHA-256")
            .digest(text.toString().getBytes(StandardCharsets.UTF_8)),
        android.util.Base64.NO_WRAP);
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
