import java.util.Properties
import javax.inject.Inject

fun readXcconfigValue(file: File, key: String): String? {
    if (!file.exists()) return null
    return file.readLines()
        .asSequence()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains('=') }
        .map { line ->
            val separatorIndex = line.indexOf('=')
            line.substring(0, separatorIndex).trim() to line.substring(separatorIndex + 1).trim()
        }
        .firstOrNull { (entryKey, _) -> entryKey == key }
        ?.second
}

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.sentry.android.gradle)
    alias(libs.plugins.androidx.baselineprofile)
}

val localProps = Properties().apply {
    val propsFile = rootProject.file("local.properties")
    if (propsFile.exists()) propsFile.inputStream().use { load(it) }
}
fun envOrLocalProperty(key: String): String? =
    providers.environmentVariable(key).orNull?.trim()?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(key)?.trim()?.takeIf { it.isNotBlank() }

fun isTruthyEnvOrLocal(key: String): Boolean =
    when (envOrLocalProperty(key)?.lowercase()) {
        "1", "true", "yes", "y", "on" -> true
        else -> false
    }

fun resolveKeystoreFile(path: String): File? {
    val asFile = File(path)
    val resolved = if (asFile.isAbsolute) asFile else rootProject.file(path)
    return resolved.takeIf { it.isFile }
}

