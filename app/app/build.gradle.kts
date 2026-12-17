import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    id("com.android.application")
    id("androidx.baselineprofile")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("io.github.takahirom.roborazzi")
}

if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val resolvedSdkDir: String? = localProps.getProperty("sdk.dir") ?: System.getenv("ANDROID_HOME")
val resolvedNdkDir: String? = System.getenv("ANDROID_NDK_HOME")
    ?: resolvedSdkDir?.let { sdk ->
        val ndkRoot = file("$sdk/ndk")
        ndkRoot.listFiles()
            ?.filter { it.isDirectory && file("${it.absolutePath}/source.properties").exists() }
            ?.maxByOrNull { it.name }
            ?.absolutePath
    }
val resolvedCargoBin: String = run {
    val home = System.getenv("CARGO_HOME") ?: "${System.getProperty("user.home")}/.cargo"
    val winExe = file("$home/bin/cargo.exe")
    val unixBin = file("$home/bin/cargo")
    when {
        winExe.exists() -> winExe.absolutePath
        unixBin.exists() -> unixBin.absolutePath
        else -> "cargo"
    }
}
val cargoBinDir: String? = file(resolvedCargoBin).parentFile?.takeIf { it.exists() }?.absolutePath

android {
    namespace = "com.playx.player"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.playx.player"
        minSdk = 26
        targetSdk = 36
        versionCode = 17
        versionName = "1.0.16"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val supabaseUrl = (localProps.getProperty("supabase.url") ?: System.getenv("SUPABASE_URL") ?: "").replace("\"", "\\\"")
        val supabaseAnonKey = (localProps.getProperty("supabase.anonKey") ?: System.getenv("SUPABASE_ANON_KEY") ?: "").replace("\"", "\\\"")
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
    }

    signingConfigs {
        create("release") {
            val keystoreFile = rootProject.file("keystore/playx-release.jks")
            if (keystoreFile.exists()) {
                storeFile = keystoreFile
                storePassword = System.getenv("PLAYX_STORE_PASSWORD") ?: "playxrelease"
                keyAlias = System.getenv("PLAYX_KEY_ALIAS") ?: "playx"
                keyPassword = System.getenv("PLAYX_KEY_PASSWORD") ?: "playxrelease"
            }
        }
    }

    buildTypes {
        debug {
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = false
        }
    }

    baselineProfile {
        dexLayoutOptimization = true
        automaticGenerationDuringBuild = false
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    packaging {
        jniLibs {
            // Compress native .so libraries inside the APK download (cuts OTA download size dramatically).
            useLegacyPackaging = true
            excludes += setOf(
                "**/mips/**",
                "**/mips64/**",
                "**/armeabi/**"
            )
        }
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "DebugProbesKt.bin"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.useJUnitPlatform()
                it.systemProperties["robolectric.pixelCopyRenderMode"] = "hardware"
                it.systemProperties["jna.library.path"] = rootProject.layout.projectDirectory.dir("target/debug").asFile.absolutePath
            }
        }
    }

    sourceSets {
        getByName("main") {
            kotlin.directories.add(layout.buildDirectory.dir("generated/source/uniffi/main/kotlin").get().asFile.absolutePath)
        }
    }
}

androidComponents {
    onVariants { variant ->
        val enableHooks = variant.buildType in setOf("debug", "benchmark", "nonMinifiedRelease", "benchmarkRelease")
        variant.buildConfigFields?.put(
            "ENABLE_BENCHMARK_HOOKS",
            com.android.build.api.variant.BuildConfigField("boolean", enableHooks.toString(), null)
        )
    }
}

val uniffiOutDir = layout.buildDirectory.dir("generated/source/uniffi/main/kotlin")
val jniLibsDir = layout.projectDirectory.dir("src/main/jniLibs")
val gxCryptoCrateDir = rootProject.layout.projectDirectory.dir("crates/gx_crypto")
val gxJamCrateDir = rootProject.layout.projectDirectory.dir("crates/gx_jam")

val buildGxCryptoNative = tasks.register<Exec>("buildGxCryptoNative") {
    group = "rust"
    description = "Cross-compiles gx_crypto for Android ABIs using cargo-ndk"
    workingDir = rootProject.projectDir
    inputs.dir(gxCryptoCrateDir.dir("src"))
    inputs.file(gxCryptoCrateDir.file("Cargo.toml"))
    inputs.file(rootProject.layout.projectDirectory.file("Cargo.toml"))
    inputs.file(rootProject.layout.projectDirectory.file("Cargo.lock"))
    outputs.file(jniLibsDir.file("arm64-v8a/libgx_crypto.so"))
    outputs.file(jniLibsDir.file("armeabi-v7a/libgx_crypto.so"))
    outputs.file(jniLibsDir.file("x86_64/libgx_crypto.so"))

    val ndkPath = resolvedNdkDir
    if (!ndkPath.isNullOrBlank()) {
        environment("ANDROID_NDK_HOME", ndkPath)
    }
    if (!cargoBinDir.isNullOrBlank()) {
        val currentPath = System.getenv("PATH") ?: ""
        environment("PATH", "$cargoBinDir${File.pathSeparator}$currentPath")
    }
    commandLine(
        resolvedCargoBin,
        "ndk",
        "-t", "arm64-v8a",
        "-t", "armeabi-v7a",
        "-t", "x86_64",
        "-o", jniLibsDir.asFile.absolutePath,
        "build",
        "-p", "gx_crypto",
        "--release"
    )
}

