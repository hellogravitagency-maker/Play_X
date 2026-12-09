import java.util.Properties

plugins {
    id("com.android.application")
    id("androidx.baselineprofile")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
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
        versionCode = 9
        versionName = "1.0.8"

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
        unitTests.all {
            it.useJUnitPlatform()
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

val buildGxCryptoNative = tasks.register<Exec>("buildGxCryptoNative") {
    group = "rust"
    description = "Cross-compiles gx_crypto for Android ABIs using cargo-ndk"
    workingDir = rootProject.projectDir
    inputs.dir(gxCryptoCrateDir.dir("src"))
    inputs.file(gxCryptoCrateDir.file("Cargo.toml"))
    inputs.file(rootProject.layout.projectDirectory.file("Cargo.toml"))
    inputs.file(rootProject.layout.projectDirectory.file("Cargo.lock"))
    outputs.dir(jniLibsDir)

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
    outputs.dir(uniffiOutDir)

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

tasks.named("preBuild") {
    dependsOn(generateGxCryptoBindings)
}

dependencies {
    implementation("net.java.dev.jna:jna:5.15.0@aar")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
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
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.vintage:junit-vintage-engine:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    baselineProfile(project(":baselineprofile"))
}

composeCompiler {
    reportsDestination = layout.buildDirectory.dir("compose_compiler")
    metricsDestination = layout.buildDirectory.dir("compose_compiler")
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose_stability.conf"))
}