val releaseStoreFilePath = envOrLocalProperty("NUVIO_RELEASE_STORE_FILE")
val releaseStorePassword = envOrLocalProperty("NUVIO_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = envOrLocalProperty("NUVIO_RELEASE_KEY_ALIAS")
val releaseKeyPassword = envOrLocalProperty("NUVIO_RELEASE_KEY_PASSWORD")
val releaseKeystore = releaseStoreFilePath?.let(::resolveKeystoreFile)
val hasCompleteReleaseSigning =
    releaseKeystore != null &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()
val requireProductionSigning = isTruthyEnvOrLocal("STREAMBRIDGE_REQUIRE_PRODUCTION_SIGNING")
if (requireProductionSigning && !hasCompleteReleaseSigning) {
    error(
        "Production release requires NUVIO_RELEASE_STORE_FILE (existing keystore), " +
            "NUVIO_RELEASE_STORE_PASSWORD, NUVIO_RELEASE_KEY_ALIAS, and " +
            "NUVIO_RELEASE_KEY_PASSWORD via environment or local.properties. " +
            "Debug-signed APKs are not production artifacts. See docs/SIGNING.md.",
    )
}

val sentryAuthToken = envOrLocalProperty("SENTRY_AUTH_TOKEN")
val sentryOrg = envOrLocalProperty("SENTRY_ORG")
val sentryProject = envOrLocalProperty("SENTRY_PROJECT")
val sentryMappingUploadEnabled = sentryAuthToken != null && sentryOrg != null && sentryProject != null
val appVersionConfigFile = rootProject.file("iosApp/Configuration/Version.xcconfig")
// StreamBridge's own user-facing version (see streambridge.version.properties).
// Keep this ahead of Enhanced's `nuvio.app.versionName` so we never ship Nuvio's
// version number as StreamBridge's.
val streamBridgeProps = Properties().apply {
    val f = rootProject.file("streambridge.version.properties")
    if (f.exists()) f.inputStream().use(::load)
}
val releaseAppVersionName = streamBridgeProps.getProperty("STREAMBRIDGE_VERSION_NAME")?.trim()?.takeIf { it.isNotBlank() }
    ?: providers.gradleProperty("nuvio.app.versionName").orNull
    ?: readXcconfigValue(appVersionConfigFile, "MARKETING_VERSION")
    ?: error("MARKETING_VERSION is missing from ${appVersionConfigFile.path}")
val releaseAppVersionCode = streamBridgeProps.getProperty("STREAMBRIDGE_VERSION_CODE")?.trim()?.toIntOrNull()
    ?: readXcconfigValue(appVersionConfigFile, "CURRENT_PROJECT_VERSION")?.toIntOrNull()
    ?: error("CURRENT_PROJECT_VERSION is missing or invalid in ${appVersionConfigFile.path}")
val requestedTaskNames = gradle.startParameter.taskNames.map { it.substringAfterLast(':') }
// Explicit, device-testing-only opt-in. Do not permit this mode on any release task.
val fastTestArm64 = providers.gradleProperty("streambridge.fastTestArm64")
    .map(String::toBooleanStrict).getOrElse(false)
if (fastTestArm64) {
    require(requestedTaskNames.isNotEmpty() && requestedTaskNames.all { it == "assembleFullDebug" }) {
        "ARM64 fast-test mode is only for :androidApp:assembleFullDebug; use the regular pipeline for releases."
    }
}
// Only the opt-in test path uses an explicitly generated runner-local key.
// Never derive it from a production signing secret or alter regular signing.
val fastTestKeystore = if (fastTestArm64) {
    require(!requireProductionSigning) { "Fast test cannot use production signing" }
    providers.environmentVariable("STREAMBRIDGE_FAST_TEST_KEYSTORE").orNull
        ?.let(::resolveKeystoreFile)
        ?: error("Fast test requires an existing temporary debug keystore")
} else null
val packagedAbis = if (fastTestArm64) listOf("arm64-v8a")
    else listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")

/**
 * NDK selection.
 *
 * AGP resolves an NDK while *configuring* every variant, so a broken
 * `$ANDROID_HOME/ndk/<version>` directory (one without `source.properties`)
 * fails the whole build -- including the unit-test task -- with
 * `[CXX1101] NDK ... did not have a source.properties file`, which is exactly
 * what happened on f41ea7a (issue #309).
 *
 * `scripts/setup-android-sdk.sh` repairs the image and exports the version it
 * validated as ANDROID_NDK_VERSION. When that variable is present the build
 * uses that exact NDK and fails early with an actionable message if the
 * directory is not usable, instead of letting AGP pick an arbitrary NDK from
 * the image. Locally (variable absent) AGP keeps its normal behaviour.
 */
val validatedNdkVersion = providers.environmentVariable("ANDROID_NDK_VERSION").orNull
    ?.trim()?.takeIf { it.isNotBlank() }
val validatedNdkDirectory = validatedNdkVersion?.let { version ->
    val sdkRoot = providers.environmentVariable("ANDROID_HOME").orNull
        ?: providers.environmentVariable("ANDROID_SDK_ROOT").orNull
    sdkRoot?.let { File(it, "ndk/$version") }
}
if (validatedNdkVersion != null) {
    val usable = validatedNdkDirectory?.let { dir ->
        File(dir, "source.properties").isFile && File(dir, "ndk-build").exists()
    } == true
    check(usable) {
        "ANDROID_NDK_VERSION=$validatedNdkVersion does not name a usable NDK " +
            "under ${validatedNdkDirectory ?: "<ANDROID_HOME>/ndk"}. Run " +
            "scripts/setup-android-sdk.sh to install and validate it."
    }
}

val buildsReleaseApks = requestedTaskNames.any {
    it.startsWith("assemble", ignoreCase = true) && it.endsWith("Release", ignoreCase = true)
}

android {
    namespace = "com.nuvio.android"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    compileSdkMinor = libs.versions.android.compileSdkMinor.get().toInt()
    // Pin the NDK that CI validated rather than whichever one AGP finds. Both
    // the CMake/lipmpv module and the cargo-ndk task use this.
    validatedNdkVersion?.let { ndkVersion = it }

    signingConfigs {
        if (fastTestKeystore != null) {
            getByName("debug") {
                storeFile = fastTestKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
                enableV2Signing = true
                enableV3Signing = true
            }
        }
        if (hasCompleteReleaseSigning) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    defaultConfig {
        applicationId = "com.streambridge.app"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = releaseAppVersionCode
        versionName = releaseAppVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        if (fastTestArm64) ndk { abiFilters += packagedAbis }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("full") {
            dimension = "distribution"
            // Only the sideload distribution can load CloudStream .cs3 packages,
            // so only it needs the keep rules that make dynamically loaded
            // provider bytecode resolve against the embedded runtime.
            proguardFile("../composeApp/proguard-cloudstream-full.pro")
        }
        create("playstore") {
            dimension = "distribution"
        }
    }

    sourceSets.getByName("full") {
        manifest.srcFile("src/full/AndroidManifest.xml")
        jniLibs.directories.add("../composeApp/src/full/jniLibs")
    }

    // Subtitle playback/settings instrumented tests read these fixtures.
    sourceSets.getByName("androidTest").assets.directories.add("../testFixtures")

    // The Usenet engine executable, downloaded and verified by native/usenet/android.gradle.kts,
    // and its license notices.
    sourceSets.getByName("main") {
        jniLibs.directories.add("build/generated/usenet/jniLibs")
        assets.directories.add("../native/usenet/licenses")
    }
    // The committed baseline profiles below are what the release build compiles
    // into the APK; without this directory they would be silently ignored.
    sourceSets.getByName("main").baselineProfiles.directories.add("src/main/generated/baselineProfiles")

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // Also extracts the Usenet engine to nativeLibraryDir, where it can be executed.
            useLegacyPackaging = true
            // Packaged exactly as published, so its checksum stays verifiable.
            keepDebugSymbols += "**/libnuvio_usenet.so"
            // Audio Sync uses the JNI API (com.k2fsa.sherpa.onnx loads
            // "sherpa-onnx-jni"); these unused native APIs duplicate runtime code.
            // Both link sherpa-onnx-core statically, so they are siblings of the JNI
            // library rather than dependencies of it and nothing here can load them.
            // Matches Nuvio Official 1.1.0-beta.4 androidApp/build.gradle.kts.
            excludes += listOf("lib/*/libsherpa-onnx-c-api.so", "lib/*/libsherpa-onnx-cxx-api.so")
            pickFirsts += listOf(
                "lib/*/libc++_shared.so",
                "lib/*/libavcodec.so",
                "lib/*/libavutil.so",
                "lib/*/libswscale.so",
                "lib/*/libswresample.so"
            )
        }
    }

    androidResources {
        noCompress += "cvr"
    }

    externalNativeBuild {
        cmake {
            // Built by the upstream 0.6.2 libmpv-libass feature: ass_surface.c
            // wraps the libass symbols that libmpv already ships on device.
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    splits {
        abi {
            // Same as NuvioMobile: assemble*Release emits one APK per ABI.
            // A universal APK packs libnuvio_engine + Media3 JNI + libmpv +
            // QuickJS for four ABIs and is ~3–4× the download size. The
            // in-app updater selects the GitHub asset whose name contains
            // the device ABI. Signing is independent of this split.
            isEnable = buildsReleaseApks
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = false
        }
    }

    buildTypes {
        getByName("release") {
            val minifyRelease = providers.gradleProperty("releaseMinifyEnabled")
                .map(String::toBooleanStrict)
                .getOrElse(true)
            isMinifyEnabled = minifyRelease
            isShrinkResources = minifyRelease
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "../composeApp/proguard-rules.pro",
            )
            signingConfig = if (hasCompleteReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            ndk {
                debugSymbolLevel = "FULL"
            }
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

/**
 * Upstream 0.6.6 native module: `native/` is a Cargo workspace whose
 * `aiostreams-native-android` crate (JNI: seek-bar thumbnails, Matroska/MP4
 * container indexes) is compiled for every packaged ABI. Built with
 * `cargo ndk` because AGP's own NDK integration cannot consume a Rust cdylib.
 * The CI workflows install the Rust targets and cargo-ndk first.
 */
@CacheableTask
abstract class CargoNdkBuild @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Internal
    abstract val workspace: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val crate: Property<String>

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Internal
    abstract val ndk: DirectoryProperty

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:OutputDirectory
    abstract val jniLibs: DirectoryProperty

    @TaskAction
    fun build() {
        val out = jniLibs.get().asFile.apply {
            deleteRecursively()
            mkdirs()
        }
        exec.exec {
            workingDir = workspace.get().asFile
            environment("ANDROID_NDK_HOME", ndk.get().asFile.path)
            commandLine(
                listOf(cargo(), "ndk", "--platform", minSdk.get().toString()) +
                    abis.get().flatMap { listOf("-t", it) } +
                    listOf("-o", out.path, "build", "--release", "-p", crate.get()),
            )
        }
    }

    private fun cargo(): String {
        val home = System.getenv("CARGO_HOME")?.let(::File) ?: File(System.getProperty("user.home"), ".cargo")
        val name = if (System.getProperty("os.name").startsWith("Windows")) "cargo.exe" else "cargo"
        return File(home, "bin/$name").takeIf { it.exists() }?.path ?: "cargo"
    }
}

val nativeSources = rootProject.layout.projectDirectory.dir("native")
val rust = tasks.register<CargoNdkBuild>("buildRust") {
    workspace = nativeSources
    sources.from(fileTree(nativeSources) { exclude("target/**", "**/*.md") })
    crate = "aiostreams-native-android"
    abis = packagedAbis
    minSdk = libs.versions.android.minSdk.get().toInt()
    ndkVersion = androidComponents.sdkComponents.ndkDirectory.map { it.asFile.name }
    ndk = androidComponents.sdkComponents.ndkDirectory
    jniLibs = layout.buildDirectory.dir("cargo/jniLibs")
}

androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.applicationId.set("com.streambridge.app")
    }
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(rust, CargoNdkBuild::jniLibs)
    }
}

sentry {
    includeProguardMapping.set(true)
    autoUploadProguardMapping.set(sentryMappingUploadEnabled)
    uploadNativeSymbols.set(false)
    autoUploadNativeSymbols.set(false)
    includeNativeSources.set(false)
    includeSourceContext.set(false)
    autoUploadSourceContext.set(false)
    includeDependenciesReport.set(false)
    telemetry.set(false)
    sentryAuthToken?.let(authToken::set)
    sentryOrg?.let(org::set)
    sentryProject?.let(projectName::set)
    ignoredBuildTypes.set(setOf("debug"))
    autoInstallation {
        enabled.set(false)
    }
    tracingInstrumentation {
        enabled.set(false)
    }
}

baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
    automaticGenerationDuringBuild = false
    baselineProfileOutputDir = "generated/baselineProfiles"
}

