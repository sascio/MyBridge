import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import java.io.File
import java.io.StringReader
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties

abstract class DownloadAudioSyncRuntimeTask : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:Input
    abstract val sha256: Property<String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun download() {
        val aar = outputFile.get().asFile
        aar.parentFile.mkdirs()
        val partial = File(aar.path + ".part")
        val url = URI(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/v${version.get()}/sherpa-onnx-${version.get()}.aar",
        )
        try {
            url.toURL().openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 60_000
            }.getInputStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(partial.readBytes()).joinToString("") { "%02x".format(it) }
            check(digest == sha256.get()) { "Checksum mismatch for $url" }
            Files.move(partial.toPath(), aar.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            partial.delete()
        }
    }
}

// Pinned speech runtime for on-device AudioSync ASR. Downloaded only when a build
// needs it, and the upstream release is verified against its checksum before use.
val sherpaOnnxVersion = "1.13.8"
val sherpaOnnxSha256 = "633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96"
val sherpaOnnxAar = layout.buildDirectory.file("audio-sync/sherpa-onnx-$sherpaOnnxVersion.aar")
val downloadAudioSyncRuntime = tasks.register<DownloadAudioSyncRuntimeTask>("downloadAudioSyncRuntime") {
    version.set(sherpaOnnxVersion)
    sha256.set(sherpaOnnxSha256)
    outputFile.set(sherpaOnnxAar)
}