val generateGxCryptoBindings = tasks.register<Exec>("generateGxCryptoBindings") {
    group = "rust"
    description = "Generates UniFFI Kotlin bindings for gx_crypto"
    dependsOn(buildGxCryptoNative)
    workingDir = rootProject.projectDir
    inputs.file(jniLibsDir.file("arm64-v8a/libgx_crypto.so"))
    inputs.file(gxCryptoCrateDir.file("uniffi.toml"))
    outputs.file(uniffiOutDir.map { it.file("uniffi/gx_crypto/gx_crypto.kt") })

    if (!cargoBinDir.isNullOrBlank()) {
        val currentPath = System.getenv("PATH") ?: ""
        environment("PATH", "$cargoBinDir${File.pathSeparator}$currentPath")
    }
    commandLine(
        resolvedCargoBin,
        "run",
        "-p", "gx_crypto",
        "--features", "bindgen",
        "--bin", "uniffi-bindgen",
        "--",
        "generate",
        "--library", jniLibsDir.file("arm64-v8a/libgx_crypto.so").asFile.absolutePath,
        "--language", "kotlin",
        "--config", gxCryptoCrateDir.file("uniffi.toml").asFile.absolutePath,
        "--out-dir", uniffiOutDir.get().asFile.absolutePath
    )
}

val buildGxJamNative = tasks.register<Exec>("buildGxJamNative") {
    group = "rust"
    description = "Cross-compiles gx_jam for Android ABIs using cargo-ndk"
    workingDir = rootProject.projectDir
    inputs.dir(gxJamCrateDir.dir("src"))
    inputs.file(gxJamCrateDir.file("Cargo.toml"))
    inputs.file(rootProject.layout.projectDirectory.file("Cargo.toml"))
    inputs.file(rootProject.layout.projectDirectory.file("Cargo.lock"))
    outputs.file(jniLibsDir.file("arm64-v8a/libgx_jam.so"))
    outputs.file(jniLibsDir.file("armeabi-v7a/libgx_jam.so"))
    outputs.file(jniLibsDir.file("x86_64/libgx_jam.so"))

    val ndkPath = resolvedNdkDir
    if (!ndkPath.isNullOrBlank()) {
        environment("ANDROID_NDK_HOME", ndkPath)
    }
    if (!cargoBinDir.isNullOrBlank()) {
        val currentPath = System.getenv("PATH") ?: ""
        environment("PATH", "$cargoBinDir${File.pathSeparator}$currentPath")
    }
    commandLine(
        resolvedCargoBin,
        "ndk",
        "-t", "arm64-v8a",
        "-t", "armeabi-v7a",
        "-t", "x86_64",
        "-o", jniLibsDir.asFile.absolutePath,
        "build",
        "-p", "gx_jam",
        "--release"
    )
}

val generateGxJamBindings = tasks.register<Exec>("generateGxJamBindings") {
    group = "rust"
    description = "Generates UniFFI Kotlin bindings for gx_jam"
    dependsOn(buildGxJamNative)
    workingDir = rootProject.projectDir
    inputs.file(jniLibsDir.file("arm64-v8a/libgx_jam.so"))
    inputs.file(gxJamCrateDir.file("uniffi.toml"))
    outputs.file(uniffiOutDir.map { it.file("com/playx/player/jam/core/gx_jam.kt") })

    if (!cargoBinDir.isNullOrBlank()) {
        val currentPath = System.getenv("PATH") ?: ""
        environment("PATH", "$cargoBinDir${File.pathSeparator}$currentPath")
    }
    commandLine(
        resolvedCargoBin,
        "run",
        "-p", "gx_jam",
        "--features", "bindgen",
        "--bin", "uniffi-bindgen",
        "--",
        "generate",
        "--library", jniLibsDir.file("arm64-v8a/libgx_jam.so").asFile.absolutePath,
        "--crate", "gx_jam",
        "--language", "kotlin",
        "--config", gxJamCrateDir.file("uniffi.toml").asFile.absolutePath,
        "--out-dir", uniffiOutDir.get().asFile.absolutePath
    )
}