dependencies {
    implementation(project(":composeApp"))
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    implementation(libs.androidx.appcompat)

    // CloudStream compatibility runtime (GPL-3.0), sideload distribution only.
    //
    // This must be declared here, on the application module, in addition to
    // composeApp. A local .aar file dependency of a Kotlin Multiplatform
    // library source set is not reliably exported to the consuming
    // application's runtime classpath, so composeApp compiled against it while
    // the APK shipped without it: every plugin load would then fail on device
    // with NoClassDefFoundError for BasePlugin, even though CI was green.
    //
    // `fullImplementation` keeps it strictly out of the Play Store variant, so
    // the no-DEX boundary is unchanged. Integrity is still enforced by
    // :composeApp:verifyCloudStreamRuntime against the pinned SHA-256.
    "fullImplementation"(files("../composeApp/libs/cloudstream-runtime-api-4.8.0-3496e5f.aar"))
    // Libraries that dynamically loaded plugin bytecode resolves by its
    // original JVM names; unreachable to R8's static analysis.
    "fullImplementation"("com.fasterxml.jackson.module:jackson-module-kotlin:2.13.1")
    "fullImplementation"("org.jsoup:jsoup:1.22.1")
    "fullImplementation"("com.github.Blatzar:NiceHttp:0.4.18")
    "fullImplementation"("me.xdrop:fuzzywuzzy:1.4.0")
    "fullImplementation"("org.mozilla:rhino:1.8.1")
    "fullImplementation"("dev.whyoleg.cryptography:cryptography-core:0.6.0")
    "fullImplementation"("dev.whyoleg.cryptography:cryptography-provider-optimal:0.6.0")

    implementation(libs.compose.runtime)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    debugImplementation(libs.compose.uiTooling)
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation(libs.androidx.testExt.junit)
    androidTestImplementation(libs.androidx.activity.compose)
    androidTestImplementation(libs.compose.foundation)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:${libs.versions.composeMultiplatform.get()}")
    debugImplementation("androidx.compose.ui:ui-test-manifest:${libs.versions.composeMultiplatform.get()}")
}

// The Usenet engine is a prebuilt PIE executable per ABI, downloaded and verified at build time,
// or built from source with -PbuildUsenetFromSource=true.
extra["streambridgePackagedAbis"] = packagedAbis
extra["usenetSdkDirectory"] = androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath
extra["usenetNdkVersion"] = android.ndkVersion
apply(from = rootProject.file("native/usenet/android.gradle.kts"))