abstract class GenerateRuntimeConfigsTask : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:InputFiles
    abstract val localPropertiesFile: RegularFileProperty

    @get:Input
    abstract val appVersionName: Property<String>

    @get:Input
    abstract val appVersionCode: Property<Int>

    /**
     * Identifies a CI-built APK, for telling artifacts apart on a device.
     *
     * CI sets STREAMBRIDGE_CI_BUILD to `<commit>-run<id>`; nothing else sets it, so
     * local and release builds generate an empty string and the About footer is
     * unchanged. It does not affect versionName/versionCode on purpose: a test
     * build must not look like a release, and must not require a version bump.
     */
    @get:Input
    abstract val ciBuildStamp: Property<String>

    @get:Input
    abstract val supabaseUrl: Property<String>

    @get:Input
    abstract val supabaseAnonKey: Property<String>

    @get:Input
    abstract val supabaseFallbackUrl: Property<String>

    @get:Input
    abstract val sentryDsn: Property<String>

    @get:Input
    abstract val sentryEnvironment: Property<String>

    @get:Input
    abstract val nuvioUpstreamRelease: Property<String>

    @get:Input
    abstract val nuvioUpstreamCommit: Property<String>

    @get:Input
    abstract val traktClientId: Property<String>

    @get:Input
    abstract val traktClientSecret: Property<String>

    @get:Input
    abstract val traktRedirectUri: Property<String>

    @get:Input
    abstract val wetrakrApiKey: Property<String>

    @get:Input
    abstract val mdblistApiKey: Property<String>

    @get:Input
    abstract val simklClientId: Property<String>

    @get:Input
    abstract val simklRedirectUri: Property<String>

    @get:Input
    abstract val simklAppName: Property<String>

    @get:Input
    abstract val introDbApiUrl: Property<String>

    @get:Input
    abstract val imdbRatingsApiBaseUrl: Property<String>

    @get:Input
    abstract val imdbTapframeApiBaseUrl: Property<String>

    @get:Input
    abstract val omdbApiKey: Property<String>

    @get:Input
    abstract val premiumizeClientId: Property<String>

    @get:Input
    abstract val contributionsUrl: Property<String>

    @get:Input
    abstract val supportersWallUrl: Property<String>

    @get:Input
    abstract val donationsBaseUrl: Property<String>

    @get:Input
    abstract val donationsDonateUrl: Property<String>

    @get:Input
    abstract val mdblistClientId: Property<String>

    /**
     * Optional per-build overrides for the OAuth client registrations of providers
     * whose client id is compiled into the app (AniList, WeTrakr). Empty means
     * "use the registration that is compiled in", so an unset value reproduces the
     * previous behaviour byte for byte. These are client ids only: neither provider
     * uses a client secret for the flows this app implements (AniList implicit
     * token grant, WeTrakr device authorization grant).
     */
    @get:Input
    abstract val anilistClientId: Property<String>

    @get:Input
    abstract val wetrakrClientId: Property<String>

    // Base URL of the StreamBridge GIF search proxy (NOT a secret). The provider key
    // lives only on that server. Blank means GIF search is not configured.
    @get:Input
    abstract val gifSearchProxyUrl: Property<String>

    /**
     * Escapes a resolved config value for embedding in a Kotlin string literal.
     * Without this, a value containing a quote, backslash or `$` produces a generated
     * file that either fails to compile or silently truncates the credential.
     */
    private fun Property<String>.asKotlinLiteral(): String = get().asKotlinLiteral()

    /** Escapes an already-resolved value for a generated Kotlin string literal. */
    private fun String.asKotlinLiteral(): String = this
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("$", "\${'$'}")
        .replace("\n", "\\n")
        .replace("\r", "\\r")

    // From NuvioMobile-Enhanced: personal TMDB API key override (TmdbSettingsRepository
    // falls back to this build-time key when the user has not set their own).
    @get:Input
    abstract val tmdbApiKey: Property<String>

    @TaskAction
    fun generate() {
        val outDir = outputDir.get().asFile
        outDir.resolve("com/nuvio/app/core/network").apply {
            mkdirs()
            resolve("SupabaseConfig.kt").writeText(
                """
                |package com.nuvio.app.core.network
                |
                |object SupabaseConfig {
                |    const val URL = "${supabaseUrl.get()}"
                |    const val ANON_KEY = "${supabaseAnonKey.get()}"
                |    const val FALLBACK_URL = "${supabaseFallbackUrl.get()}"
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/core/diagnostics").apply {
            mkdirs()
            resolve("SentryConfig.kt").writeText(
                """
                |package com.nuvio.app.core.diagnostics
                |
                |object SentryConfig {
                |    const val DSN = "${sentryDsn.get()}"
                |    const val ENVIRONMENT = "${sentryEnvironment.get()}"
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/tmdb").apply {
            mkdirs()
            resolve("TmdbConfig.kt").writeText(
                """
                |package com.nuvio.app.features.tmdb
                |
                |object TmdbConfig {
                |    const val API_KEY = "${tmdbApiKey.asKotlinLiteral()}"
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/trakt").apply {
            mkdirs()
            resolve("TraktConfig.kt").writeText(
                """
                |package com.nuvio.app.features.trakt
                |
                |import com.nuvio.app.core.credentials.CredentialKey
                |import com.nuvio.app.core.credentials.IntegrationCredentials
                |
                |/**
                | * Effective Trakt credentials.
                | *
                | * [BUILD_CLIENT_ID] / [BUILD_CLIENT_SECRET] / [BUILD_REDIRECT_URI] are what
                | * the release build compiled in. The public values below prefer a
                | * credential the user entered in Settings on this device, because a user
                | * who types one is deliberately replacing the compiled-in registration.
                | * See IntegrationCredentials for the precedence rules.
                | */
                |object TraktConfig {
                |    const val BUILD_CLIENT_ID = "${traktClientId.asKotlinLiteral()}"
                |    const val BUILD_CLIENT_SECRET = "${traktClientSecret.asKotlinLiteral()}"
                |    const val BUILD_REDIRECT_URI = "${traktRedirectUri.asKotlinLiteral()}"
                |
                |    val CLIENT_ID: String
                |        get() = IntegrationCredentials.value(CredentialKey.TRAKT_CLIENT_ID)
                |
                |    /** Optional: only applications registered before 2026-10-01 have one. */
                |    val CLIENT_SECRET: String
                |        get() = IntegrationCredentials.value(CredentialKey.TRAKT_CLIENT_SECRET)
                |
                |    val REDIRECT_URI: String
                |        get() = IntegrationCredentials.value(CredentialKey.TRAKT_REDIRECT_URI)
                |            .ifBlank { BUILD_REDIRECT_URI }
                |            .ifBlank { "nuvio://auth/trakt" }
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/simkl").apply {
            mkdirs()
            resolve("SimklConfig.kt").writeText(
                """
                |package com.nuvio.app.features.simkl
                |
                |import com.nuvio.app.core.credentials.CredentialKey
                |import com.nuvio.app.core.credentials.IntegrationCredentials
                |
                |/**
                | * Effective Simkl credentials. [BUILD_CLIENT_ID] is the compiled-in value;
                | * [CLIENT_ID] additionally honours a value entered in Settings.
                | */
                |object SimklConfig {
                |    const val BUILD_CLIENT_ID = "${simklClientId.asKotlinLiteral()}"
                |    const val REDIRECT_URI = "${simklRedirectUri.asKotlinLiteral()}"
                |    const val APP_NAME = "${simklAppName.asKotlinLiteral()}"
                |
                |    val CLIENT_ID: String
                |        get() = IntegrationCredentials.value(CredentialKey.SIMKL_CLIENT_ID)
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/mdblist").apply {
            mkdirs()
            resolve("MdbListConfig.kt").writeText(
                """
                |package com.nuvio.app.features.mdblist
                |
                |import com.nuvio.app.core.credentials.CredentialKey
                |import com.nuvio.app.core.credentials.IntegrationCredentials
                |
                |/**
                | * Effective MDBList credentials.
                | *
                | * [BUILD_CLIENT_ID] is the OAuth device-flow client id compiled into the build
                | * (public: there is no client secret). [API_KEY] is the optional personal API
                | * key used for rating lookups; it is never required for the OAuth sign-in.
                | */
                |object MdbListConfig {
                |    const val BUILD_CLIENT_ID = "${mdblistClientId.asKotlinLiteral()}"
                |
                |    val CLIENT_ID: String
                |        get() = IntegrationCredentials.value(CredentialKey.MDBLIST_CLIENT_ID)
                |
                |    val API_KEY: String
                |        get() = IntegrationCredentials.value(CredentialKey.MDBLIST_API_KEY)
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/profiles").apply {
            mkdirs()
            resolve("GifSearchConfig.kt").writeText(
                """
                |package com.nuvio.app.features.profiles
                |
                |object GifSearchConfig {
                |    const val PROXY_URL = "${gifSearchProxyUrl.asKotlinLiteral()}"
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/player/skip").apply {
            mkdirs()
            resolve("IntroDbConfig.kt").writeText(
                """
                |package com.nuvio.app.features.player.skip
                |
                |object IntroDbConfig {
                |    const val URL = "${introDbApiUrl.get()}"
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/details").apply {
            mkdirs()
            resolve("ImdbEpisodeRatingsConfig.kt").writeText(
                """
                |package com.nuvio.app.features.details
                |
                |object ImdbEpisodeRatingsConfig {
                |    const val IMDB_RATINGS_API_BASE_URL = "${imdbRatingsApiBaseUrl.get()}"
                |    const val IMDB_TAPFRAME_API_BASE_URL = "${imdbTapframeApiBaseUrl.get()}"
                |    const val OMDB_API_KEY = "${omdbApiKey.get()}"
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/debrid").apply {
            mkdirs()
            resolve("PremiumizeConfig.kt").writeText(
                """
                |package com.nuvio.app.features.debrid
                |
                |object PremiumizeConfig {
                |    const val CLIENT_ID = "${premiumizeClientId.get()}"
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/core/build").apply {
            mkdirs()
            resolve("TrackingClientOverrides.kt").writeText(
                """
                |package com.nuvio.app.core.build
                |
                |/**
                | * Optional build-time overrides for tracking client registrations whose ids
                | * are otherwise compiled into the app (AniList, WeTrakr).
                | *
                | * The OAuth server decides what application name to show on its consent or
                | * activation page from the client id alone: the name is stored in that
                | * provider's own registration, never sent by this app. Registering a
                | * "StreamBridge" client therefore only changes the displayed branding once
                | * its id is supplied here.
                | *
                | * An empty string means "no override": AniListConfig / WeTrakrConfig then
                | * fall back to the registration compiled into the app. Redirect URIs,
                | * scopes and token handling are unaffected by these values.
                | */
                |object TrackingClientOverrides {
                |    const val ANILIST_CLIENT_ID = "${anilistClientId.asKotlinLiteral()}"
                |    const val WETRAKR_CLIENT_ID = "${wetrakrClientId.asKotlinLiteral()}"
                |}
                """.trimMargin()
            )
        }

        // Single source of truth for the developer credentials that can be
        // supplied at build time. Settings and the OAuth clients resolve
        // credentials through IntegrationCredentials, which reads this map, so a
        // newly added key only has to be wired here once.
        //
        // This map is also exported as an environment variable for the Android
        // instrumentation tests (see the instrumentation gradle config), and the
        // on-device Test button writes it out so the running app can prove which
        // values the build actually carries. Only the value the build already
        // compiled in is exported; nothing is invented.
        // Keys here MUST be `CredentialKey.storageId` values (lower_snake), because
        // IntegrationCredentials.registerBuildConfig() reads
        // `IntegrationCredentialBuildConfig.values[key.storageId]` and nothing else.
        //
        // This list previously used the UPPER_SNAKE build names
        // ("TRAKT_CLIENT_ID"), so every lookup missed: values were compiled in,
        // verified present, and then never read. The app reported Trakt, Simkl and
        // MDBList as unconfigured in the build while the ids sat unused in the same
        // class. The first column is the property read from local.properties
        // (unchanged); the emitted key is its storage id.
        val credentialEntries = listOf(
            "TRAKT_CLIENT_ID" to traktClientId.get(),
            "TRAKT_CLIENT_SECRET" to traktClientSecret.get(),
            "TRAKT_REDIRECT_URI" to traktRedirectUri.get(),
            "SIMKL_CLIENT_ID" to simklClientId.get(),
            "MDBLIST_CLIENT_ID" to mdblistClientId.get(),
            "MDBLIST_API_KEY" to mdblistApiKey.get(),
            "ANILIST_CLIENT_ID" to anilistClientId.get(),
            "WETRAKR_CLIENT_ID" to wetrakrClientId.get(),
            "WETRAKR_API_KEY" to wetrakrApiKey.get(),
        ).map { (propertyName, value) -> propertyName.lowercase() to value }

        // Fail generation rather than ship a map nothing can read. These are the
        // storage ids IntegrationCredentials looks up; a rename on either side is a
        // build error here instead of a silent "unconfigured" on a device.
        val expectedCredentialKeys = setOf(
            "trakt_client_id",
            "trakt_client_secret",
            "trakt_redirect_uri",
            "simkl_client_id",
            "mdblist_client_id",
            "mdblist_api_key",
            "anilist_client_id",
            "wetrakr_client_id",
            "wetrakr_api_key",
        )
        check(credentialEntries.map { it.first }.toSet() == expectedCredentialKeys) {
            "generated credential keys must match CredentialKey.storageId exactly; got " +
                credentialEntries.map { it.first }.toSet()
        }
        outDir.resolve("com/nuvio/app/core/build").apply {
            mkdirs()
            resolve("IntegrationCredentialBuildConfig.kt").writeText(
                """
                |package com.nuvio.app.core.build
                |
                |/**
                | * Developer credentials compiled into this build from
                | * local.properties / environment / -P properties.
                | *
                | * Generated by the generateRuntimeConfigs Gradle task. Values are
                | * already present in the binary by definition, so this file adds no
                | * exposure: it only lets Settings show which credentials the build
                | * carries, and lets a value typed on the device take precedence.
                | */
                |object IntegrationCredentialBuildConfig {
                |    val values: Map<String, String> = mapOf(
                ${credentialEntries.joinToString("\n") { (name, value) -> "        \"$name\" to \"${value.asKotlinLiteral()}\"," }}
                |    )
                |
                |    /** Non-blank names only: presence, never values. */
                |    val configuredNames: Set<String> = values.filterValues { it.isNotBlank() }.keys
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/core/build").apply {
            mkdirs()
            resolve("AppVersionConfig.kt").writeText(
                """
                |package com.nuvio.app.core.build
                |
                |object AppVersionConfig {
                |    const val VERSION_NAME = "${appVersionName.get()}"
                |    const val VERSION_CODE = ${appVersionCode.get()}
                |    const val NUVIO_UPSTREAM_RELEASE = "${nuvioUpstreamRelease.get()}"
                |    const val NUVIO_UPSTREAM_COMMIT = "${nuvioUpstreamCommit.get()}"
                |
                |    /**
                |     * Non-empty only for a CI build, e.g. "b9659d8-run48225201956".
                |     * Shown in About so an installed APK can be matched to a run.
                |     */
                |    const val CI_BUILD = "${ciBuildStamp.get()}"
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/settings").apply {
            mkdirs()
            resolve("CommunityConfig.kt").writeText(
                """
                |package com.nuvio.app.features.settings
                |
                |object CommunityConfig {
                |    const val CONTRIBUTIONS_URL = "${contributionsUrl.get()}"
                |    const val SUPPORTERS_WALL_URL = "${supportersWallUrl.get()}"
                |    const val DONATIONS_BASE_URL = "${donationsBaseUrl.get()}"
                |    const val DONATIONS_DONATE_URL = "${donationsDonateUrl.get()}"
                |}
                """.trimMargin()
            )
        }

        // Presence-only diagnostics. Never log the values themselves — this output
        // ends up in CI logs. It lets a build prove whether credentials actually
        // reached the generated runtime config.
        //
        // MDBLIST_CLIENT_ID is reported alongside Trakt/Simkl: it is the only
        // credential MDBList needs (public OAuth device-flow client, so there is no
        // client secret) and a blank value is exactly what makes Settings render
        // "MDBList connection is unavailable in this build."
        logger.lifecycle(
            "generateRuntimeConfigs: TRAKT_CLIENT_ID present=${traktClientId.get().isNotBlank()} " +
                "TRAKT_CLIENT_SECRET present=${traktClientSecret.get().isNotBlank()} " +
                "SIMKL_CLIENT_ID present=${simklClientId.get().isNotBlank()} " +
                "MDBLIST_CLIENT_ID present=${mdblistClientId.get().isNotBlank()} " +
                // Overrides only; false means the compiled-in client id is used and
                // is the expected state for a stock build.
                "ANILIST_CLIENT_ID override=${anilistClientId.get().isNotBlank()} " +
                "WETRAKR_CLIENT_ID override=${wetrakrClientId.get().isNotBlank()} " +
                // Presence only. These two are optional extras; false is valid.
                "WETRAKR_API_KEY present=${wetrakrApiKey.get().isNotBlank()} " +
                "MDBLIST_API_KEY present=${mdblistApiKey.get().isNotBlank()}"
        )
    }
}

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
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinxSerialization)
}

// Resolve the exact Robolectric 4.16 instrumented SDKs through Gradle's cached
// dependency resolver, once per test task graph. Robolectric's own Maven fetcher
// otherwise downloads at runtime and can retry the same 429 once per test class.
// Keep these versions aligned with @Config SDKs 26, 28, 34 and 36 and with
// DefaultSdkProvider in the pinned Robolectric version.
val robolectricSdkVersions = listOf(
    "8.0.0_r4-robolectric-r1-i7",
    "9-robolectric-4913185-2-i7",
    "14-robolectric-10818077-i7",
    "16-robolectric-13921718-i7",
)
val robolectricSdkArtifacts = robolectricSdkVersions.map { sdkVersion ->
    configurations.detachedConfiguration(
        dependencies.create("org.robolectric:android-all-instrumented:$sdkVersion"),
    ).apply { isTransitive = false }
}
val prepareRobolectricSdkJars = tasks.register<Copy>("prepareRobolectricSdkJars") {
    from(robolectricSdkArtifacts)
    into(layout.buildDirectory.dir("robolectric-sdks"))
}
tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricSdkJars)
    systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric-sdks").get().asFile.absolutePath)
}

val supabaseProps = Properties().apply {
    val propsFile = rootProject.file("local.properties")
    if (propsFile.exists()) propsFile.inputStream().use { load(it) }
}
val appVersionConfigFile = rootProject.file("iosApp/Configuration/Version.xcconfig")
// StreamBridge ships its own user-facing version, independent of the NuvioMobile
// MARKETING_VERSION in Version.xcconfig. Keep StreamBridge's version source here;
// Enhanced's `nuvio.app.versionName` property would publish Nuvio's version as ours.
val streamBridgeVersionFile = rootProject.file("streambridge.version.properties")
val streamBridgeProps = Properties().apply {
    if (streamBridgeVersionFile.exists()) streamBridgeVersionFile.inputStream().use(::load)
}
val releaseAppVersionName = streamBridgeProps.getProperty("STREAMBRIDGE_VERSION_NAME")?.trim()?.takeIf { it.isNotBlank() }
    ?: providers.gradleProperty("nuvio.app.versionName").orNull
    ?: readXcconfigValue(appVersionConfigFile, "MARKETING_VERSION")
    ?: error("MARKETING_VERSION is missing from ${appVersionConfigFile.path}")
val iosReleaseDisabledPhases = providers.gradleProperty("nuvio.ios.releaseDisablePhases").orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
val releaseAppVersionCode = streamBridgeProps.getProperty("STREAMBRIDGE_VERSION_CODE")?.trim()?.toIntOrNull()
    ?: readXcconfigValue(appVersionConfigFile, "CURRENT_PROJECT_VERSION")?.toIntOrNull()
    ?: error("CURRENT_PROJECT_VERSION is missing or invalid in ${appVersionConfigFile.path}")
val nuvioUpstreamReleaseValue = streamBridgeProps.getProperty("NUVIO_UPSTREAM_RELEASE")?.trim().orEmpty()
val nuvioUpstreamCommitValue = streamBridgeProps.getProperty("NUVIO_UPSTREAM_COMMIT")?.trim().orEmpty()
val iosDistribution = (
    providers.gradleProperty("nuvio.ios.distribution").orNull
        ?: System.getenv("NUVIO_IOS_DISTRIBUTION")
        ?: supabaseProps.getProperty("NUVIO_IOS_DISTRIBUTION")
        ?: "appstore"
    ).trim().lowercase()
require(iosDistribution == "appstore" || iosDistribution == "full") {
    "NUVIO_IOS_DISTRIBUTION must be 'appstore' or 'full'."
}
val iosDistributionSourceDir = if (iosDistribution == "full") {
    "src/iosFull/kotlin"
} else {
    "src/iosAppStore/kotlin"
}
// The ComposeApp framework is a nested bundle: reusing the application's own
// bundle identifier here would make the IPA contain two bundles with the same
// CFBundleIdentifier, which App Store validation rejects (ITMS-90685).
// Upstream keeps its framework id distinct from its app id for the same reason.
val iosFrameworkBundleId = "com.streambridge.app.ComposeApp"
val nuvioEngineAppleFramework = rootProject.file("../nuvio-engine/platform/apple/NuvioEngine.xcframework")
val fullCommonSourceDir = project.file("src/fullCommonMain/kotlin")
val generatedRuntimeConfigDir = layout.buildDirectory.dir("generated/runtime-config/kotlin")
val requestedGradleTasks = gradle.startParameter.taskNames.map { taskName ->
    taskName.substringAfterLast(':').lowercase()
}
val requestedAndroidDistributions = requestedGradleTasks.mapNotNull { taskName ->
    when {
        "playstore" in taskName -> "playstore"
        "full" in taskName -> "full"
        else -> null
    }
}.toSet()
require(requestedAndroidDistributions.size <= 1) {
    "Build Android full and playstore distributions separately, or set -Pnuvio.android.distribution=full|playstore."
}
val configuredAndroidDistribution = providers.gradleProperty("nuvio.android.distribution").orNull
    ?: supabaseProps.getProperty("NUVIO_ANDROID_DISTRIBUTION")
val isAmbiguousAndroidPackageTask = requestedGradleTasks.any { taskName ->
    taskName == "build" ||
        taskName.startsWith("assemble") ||
        taskName.startsWith("bundle")
} && requestedAndroidDistributions.isEmpty()
require(configuredAndroidDistribution != null || !isAmbiguousAndroidPackageTask) {
    "Set -Pnuvio.android.distribution=full|playstore for aggregate Android assemble/bundle tasks."
}
val androidDistribution = (
    configuredAndroidDistribution
        ?: requestedAndroidDistributions.singleOrNull()
        ?: "playstore"
    ).trim().lowercase()
require(androidDistribution == "playstore" || androidDistribution == "full") {
    "nuvio.android.distribution must be 'playstore' or 'full'."
}
val androidDistributionSourceDir = if (androidDistribution == "full") {
    "src/androidFull/kotlin"
} else {
    "src/androidPlaystore/kotlin"
}

// CloudStream compatibility runtime, pinned by name AND content hash.
// Built from recloudstream/cloudstream @ 3496e5f8d2ebae4c1b5bdf264782f58375c1eb06
// (upstream 4.8.0 / library 1.0.1). The hash is verified at build time so the
// executable runtime can never be silently swapped for a different artifact.
val cloudStreamRuntimeAar = "cloudstream-runtime-api-4.8.0-3496e5f.aar"
val cloudStreamRuntimeSha256 = "b67a4384bea1f4072123b86c5f164471422d9c6c12845d5067f12db44674d427"

val verifyCloudStreamRuntime by tasks.registering {
    group = "verification"
    description = "Verifies the pinned CloudStream runtime AAR matches its expected SHA-256."
    val artifact = layout.projectDirectory.file("libs/$cloudStreamRuntimeAar").asFile
    val expected = cloudStreamRuntimeSha256
    inputs.file(artifact).withPropertyName("cloudStreamRuntimeAar")
    inputs.property("expectedSha256", expected)
    outputs.upToDateWhen { true }
    doLast {
        val digest = MessageDigest.getInstance("SHA-256")
        val actual = digest.digest(artifact.readBytes()).joinToString("") { hashByte: Byte ->
            "%02x".format(hashByte)
        }
        require(actual == expected) {
            "CloudStream runtime AAR integrity check failed.\n" +
                "  expected: $expected\n" +
                "  actual:   $actual\n" +
                "Refusing to build an executable CloudStream runtime from an unverified artifact."
        }
    }
}
// local.properties MUST be read through a Gradle value provider, not plain file IO.
// `org.gradle.configuration-cache=true` is enabled in gradle.properties: values read
// with java.io at configuration time are NOT tracked as configuration-cache inputs, so
// a cached configuration keeps serving the values captured on the very first run. That
// is how freshly configured TRAKT_*/SIMKL_* credentials silently kept resolving to ""
// (and got baked into the generated *Config.kt) even after local.properties was filled in.
// providers.fileContents(...) is tracked, so editing local.properties invalidates the
// configuration cache and regenerates the runtime config.
val runtimeLocalProperties: Provider<Map<String, String>> =
    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
        .asText
        .map { text ->
            Properties()
                .apply { load(StringReader(text)) }
                .entries
                .associate { (key, value) -> key.toString() to value.toString() }
        }
        .orElse(emptyMap())

// Shared normalisation for every credential source: trim, drop one layer of matching
// surrounding quotes (local.properties and CI `env:` blocks routinely keep them), trim
// again, and treat blank as "not configured" so the next source in the chain is tried.
fun normalizeRuntimeConfigValue(raw: String?): String? =
    raw?.trim()
        ?.let { if (it.length >= 2 && it.first() == '"' && it.last() == '"') it.substring(1, it.length - 1) else it }
        ?.let { if (it.length >= 2 && it.first() == '\'' && it.last() == '\'') it.substring(1, it.length - 1) else it }
        ?.trim()
        ?.takeIf { it.isNotBlank() }

// Precedence: local.properties (developer machine) -> environment (CI secrets) -> -P property.
fun runtimeConfigValue(key: String, fallback: String = ""): String =
    normalizeRuntimeConfigValue(runtimeLocalProperties.get()[key])
        ?: normalizeRuntimeConfigValue(providers.environmentVariable(key).orNull)
        ?: normalizeRuntimeConfigValue(providers.gradleProperty(key).orNull)
        ?: fallback

// local.properties ONLY -- no environment, no -P fallback.
//
// This mirrors official NuvioMobile exactly. Upstream's GenerateRuntimeConfigsTask
// resolves the Trakt/Simkl keys with `props.getProperty("TRAKT_CLIENT_ID", "")`,
// reading only the local.properties it loaded, even though its generic
// runtimeConfigValue() helper does consult the environment for other keys. The
// credential supply mechanism is therefore the local.properties file itself:
// developers write it by hand, CI materialises it by decoding the
// NUVIO_LOCAL_PROPERTIES_BASE64 secret before Gradle starts
// (see .github/workflows/release-draft.yml and docs/TRAKT-SIMKL-CONFIG.md).
//
// Deliberately NOT falling back to individual TRAKT_*/SIMKL_* environment
// variables: that was a StreamBridge-only deviation from upstream and has been
// removed so there is exactly one credential path shared with official Nuvio.
fun runtimeLocalPropertyValue(key: String, fallback: String = ""): String =
    normalizeRuntimeConfigValue(runtimeLocalProperties.get()[key]) ?: fallback

fun runtimeConfigBoolean(key: String, default: Boolean): Boolean =
    when (runtimeConfigValue(key).lowercase()) {
        "1", "true", "yes", "y", "on" -> true
        "0", "false", "no", "n", "off" -> false
        else -> default
    }

val generateRuntimeConfigs = tasks.register<GenerateRuntimeConfigsTask>("generateRuntimeConfigs") {
    outputDir.set(generatedRuntimeConfigDir)
    // Always wired: the property is an @InputFiles input, so an absent
    // local.properties is tolerated (empty tracking configs), while its presence
    // makes the generated configs re-run when it changes.
    localPropertiesFile.set(rootProject.layout.projectDirectory.file("local.properties"))
    appVersionName.set(releaseAppVersionName)
    appVersionCode.set(releaseAppVersionCode)
    // System.getenv, deliberately. Switching to providers.environmentVariable here
    // stalled `assembleFullRelease` for over two hours (run 48238429100) after
    // related runs had finished in 5-30 minutes, while the env-reading version in
    // 620e22e built normally (probe run 48253744970, 21 minutes). A build that
    // never finishes is worse than a stamp that could go stale after a config-cache
    // hit, and the value is verified to be present in the packaged APK by the
    // "Report the CI build stamp compiled into each APK" step, so a stale stamp
    // fails visibly rather than silently.
    ciBuildStamp.set(
        (System.getenv("STREAMBRIDGE_CI_BUILD") ?: "")
            .trim()
            .takeIf { it.isNotEmpty() }
            ?: providers.gradleProperty("streambridgeCiBuild").orNull.orEmpty(),
    )
    nuvioUpstreamRelease.set(nuvioUpstreamReleaseValue)
    nuvioUpstreamCommit.set(nuvioUpstreamCommitValue)
    // Official Nuvio public client configuration. The publishable key is public
    // client configuration for api.nuvio.tv (same values NuvioMedia publishes in
    // NuvioMedia/self-host docs/client-configuration.md and .env.example), not a
    // service-role key or database secret. Overridable via local.properties or
    // environment for custom/self-hosted backends.
    supabaseUrl.set(runtimeConfigValue("NUVIO_SUPABASE_URL", "https://api.nuvio.tv"))
    supabaseAnonKey.set(runtimeConfigValue("NUVIO_SUPABASE_ANON_KEY", "sb_publishable_1Clq8rlTVACkdcZuqr6_AD__xUUC_EN"))
    supabaseFallbackUrl.set(runtimeConfigValue("NUVIO_SUPABASE_FALLBACK_URL"))
    sentryDsn.set(runtimeConfigValue("SENTRY_DSN"))
    tmdbApiKey.set(runtimeConfigValue("TMDB_API_KEY"))
    sentryEnvironment.set(
        when {
            requestedGradleTasks.any { "benchmark" in it } -> "benchmark"
            requestedGradleTasks.any { "debug" in it } -> "debug"
            else -> "production"
        }
    )
    // Trakt/Simkl resolve from local.properties only, exactly as official Nuvio does.
    // SIMKL_APP_NAME must stay "nuvio": it is sent to the Simkl API as the `app-name`
    // header and in the User-Agent, so it identifies the registered application and is
    // not a user-visible brand string.
    traktClientId.set(runtimeLocalPropertyValue("TRAKT_CLIENT_ID"))
    traktClientSecret.set(runtimeLocalPropertyValue("TRAKT_CLIENT_SECRET"))
    traktRedirectUri.set(runtimeLocalPropertyValue("TRAKT_REDIRECT_URI", "nuvio://auth/trakt"))
    simklClientId.set(runtimeLocalPropertyValue("SIMKL_CLIENT_ID"))
    simklRedirectUri.set(runtimeLocalPropertyValue("SIMKL_REDIRECT_URI", "nuvio://auth/simkl"))
    simklAppName.set(runtimeLocalPropertyValue("SIMKL_APP_NAME", "nuvio"))
    introDbApiUrl.set(runtimeConfigValue("INTRODB_API_URL"))
    imdbRatingsApiBaseUrl.set(runtimeConfigValue("IMDB_RATINGS_API_BASE_URL"))
    imdbTapframeApiBaseUrl.set(runtimeConfigValue("IMDB_TAPFRAME_API_BASE_URL"))
    omdbApiKey.set(runtimeConfigValue("OMDB_API_KEY"))
    premiumizeClientId.set(runtimeConfigValue("PREMIUMIZE_CLIENT_ID"))
    contributionsUrl.set(runtimeConfigValue("CONTRIBUTIONS_URL"))
    supportersWallUrl.set(runtimeConfigValue("SUPPORTERS_WALL_URL"))
    donationsBaseUrl.set(runtimeConfigValue("DONATIONS_BASE_URL"))
    donationsDonateUrl.set(runtimeConfigValue("DONATIONS_DONATE_URL"))
    // MDBList is a public OAuth 2.0 device-flow client: the client id is its only
    // credential and there is no client secret (MdbListAuthRepository sends just
    // `client_id` to /oauth/device-authorization/ and /oauth/token/). Upstream reads
    // it from local.properties like the Trakt/Simkl keys; this build resolves it with
    // runtimeConfigValue() instead, so it additionally accepts an environment variable
    // or a -P property. That is a superset of upstream's behaviour and is what lets CI
    // supply it as its own GitHub Secret. Do not narrow it to
    // runtimeLocalPropertyValue() without also updating release-draft.yml.
    mdblistClientId.set(runtimeConfigValue("MDBLIST_CLIENT_ID"))

    // AniList and WeTrakr ids are compiled-in defaults, overridable here so the
    // app can point at a "StreamBridge" registration without a source edit. Not
    // secrets (public OAuth client ids), so the generic resolution chain is used:
    // local.properties -> environment -> -P property. Blank means "keep the
    // default", and normalisation already maps blank to "".
    anilistClientId.set(runtimeConfigValue("ANILIST_CLIENT_ID"))
    wetrakrClientId.set(runtimeConfigValue("WETRAKR_CLIENT_ID"))
    // Optional API keys that only unlock extra read-only functionality:
    // WeTrakr's wetrakr-api-key header and MDBList's rating lookups. Both are
    // non-required: a blank value leaves the integration working via OAuth.
    wetrakrApiKey.set(runtimeConfigValue("WETRAKR_API_KEY"))
    mdblistApiKey.set(runtimeConfigValue("MDBLIST_API_KEY"))

    // GIF search proxy base URL. Non-secret, so it may come from local.properties, an
    // environment variable, or a -P property like other NUVIO_* values.
    gifSearchProxyUrl.set(runtimeConfigValue("NUVIO_GIF_SEARCH_PROXY_URL"))
}

tasks.withType<KotlinCompilationTask<*>>().configureEach {
    dependsOn(generateRuntimeConfigs)
    // Full builds link against the executable CloudStream runtime, so its
    // integrity is verified before any code that can load a .cs3 is compiled.
    if (androidDistribution == "full") {
        dependsOn(verifyCloudStreamRuntime)
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
    if (providers.gradleProperty("nuvio.composeCompilerReports").map(String::toBoolean).getOrElse(false)) {
        reportsDestination.set(layout.buildDirectory.dir("compose_compiler"))
        metricsDestination.set(layout.buildDirectory.dir("compose_compiler"))
    }
}

kotlin {
    android {
        namespace = "com.nuvio.app"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        androidResources.enable = true
        withHostTest { isIncludeAndroidResources = true }

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }
    
    val iosTargets = listOf(
        iosArm64(),
        iosSimulatorArm64()
    )

    iosTargets.forEach { iosTarget ->
        val nuvioEngineSlice = if (iosTarget.name == "iosArm64") {
            "ios-arm64"
        } else {
            "ios-arm64_x86_64-simulator"
        }
        val nuvioEngineSliceDirectory = nuvioEngineAppleFramework.resolve(nuvioEngineSlice)
        iosTarget.compilations.getByName("main") {
            cinterops {
                create("commoncrypto") {
                    defFile(project.file("src/nativeInterop/cinterop/commoncrypto.def"))
                    compilerOpts("-I${project.projectDir}/src/nativeInterop/cinterop")
                }
                create("appicon") {
                    defFile(project.file("src/nativeInterop/cinterop/appicon.def"))
                    compilerOpts("-I${project.projectDir}/src/nativeInterop/cinterop")
                }
                if (iosDistribution == "full") {
                    check(nuvioEngineSliceDirectory.resolve("libCNuvioEngine.a").isFile) {
                        "Build the local Nuvio Engine Apple XCFramework before compiling iOS Full."
                    }
                    create("nuvioengine") {
                        defFile(project.file("src/nativeInterop/cinterop/nuvioengine.def"))
                        compilerOpts("-I${nuvioEngineSliceDirectory.resolve("Headers").absolutePath}")
                        extraOpts("-libraryPath", nuvioEngineSliceDirectory.absolutePath)
                    }
                }
                configureEach {
                    extraOpts("-Xccall-mode", "direct")
                }
            }

            if (iosDistribution == "full") {
                defaultSourceSet.kotlin.srcDir(fullCommonSourceDir)
            }
            defaultSourceSet.kotlin.srcDir(project.file(iosDistributionSourceDir))
            defaultSourceSet.dependencies {
                implementation(libs.ktor.client.darwin)
                if (iosDistribution == "full") {
                    implementation(libs.quickjs.kt)
                    implementation(libs.ksoup)
                }
            }
        }

        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
            freeCompilerArgs += listOf("-Xbinary=bundleId=$iosFrameworkBundleId")
            iosReleaseDisabledPhases?.let { phases ->
                if (buildType == org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.RELEASE) {
                    freeCompilerArgs += listOf("-Xdisable-phases=$phases")
                }
            }

            // Biometric authentication and the profile PIN cache use Apple Security,
            // LocalAuthentication, and CoreFoundation APIs on every iOS distribution.
            linkerOpts(
                "-framework", "Security",
                "-framework", "LocalAuthentication",
                "-framework", "CoreFoundation",
            )
            if (iosDistribution == "full") {
                linkerOpts(
                    "-lc++",
                    "-framework", "SystemConfiguration",
                )
            }
        }

        if (iosTarget.name == "iosSimulatorArm64") {
            val testEntitlements = project.file("src/iosTest/resources/keychain-test.entitlements")
            iosTarget.binaries.withType<TestExecutable>().configureEach {
                linkerOpts("-sectcreate", "__TEXT", "__entitlements", testEntitlements.absolutePath)
                linkTaskProvider.configure { inputs.file(testEntitlements) }
            }
        }
    }
    
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        all {
            languageSettings.optIn("coil3.annotation.ExperimentalCoilApi")
        }
        matching { it.name.startsWith("ios") }.configureEach {
            languageSettings.optIn("kotlinx.cinterop.BetaInteropApi")
        }
        val commonMain = getByName("commonMain") {
            kotlin.srcDir(generatedRuntimeConfigDir)
        }
        androidMain {
            kotlin.srcDir(project.file(androidDistributionSourceDir))
            if (androidDistribution == "full") {
                kotlin.srcDir(fullCommonSourceDir)
            }

            dependencies {
                implementation(libs.compose.uiToolingPreview)
                implementation(libs.androidx.appcompat)
                implementation(libs.androidx.documentfile)
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.core.splashscreen)
                implementation(libs.androidx.work.runtime)
                implementation(libs.androidx.biometric)
                implementation(libs.coil.gif)
                implementation("androidx.recyclerview:recyclerview:1.4.0")
                implementation("com.squareup.okhttp3:okhttp:4.12.0")
                // Bounded-time matching for user-written Usenet sorting rules; RE2J
                // rejects lookaround and backreferences, so a rule cannot run unbounded.
                implementation("com.google.re2j:re2j:1.8")
                // On-device ASR for AudioSync; verified download, see downloadAudioSyncRuntime.
                implementation(files(sherpaOnnxAar).builtBy(downloadAudioSyncRuntime))
                implementation("com.google.code.gson:gson:2.11.0")
                // libass atlas renderer, built from NuvioMedia/nuvio-libass. Replaces the
                // peerless2012 artifacts upstream used up to 0.6.3; see docs/UPSTREAM.md.
                implementation(files("libs/nuvio-libass-release.aar"))
                implementation(libs.ktor.client.okhttp)
                implementation(libs.sentry.android)
                implementation(libs.play.services.cast.framework)
                implementation(libs.androidx.mediarouter)
                implementation(libs.androidx.media3.exoplayer.hls)
                implementation(libs.androidx.media3.exoplayer.dash)
                implementation(libs.androidx.media3.exoplayer.smoothstreaming)
                implementation(libs.androidx.media3.exoplayer.rtsp)
                implementation(libs.androidx.media3.datasource)
                implementation(libs.androidx.media3.database)
                implementation(libs.androidx.media3.datasource.okhttp)
                implementation(libs.androidx.media3.decoder)
                implementation(libs.androidx.media3.effect)
                implementation(libs.androidx.media3.session)
                implementation(libs.androidx.media3.common)
                implementation(libs.androidx.media3.container)
                implementation(libs.androidx.media3.extractor)
                implementation(libs.mpv.android.lib)
                implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("lib-*.aar"))))
                if (androidDistribution == "full") {
                    implementation(files("libs/quickjs-kt-android-1.0.5-nuvio.aar"))
                    // CloudStream compatibility runtime (GPL-3.0). Full/sideload only:
                    // this artifact is what makes controlled .cs3 execution possible, so
                    // the Play Store distribution must never receive it. The filename
                    // deliberately does not match the `lib-*.aar` fileTree above, so it
                    // cannot be picked up by the unconditional dependency.
                    // See composeApp/libs/NOTICE.md and docs/CLOUDSTREAM-AUDIT.md.
                    //
                    // Declared as `api`, not `implementation`, deliberately. A local
                    // .aar file dependency of a *library* module is not propagated to
                    // the consuming application's runtime classpath, so with
                    // `implementation` this compiled fine and was then absent from the
                    // packaged APK: every plugin load would fail at runtime with
                    // NoClassDefFoundError on BasePlugin. `api` puts it on the
                    // exported classpath so :androidApp packages it.
                    api(files("libs/$cloudStreamRuntimeAar"))
                    // Libraries CloudStream plugins link against by their original JVM
                    // names. Without them a loaded .cs3 fails with NoClassDefFoundError.
                    // Exported for the same reason as the runtime above: these must be
                    // present in the installed APK, not merely on the compile classpath,
                    // because the classes are resolved by dynamically loaded bytecode
                    // that the build system cannot see.
                    api("androidx.annotation:annotation:1.10.0")
                    api("com.fasterxml.jackson.module:jackson-module-kotlin:2.13.1")
                    api("org.jsoup:jsoup:1.22.1")
                    api("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0")
                    api("com.github.Blatzar:NiceHttp:0.4.18")
                    api("me.xdrop:fuzzywuzzy:1.4.0")
                    api("org.mozilla:rhino:1.8.1")
                    api("dev.whyoleg.cryptography:cryptography-core:0.6.0")
                    api("dev.whyoleg.cryptography:cryptography-provider-optimal:0.6.0")
                    api(kotlin("reflect"))
                    implementation(libs.ksoup)
                }
            }
        }
        val androidHostTest = getByName("androidHostTest") {
            dependencies {
                implementation("org.robolectric:robolectric:4.16")
                implementation("androidx.compose.ui:ui-test-junit4:${libs.versions.composeMultiplatform.get()}")
                implementation("androidx.compose.ui:ui-test-manifest:${libs.versions.composeMultiplatform.get()}")
                implementation("androidx.work:work-testing:${libs.versions.androidx.work.get()}")
                implementation("com.squareup.okhttp3:mockwebserver:5.3.2")
                implementation("io.mockk:mockk:1.13.12")
            }
            if (androidDistribution == "full") {
                kotlin.srcDir(project.file("src/androidFullHostTest/kotlin"))
            }
        }
        commonMain.dependencies {
            implementation("io.coil-kt.coil3:coil-compose:${libs.versions.coil.get()}") {
                exclude(group = "org.jetbrains.skiko", module = "skiko")
            }
            implementation("io.coil-kt.coil3:coil-network-ktor3:${libs.versions.coil.get()}") {
                exclude(group = "org.jetbrains.skiko", module = "skiko")
            }
            implementation("io.coil-kt.coil3:coil-network-cache-control:${libs.versions.coil.get()}") {
                exclude(group = "org.jetbrains.skiko", module = "skiko")
            }
            implementation("io.coil-kt.coil3:coil-svg:${libs.versions.coil.get()}") {
                exclude(group = "org.jetbrains.skiko", module = "skiko")
            }
            implementation(libs.kyant.backdrop)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.materialRipple)
            implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.androidx.savedstate)
            implementation(libs.androidx.savedstate.compose)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)
            implementation(libs.kotlinx.atomicfu)
            implementation(libs.kmpalette.core)
            implementation(libs.androidx.navigation3.ui)
            implementation(libs.kermit)
            implementation(libs.supabase.postgrest)
            implementation(libs.supabase.auth)
            implementation(libs.supabase.functions)
            implementation(libs.supabase.storage)
            implementation(libs.supabase.realtime)
            implementation(libs.reorderable)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:${libs.versions.kotlinx.coroutines.get()}")
            implementation("io.ktor:ktor-client-mock:${libs.versions.ktor.get()}")
        }
    }
}