val buildGxRustHost = tasks.register<Exec>("buildGxRustHost") {
    group = "rust"
    description = "Builds host gx_crypto and gx_jam CDylibs for JVM unit tests via JNA"
    workingDir = rootProject.projectDir
    inputs.dir(gxCryptoCrateDir.dir("src"))
    inputs.dir(gxJamCrateDir.dir("src"))
    if (!cargoBinDir.isNullOrBlank()) {
        val currentPath = System.getenv("PATH") ?: ""
        environment("PATH", "$cargoBinDir${File.pathSeparator}$currentPath")
    }
    commandLine(
        resolvedCargoBin,
        "build",
        "-p", "gx_crypto",
        "-p", "gx_jam"
    )
}

tasks.named("preBuild") {
    dependsOn(generateGxCryptoBindings, generateGxJamBindings)
}

tasks.withType<Test>().configureEach {
    dependsOn(buildGxRustHost)
}

dependencies {
    implementation("net.java.dev.jna:jna:5.15.0@aar")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.fragment:fragment-ktx:1.8.6")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    implementation("com.google.android.gms:play-services-cast-framework:22.0.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.tracing:tracing-ktx:2.0.5")
    implementation("androidx.metrics:metrics-performance:1.0.0")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.media3:media3-transformer:1.11.1")
    implementation("androidx.media3:media3-effect:1.11.1")
    implementation("androidx.media3:media3-inspector:1.11.1")
    implementation("androidx.media3:media3-inspector-frame:1.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.11.0")

    // GX Jam Phase 3: Serialization, WebRTC, Supabase, CameraX + ML Kit QR, ZXing
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-cbor:1.13.0")
    implementation("io.getstream:stream-webrtc-android:1.3.10")
    implementation(platform("io.github.jan-tennert.supabase:bom:3.9.0"))
    implementation("io.github.jan-tennert.supabase:auth-kt")
    implementation("io.github.jan-tennert.supabase:realtime-kt")
    implementation("io.github.jan-tennert.supabase:functions-kt")
    implementation("io.ktor:ktor-client-okhttp:3.6.2")
    implementation("com.hierynomus:smbj:0.13.0")
    implementation("androidx.camera:camera-core:1.7.0")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("com.google.zxing:core:3.5.4")

    // GX Jam Phase 5: Room + KSP + SQLCipher + Firebase Messaging
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("net.zetetic:sqlcipher-android:4.21.0")
    implementation("androidx.sqlite:sqlite-ktx:2.7.1")
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
    implementation("com.google.firebase:firebase-messaging")

    testImplementation("junit:junit:4.13.2")
    testImplementation("net.java.dev.jna:jna:5.15.0")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.vintage:junit-vintage-engine:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
    testImplementation("org.robolectric:robolectric:4.18")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.79.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.79.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-junit-rule:1.79.0")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.glance:glance-testing:1.1.1")
    testImplementation("androidx.glance:glance-appwidget-testing:1.1.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    baselineProfile(project(":baselineprofile"))
}

