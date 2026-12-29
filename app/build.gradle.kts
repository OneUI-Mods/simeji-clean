import java.security.MessageDigest
import java.util.Properties

plugins { id("com.android.application") }

val distributionProperties =
    Properties().apply {
        providers.environmentVariable("SIMEJI_CLEAN_SIGNING_PROPERTIES").orNull?.let { path ->
            file(path).inputStream().use { load(it) }
            for (key in listOf("storeFile", "storePassword", "keyAlias", "keyPassword")) {
                check(!getProperty(key).isNullOrBlank()) {
                    "Missing release signing property: $key"
                }
            }
        }
    }
val buildDigest = MessageDigest.getInstance("SHA-256")
// 依存関係だけを変更した場合にも、旧版の状態報告を区別する。
buildDigest.update(project.buildFile.readBytes())

for (source in fileTree("src/main").files.sortedBy { it.relativeTo(projectDir).path }) {
    buildDigest.update(source.relativeTo(projectDir).path.toByteArray())
    buildDigest.update(source.readBytes())
}

android {
    namespace = "net.ryuya_dev.simejiclean"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildFeatures { buildConfig = true }
    defaultConfig {
        applicationId = "net.ryuya_dev.simejiclean"
        minSdk = 31
        targetSdk = 36
        versionCode = 26
        versionName = "0.2.18"
        buildDigest.update("versionCode=$versionCode\nversionName=$versionName\n".toByteArray())
        val buildToken = buildDigest.digest().joinToString("") { "%02x".format(it) }.take(20)
        buildConfigField("String", "BUILD_TOKEN", "\"$buildToken\"")
        ndk {
            // 実機 Galaxy (64bit arm64-v8a) 専用のため不要 ABI を除外
            abiFilters += "arm64-v8a"
        }
    }
    androidResources {
        // 自アプリが提供する全10ロケールを保持
        localeFilters +=
            listOf("en", "ja", "ko", "b+zh+Hans", "b+zh+Hant", "ru", "pt-rBR", "in", "tr", "es")
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    signingConfigs {
        if (!distributionProperties.isEmpty)
            create("distribution") {
                enableV1Signing = false
                enableV2Signing = true
                storeFile = file(distributionProperties.getProperty("storeFile"))
                storePassword = distributionProperties.getProperty("storePassword")
                keyAlias = distributionProperties.getProperty("keyAlias")
                keyPassword = distributionProperties.getProperty("keyPassword")
            }
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("distribution")
            vcsInfo { include = false }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        jniLibs {
            // Xposed/Vector ロードおよび 16KiB アライメント維持のため非圧縮 STORED 配置を維持
            useLegacyPackaging = false
        }
        resources {
            // libxposed メタデータ (META-INF/xposed/**) と assets/** 以外の不要メタデータを除外
            excludes += listOf(
                "DebugProbesKt.bin",
                "kotlin/**",
                "META-INF/*.version",
                "META-INF/androidx/**",
                "META-INF/services/kotlinx.*",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.kotlin_module",
                "kotlin-tooling-metadata.json",
                "META-INF/com/android/build/gradle/app-metadata.properties",
            )
        }
    }
    lint { abortOnError = true }
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
    implementation("dev.ryuya.xposedkit:xposed-runtime-kit:0.2.2")
    implementation("org.smali:dexlib2:2.5.2")
    implementation("com.google.android.material:material:1.14.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.github.libxposed:api:102.0.0")
    testImplementation("com.google.guava:guava:33.8.0-android")
}

val exportRuntimeComponents =
    tasks.register("exportRuntimeComponents") {
        doLast {
            val components =
                configurations
                    .getByName("debugRuntimeClasspath")
                    .resolvedConfiguration
                    .resolvedArtifacts
                    .map { it.moduleVersion.id.toString() }
                    .toSortedSet()
            val file = layout.buildDirectory.file("runtime-components.txt").get().asFile
            file.parentFile.mkdirs()
            file.writeText(components.joinToString("\n") + "\n")
        }
    }
val generatedLicenses = layout.buildDirectory.dir("generated/licenseAssets")

android.sourceSets
    .getByName("main")
    .assets
    .directories
    .add(generatedLicenses.get().asFile.absolutePath)

val dependencyLicenses =
    tasks.register("generateDependencyLicenses") {
        dependsOn(exportRuntimeComponents)
        inputs.file(rootProject.file("third_party/components.tsv"))
        inputs.dir(rootProject.file("third_party"))
        inputs.file(rootProject.file("LICENSE"))
        inputs.file(layout.buildDirectory.file("runtime-components.txt"))
        outputs.dir(generatedLicenses)
        doLast {
            val rows =
                rootProject
                    .file("third_party/components.tsv")
                    .readLines()
                    .filter { it.isNotBlank() && !it.startsWith("#") }
                    .map { it.split('\t') }
            val licensed = rows.map { it[0] }.toSet()
            val actual =
                layout.buildDirectory
                    .file("runtime-components.txt")
                    .get()
                    .asFile
                    .readLines()
                    .filter { it.isNotBlank() }
                    .toSet() + "io.github.libxposed:api:102.0.0"
            check(actual == licensed) {
                "Review dependency licenses: missing=${actual-licensed}; obsolete=${licensed-actual}"
            }
            val out = generatedLicenses.get().asFile
            out.mkdirs()
            rootProject.file("LICENSE").copyTo(out.resolve("APP_LICENSE.txt"), true)
            val notices = buildString {
                append(
                    "Bundled runtime dependencies (including transitive dependencies), plus compile-only Xposed API.\n\n",
                )
                append(
                    "AndroidX / Material: The Android Open Source Project and respective contributors.\nKotlin / coroutines / annotations: JetBrains and respective contributors.\nGuava / Error Prone / J2ObjC / JSpecify: Google and respective contributors.\nlibxposed API and service: libxposed contributors.\n\n",
                )
                for (name in rows.map { it[2] }.distinct()) {
                    append("\n===== $name =====\n\n")
                    append(rootProject.file("third_party/$name").readText())
                }
            }
            out.resolve("THIRD_PARTY_NOTICES.txt").writeText(notices)
            // 同じライセンス種別でも帰属先ごとに異なる本文を正しく参照する。
            rootProject.file("third_party/components.tsv").copyTo(out.resolve("LICENSE_CATALOG.tsv"), true)
        }
    }

tasks.named("preBuild").configure { dependsOn(dependencyLicenses) }
