# ==============================================================================
# SimejiClean R8 最適化ルール
# ==============================================================================

# 積極的なインライン化・アクセス最適化・内部パッケージ集約を有効化
-optimizationpasses 5
-allowaccessmodification
# StartupGuard のスタックトレース判定が "net.ryuya_dev.simejiclean" を照合するため、自パッケージ配下へ集約する
-repackageclasses 'net.ryuya_dev.simejiclean.o'

# Vector (libxposed API 102) のエントリーポイントとライフサイクルメソッドを保持
-keep class net.ryuya_dev.simejiclean.LiveHookEntry {
    public <init>();
    public void onModuleLoaded(io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam);
    public void onPackageReady(io.github.libxposed.api.XposedModuleInterface$PackageReadyParam);
    public boolean onHotReloading(io.github.libxposed.api.XposedModuleInterface$HotReloadingParam);
    public void onHotReloaded(io.github.libxposed.api.XposedModuleInterface$HotReloadedParam);
}
-keep class net.ryuya_dev.simejiclean.HookEntry {
    public void onModuleLoaded(io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam);
    public void onPackageReady(io.github.libxposed.api.XposedModuleInterface$PackageReadyParam);
}

# AndroidManifest 登録コンポーネント
-keep class net.ryuya_dev.simejiclean.SimejiCleanApplication { *; }
-keep class net.ryuya_dev.simejiclean.MainActivity { *; }
-keep class net.ryuya_dev.simejiclean.LicensesActivity { *; }
-keep class net.ryuya_dev.simejiclean.ConfigProvider { *; }
-keep class io.github.libxposed.service.XposedProvider { *; }

# libxposed service の Binder / AIDL / Parcelable 境界を保持
-keep class io.github.libxposed.service.XposedServiceHelper {
    static void onBinderReceived(android.os.IBinder);
}
-keep interface io.github.libxposed.service.I* { *; }
-keep class io.github.libxposed.service.I*$* { *; }
-keep class io.github.libxposed.service.* implements android.os.Parcelable {
    public static final ** CREATOR;
}

# compileOnly / 依存ライブラリに対する警告抑止
-dontwarn io.github.libxposed.**
-dontwarn org.luckypray.dexkit.**
-dontwarn org.jf.**
-dontwarn com.google.common.**
-dontwarn javax.annotation.**