abstract class GenerateGxTokensTask : DefaultTask() {
    @get:InputFile
    abstract val tokensFile: RegularFileProperty

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun generate() {
        @Suppress("UNCHECKED_CAST")
        val root = JsonSlurper().parse(tokensFile.get().asFile) as Map<String, Any>
        @Suppress("UNCHECKED_CAST")
        val colors = root["colors"] as Map<String, Map<String, String>>
        @Suppress("UNCHECKED_CAST")
        val typography = root["typography"] as Map<String, Map<String, Any>>
        @Suppress("UNCHECKED_CAST")
        val spacing = root["spacing"] as Map<String, Number>
        @Suppress("UNCHECKED_CAST")
        val radius = root["radius"] as Map<String, Number>
        @Suppress("UNCHECKED_CAST")
        val size = root["size"] as Map<String, Number>
        @Suppress("UNCHECKED_CAST")
        val motion = root["motion"] as Map<String, Any>
        @Suppress("UNCHECKED_CAST")
        val elevation = root["elevation"] as Map<String, Map<String, Number>>

        fun cap(s: String): String = s.replaceFirstChar { it.uppercaseChar() }
        fun weightExpr(w: Int): String = when (w) {
            700 -> "FontWeight.Bold"
            600 -> "FontWeight.SemiBold"
            500 -> "FontWeight.Medium"
            else -> "FontWeight.Normal"
        }

        val sb = StringBuilder()
        sb.appendLine("// @generated from design/design-tokens.json by :app:generateGxTokens. DO NOT EDIT.")
        sb.appendLine("package com.playx.player.ui.theme")
        sb.appendLine()
        sb.appendLine("import androidx.compose.ui.graphics.Color")
        sb.appendLine("import androidx.compose.ui.text.font.FontWeight")
        sb.appendLine("import androidx.compose.ui.unit.dp")
        sb.appendLine("import androidx.compose.ui.unit.sp")
        sb.appendLine()
        sb.appendLine("object GxTokens {")
        sb.appendLine("    object Colors {")
        listOf("light", "dark", "videoHud").forEach { group ->
            sb.appendLine("        object ${cap(group)} {")
            colors.getValue(group).forEach { (k, hex) ->
                sb.appendLine("            val $k: Color = Color($hex)")
            }
            sb.appendLine("        }")
        }
        sb.appendLine("    }")
        sb.appendLine()
        sb.appendLine("    object Type {")
        typography.forEach { (name, spec) ->
            val sz = (spec["size"] as Number).toInt()
            val lh = (spec["lineHeight"] as Number).toInt()
            val wt = (spec["weight"] as Number).toInt()
            val ls = (spec["letterSpacing"] as Number).toDouble()
            sb.appendLine("        val ${name}Size = $sz.sp")
            sb.appendLine("        val ${name}LineHeight = $lh.sp")
            sb.appendLine("        val ${name}Weight = ${weightExpr(wt)}")
            sb.appendLine("        val ${name}LetterSpacing = (${ls}f).sp")
        }
        sb.appendLine("    }")
        sb.appendLine()
        sb.appendLine("    object Spacing {")
        spacing.forEach { (k, v) ->
            val formatted = if (v.toDouble() % 1.0 == 0.0) v.toInt().toString() else v.toDouble().toString()
            sb.appendLine("        val $k = $formatted.dp")
        }
        sb.appendLine("    }")
        sb.appendLine()
        sb.appendLine("    object Radius {")
        radius.forEach { (k, v) ->
            val formatted = if (v.toDouble() % 1.0 == 0.0) v.toInt().toString() else v.toDouble().toString()
            sb.appendLine("        val $k = $formatted.dp")
        }
        sb.appendLine("    }")
        sb.appendLine()
        sb.appendLine("    object Size {")
        size.forEach { (k, v) ->
            if (k == "iconStroke") {
                sb.appendLine("        const val iconStroke = ${v.toFloat()}f")
            } else {
                val formatted = if (v.toDouble() % 1.0 == 0.0) v.toInt().toString() else v.toDouble().toString()
                sb.appendLine("        val $k = $formatted.dp")
            }
        }
        sb.appendLine("    }")
        sb.appendLine()
        sb.appendLine("    object Motion {")
        listOf("microSpring", "uiSpring", "sheetSpring", "majorSpring").forEach { key ->
            @Suppress("UNCHECKED_CAST")
            val sp = motion[key] as Map<String, Number>
            sb.appendLine("        const val ${key}DampingRatio = ${sp.getValue("dampingRatio").toFloat()}f")
            sb.appendLine("        const val ${key}Stiffness = ${sp.getValue("stiffness").toFloat()}f")
        }
        sb.appendLine("        const val fadeDurationMs = ${(motion.getValue("fadeDurationMs") as Number).toInt()}")
        sb.appendLine("        const val hudAutoHideMs = ${(motion.getValue("hudAutoHideMs") as Number).toInt()}")
        sb.appendLine("        const val firstPlayOverlayMs = ${(motion.getValue("firstPlayOverlayMs") as Number).toInt()}")
        sb.appendLine("    }")
        sb.appendLine()
        sb.appendLine("    object Elevation {")
        val fl = elevation.getValue("floating")
        sb.appendLine("        val floatingOffsetY = ${fl.getValue("offsetY").toInt()}.dp")
        sb.appendLine("        val floatingBlur = ${fl.getValue("blur").toInt()}.dp")
        sb.appendLine("        const val floatingShadowAlpha = ${fl.getValue("shadowAlpha").toFloat()}f")
        sb.appendLine("    }")
        sb.appendLine("}")

        val dest = outputFile.get().asFile
        dest.parentFile.mkdirs()
        val nextText = sb.toString()
        if (!dest.exists() || dest.readText() != nextText) {
            dest.writeText(nextText)
        }
    }
}

val generateGxTokens = tasks.register<GenerateGxTokensTask>("generateGxTokens") {
    tokensFile.set(rootProject.file("../design/design-tokens.json"))
    outputFile.set(layout.projectDirectory.file("src/main/java/com/playx/player/ui/theme/GxTokens.kt"))
}

tasks.configureEach {
    if (name == "preBuild" || name.startsWith("ksp")) {
        dependsOn(generateGxTokens)
    }
}

composeCompiler {
    reportsDestination = layout.buildDirectory.dir("compose_compiler")
    metricsDestination = layout.buildDirectory.dir("compose_compiler")
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose_stability.conf"))
}