// iOS simulators only exist on macOS hosts. On Linux (CI check job) `xcrun` is missing,
// so the boot step and its dependency are skipped there.
val isMacHost = System.getProperty("os.name").lowercase().contains("mac")

tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    standalone.set(false)
}

if (isMacHost) {
    // Resolve the simulator identifier during configuration and store only the
    // resulting string on Exec. Closures retained by Exec's onlyIf and argument
    // provider captured the Kotlin build-script instance, which breaks the
    // configuration cache when the simulator test task runs.
    val simulatorDevice = tasks.named<KotlinNativeSimulatorTest>("iosSimulatorArm64Test").get().device.get()
    val bootIosTestSimulator = tasks.register<Exec>("bootIosTestSimulator") {
        commandLine("xcrun", "simctl", "boot", simulatorDevice)
        isIgnoreExitValue = true
    }
    tasks.withType<KotlinNativeSimulatorTest>().configureEach {
        dependsOn(bootIosTestSimulator)
    }
}

configurations.matching { it.name == "iosMainImplementation" }.configureEach {
    project.dependencies.add(name, libs.ktor.client.darwin)
}

configurations.all {
    exclude(group = "androidx.media3", module = "media3-exoplayer")
    exclude(group = "androidx.media3", module = "media3-ui")
}
