#!/usr/bin/env bash
#
# StreamBridge iOS release packaging.
#
# Adapted from NuvioMedia/NuvioMobile scripts/build-ios-ipa.sh (0.5.5-beta) for
# StreamBridge: the product is StreamBridge.app, the artifact is named after
# StreamBridge, and the reported version is STREAMBRIDGE_VERSION_NAME.
#
# Two signing modes:
#
#   unsigned (default)
#     Produces an unsigned StreamBridge IPA. This is what CI does when no Apple
#     signing material is available: it is a real, buildable, installable-after-
#     resigning artifact and is not claimed to be a signed release. The build
#     fails if the application unexpectedly comes out signed.
#
#   signed (STREAMBRIDGE_IOS_SIGNING=1)
#     Requires Apple credentials in the environment and fails when they are
#     missing. See the "Signing" section of docs/RELEASE-IOS.md.
#
# Environment:
#   IOS_CONFIGURATION             Debug | Release (default Release)
#   STREAMBRIDGE_IOS_SIGNING      "1" to require a signed build
#   STREAMBRIDGE_IOS_TEAM_ID      Apple Developer team identifier
#   STREAMBRIDGE_IOS_SIGN_IDENTITY  Codesign identity, e.g. "Apple Distribution"
#   STREAMBRIDGE_IOS_PROFILE_PATH App .mobileprovision file
#   STREAMBRIDGE_IOS_WIDGET_PROFILE_PATH Widget .mobileprovision file
#   STREAMBRIDGE_IOS_EXPORT_METHOD ad-hoc | enterprise (required for signed builds)
#   STREAMBRIDGE_IOS_KEYCHAIN_PASSWORD
#                                 Password for the temporary CI keychain
#   STREAMBRIDGE_IOS_CERTIFICATE_BASE64
#                                 Base64 .p12/.pfx distribution certificate
#   STREAMBRIDGE_IOS_CERTIFICATE_PASSWORD
#                                 Password of that certificate
#   IOS_DERIVED_DATA_PATH         DerivedData directory override
#   IOS_IPA_OUTPUT_DIR            Output directory (default build/ios-ipa)
#
# No credential value is ever printed.

set -euo pipefail

repository_root="$(cd "$(dirname "$0")/.." && pwd -P)"
version_file="${repository_root}/iosApp/Configuration/Version.xcconfig"
streambridge_properties="${repository_root}/streambridge.version.properties"

# StreamBridge's own version wins. NuvioMobile's MARKETING_VERSION stays in
# Version.xcconfig only so the Kotlin/Xcode plumbing keeps working; the value
# that reaches the IPA, the artifact name and the release tag is the
# StreamBridge one.
version="${1:-}"
if [[ -z "${version}" ]]; then
    version="$(sed -nE 's/^[[:space:]]*STREAMBRIDGE_VERSION_NAME[[:space:]]*=[[:space:]]*([^[:space:]#]+).*$/\1/p' \
        "${streambridge_properties}" | head -n 1)"
fi
if [[ -z "${version}" ]]; then
    version="$(sed -nE 's/^[[:space:]]*MARKETING_VERSION[[:space:]]*=[[:space:]]*([^[:space:]#]+).*$/\1/p' \
        "${version_file}" | head -n 1)"
fi

configuration="${IOS_CONFIGURATION:-Release}"
case "${configuration}" in
    Debug) configuration_slug="debug" ;;
    Release) configuration_slug="release" ;;
    *)
        echo "Unsupported iOS configuration: ${configuration}" >&2
        exit 1
        ;;
esac

derived_data="${IOS_DERIVED_DATA_PATH:-${repository_root}/build/ios-derived-full-${configuration_slug}}"
output_directory="${IOS_IPA_OUTPUT_DIR:-${repository_root}/build/ios-ipa}"
clang_module_cache="${CLANG_MODULE_CACHE_PATH:-${derived_data}/ModuleCache.noindex}"
swiftpm_module_cache="${SWIFTPM_MODULECACHE_OVERRIDE:-${derived_data}/SwiftPMModuleCache.noindex}"
required_signing="${STREAMBRIDGE_IOS_SIGNING:-0}"

if [[ ! "${version}" =~ ^[0-9A-Za-z][0-9A-Za-z._-]*$ ]]; then
    echo "Invalid IPA version: ${version}" >&2
    exit 1
fi

team_id="${STREAMBRIDGE_IOS_TEAM_ID:-}"
sign_identity="${STREAMBRIDGE_IOS_SIGN_IDENTITY:-}"
profile_path="${STREAMBRIDGE_IOS_PROFILE_PATH:-}"
widget_profile_path="${STREAMBRIDGE_IOS_WIDGET_PROFILE_PATH:-}"
export_method="${STREAMBRIDGE_IOS_EXPORT_METHOD:-}"
keychain_password="${STREAMBRIDGE_IOS_KEYCHAIN_PASSWORD:-}"
certificate_base64="${STREAMBRIDGE_IOS_CERTIFICATE_BASE64:-}"
certificate_password="${STREAMBRIDGE_IOS_CERTIFICATE_PASSWORD:-}"
temporary_keychain=""

cleanup() {
    if [[ -n "${temporary_keychain}" ]]; then
        security delete-keychain "${temporary_keychain}" >/dev/null 2>&1 || true
    fi
    if [[ -n "${installed_profiles:-}" && -f "${installed_profiles}" ]]; then
        while IFS= read -r installed; do [[ -z "${installed}" ]] || rm -f "${installed}"; done < "${installed_profiles}"
        rm -f "${installed_profiles}"
    fi
    if [[ -n "${signing_project:-}" && -d "${signing_project}" ]]; then rm -rf "${signing_project}"; fi
    if [[ -n "${verification_root:-}" && -d "${verification_root}" ]]; then rm -rf "${verification_root}"; fi
}
trap cleanup EXIT

if [[ "${required_signing}" == "1" ]]; then
    missing=()
    [[ -n "${team_id}" ]] || missing+=("STREAMBRIDGE_IOS_TEAM_ID")
    [[ -n "${sign_identity}" ]] || missing+=("STREAMBRIDGE_IOS_SIGN_IDENTITY")
    [[ -n "${profile_path}" ]] || missing+=("STREAMBRIDGE_IOS_PROFILE_PATH")
    [[ -n "${widget_profile_path}" ]] || missing+=("STREAMBRIDGE_IOS_WIDGET_PROFILE_PATH")
    case "${export_method}" in ad-hoc|enterprise) ;; *) missing+=("STREAMBRIDGE_IOS_EXPORT_METHOD (ad-hoc or enterprise)");; esac
    if [[ -n "${certificate_base64}" && -z "${keychain_password}" ]]; then
        missing+=("STREAMBRIDGE_IOS_KEYCHAIN_PASSWORD")
    fi
    if [[ -n "${certificate_base64}" && -z "${certificate_password}" ]]; then
        missing+=("STREAMBRIDGE_IOS_CERTIFICATE_PASSWORD")
    fi
    if (( ${#missing[@]} > 0 )); then
        echo "::error::Signed StreamBridge iOS release requested but Apple signing is not configured. Missing: ${missing[*]}."
        echo "No IPA was produced. Configure the missing values as GitHub Actions secrets (see docs/RELEASE-IOS.md)." >&2
        exit 1
    fi
    if [[ -n "${certificate_base64}" ]]; then
        temporary_keychain="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/streambridge-ios-signing.keychain-db"
        rm -f "${temporary_keychain}"
        security create-keychain -p "${keychain_password}" "${temporary_keychain}"
        security set-keychain-settings -lut 21600 "${temporary_keychain}"
        security unlock-keychain -p "${keychain_password}" "${temporary_keychain}"
        certificate_path="$(mktemp "${TMPDIR:-/tmp}/streambridge-certificate.XXXXXX.p12")"
        trap 'rm -f "${certificate_path}"; cleanup' EXIT
        printf '%s' "${certificate_base64}" | base64 --decode > "${certificate_path}"
        security import "${certificate_path}" -k "${temporary_keychain}" -P "${certificate_password}" \
            -T /usr/bin/codesign -T /usr/bin/security >/dev/null
        rm -f "${certificate_path}"
        security set-key-partition-list -S apple-tool:,apple: -k "${keychain_password}" \
            "${temporary_keychain}" >/dev/null
        security list-keychains -d user -s "${temporary_keychain}" $(security list-keychains -d user | tr -d '"')
    fi
    [[ -f "${profile_path}" && -f "${widget_profile_path}" ]] || { echo "::error::App and widget provisioning profiles must exist." >&2; exit 1; }
    # Xcode needs a distinct profile for each bundle. Use a disposable project
    # alongside the original so relative source paths remain unchanged.
    signing_project="${repository_root}/iosApp/StreamBridgeSigning-$$.xcodeproj"
    installed_profiles="$(mktemp "${TMPDIR:-/tmp}/streambridge-profiles.XXXXXX")"
    export_options_plist="${derived_data}/ExportOptions.plist"
    mkdir -p "${derived_data}"
    python3 "${repository_root}/scripts/ios-signing.py" prepare \
        --app-profile "${profile_path}" --widget-profile "${widget_profile_path}" \
        --source "${repository_root}/iosApp/iosApp.xcodeproj" --project "${signing_project}" \
        --export-options "${export_options_plist}" --installed-list "${installed_profiles}" \
        --team "${team_id}" --method "${export_method}"
    export STREAMBRIDGE_IOS_SIGNING=1
fi

cd "${repository_root}"
build_environment=(
    env
    NUVIO_IOS_DISTRIBUTION=full
    CLANG_MODULE_CACHE_PATH="${clang_module_cache}"
    SWIFTPM_MODULECACHE_OVERRIDE="${swiftpm_module_cache}"
)
# Kotlin/Native linking is the memory peak of the iOS build. Linking
# linkReleaseFrameworkIosArm64 died with `java.lang.OutOfMemoryError: Java heap
# space` because the heaps reachable from the Xcode-spawned Gradle build were
# too small: StreamBridge's gradle.properties deliberately keeps Android-sized
# values, and the module's own properties cannot raise them for one build only.
#
# Kotlin/Native compiles and links inside the Gradle daemon, so the Gradle
# daemon heap is the one that matters. GRADLE_USER_HOME/gradle.properties takes
# precedence over the project's gradle.properties, so the iOS build gets
# upstream NuvioMobile's memory profile (the values its released iOS builds use)
# while Android keeps the values in the project file. Upstream's own
# gradle.properties (commit 71a12506, "bump build memory") gives the
# Kotlin/Native compiler its own 16384M; the 0.1.23 port of 1.1.0-beta.9 hit
# `Compilation failed: Java heap space` during the release compile at the older
# 12288M, so use upstream's value.
kotlin_native_jvmargs="${NUVIO_KOTLIN_NATIVE_JVMARGS:--Xmx16384M}"
kotlin_daemon_jvmargs="${NUVIO_KOTLIN_DAEMON_JVMARGS:--Xmx8192M}"
gradle_daemon_jvmargs="${NUVIO_GRADLE_JVMARGS:--Xmx12288M -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=2048m}"
build_environment+=(
    "ORG_GRADLE_PROJECT_kotlin.native.jvmArgs=${kotlin_native_jvmargs}"
    "ORG_GRADLE_PROJECT_kotlin.daemon.jvmargs=${kotlin_daemon_jvmargs}"
    # Fork the Kotlin/Native compile into its own JVM so kotlin.native.jvmArgs
    # actually applies; in-process it ignored that property and shared the
    # Gradle daemon's heap, which is what ran out. Upstream's iOS CI does the
    # same (commit 4ba5cea5, "run kotlin native compiler in its own process").
    "ORG_GRADLE_PROJECT_kotlin.native.disableCompilerDaemon=true"
)

gradle_user_home="${GRADLE_USER_HOME:-${HOME}/.gradle}"
mkdir -p "${gradle_user_home}"
ios_memory_marker="# StreamBridge iOS memory profile (scripts/build-ios-ipa.sh)"
ios_memory_properties="${gradle_user_home}/gradle.properties"
touch "${ios_memory_properties}"
# Rewrite the marker block on every run. Keeping a stale block left a runner
# whose GRADLE_USER_HOME already carried an older heap value using it forever,
# because the presence check only asked whether the marker existed.
if grep -qF "${ios_memory_marker}" "${ios_memory_properties}"; then
    python3 - "${ios_memory_properties}" "${ios_memory_marker}" <<'PY'
import pathlib, sys
path = pathlib.Path(sys.argv[1])
marker = sys.argv[2]
keys = ("org.gradle.jvmargs=", "kotlin.daemon.jvmargs=", "kotlin.native.jvmArgs=", "kotlin.native.disableCompilerDaemon=")
kept = []
skip_profile = False
for line in path.read_text(encoding="utf-8").splitlines():
    if line == marker:
        skip_profile = True
        continue
    if skip_profile and line.startswith(keys):
        continue
    skip_profile = False
    kept.append(line)
path.write_text("\n".join(kept).rstrip("\n") + ("\n" if kept else ""), encoding="utf-8")
PY
fi
{
    echo ""
    echo "${ios_memory_marker}"
    echo "org.gradle.jvmargs=${gradle_daemon_jvmargs}"
    echo "kotlin.daemon.jvmargs=${kotlin_daemon_jvmargs}"
    echo "kotlin.native.jvmArgs=${kotlin_native_jvmargs}"
    echo "kotlin.native.disableCompilerDaemon=true"
} >> "${ios_memory_properties}"
echo "Applied the iOS memory profile to ${ios_memory_properties}."
echo "Gradle daemon heap for this build: ${gradle_daemon_jvmargs}"
echo "Kotlin/Native compiler heap for this build: ${kotlin_native_jvmargs}"

signing_arguments=()
archive_path=""
if [[ "${required_signing}" == "1" ]]; then
    # A signed IPA must come from an archive: only an archive carries the
    # provisioning profile and certificate through to a distributable .ipa.
    archive_path="${derived_data}/StreamBridge-${configuration}.xcarchive"
    signing_arguments+=(
        -archivePath "${archive_path}"
        DEVELOPMENT_TEAM="${team_id}"
        CODE_SIGN_STYLE=Manual
        CODE_SIGN_IDENTITY="${sign_identity}"
    )
    xcode_build_started=${SECONDS}
    "${build_environment[@]}" \
        xcodebuild \
        -project "${signing_project}" \
        -scheme iosApp \
        -configuration "${configuration}" \
        -sdk iphoneos \
        -destination 'generic/platform=iOS' \
        -derivedDataPath "${derived_data}" \
        -showBuildTimingSummary \
        "${signing_arguments[@]}" \
        archive
    xcode_build_elapsed=$((SECONDS - xcode_build_started))
    echo "::notice title=Xcode archive timing::${xcode_build_elapsed}s"

    if [[ ! -d "${archive_path}" ]]; then
        echo "::error::iOS archive was not produced at ${archive_path}." >&2
        exit 1
    fi

    export_directory="${derived_data}/export-${configuration_slug}"
    rm -rf "${export_directory}"
    "${build_environment[@]}" \
        xcodebuild \
        -exportArchive \
        -archivePath "${archive_path}" \
        -exportPath "${export_directory}" \
        -exportOptionsPlist "${export_options_plist}"

    exported_ipa="$(find "${export_directory}" -maxdepth 1 -type f -name '*.ipa' -print -quit)"
    if [[ -z "${exported_ipa}" ]]; then
        echo "::error::Signed export produced no IPA in ${export_directory}." >&2
        exit 1
    fi
    build_number="$(sed -nE 's/^[[:space:]]*CURRENT_PROJECT_VERSION[[:space:]]*=[[:space:]]*([^[:space:]]+).*$/\1/p' "${version_file}" | head -n1)"
    python3 "${repository_root}/scripts/ios-signing.py" verify --ipa "${exported_ipa}" \
        --team "${team_id}" --method "${export_method}" --version "${version}" --build "${build_number}"
    verification_root="$(mktemp -d "${TMPDIR:-/tmp}/streambridge-ipa-check.XXXXXX")"
    unzip -q "${exported_ipa}" -d "${verification_root}"
    app_path="${verification_root}/Payload/StreamBridge.app"
else
    signing_arguments=(
        CODE_SIGNING_ALLOWED=NO
        CODE_SIGNING_REQUIRED=NO
        CODE_SIGN_IDENTITY=
        CODE_SIGN_ENTITLEMENTS=
    )
    xcode_build_started=${SECONDS}
    "${build_environment[@]}" \
        xcodebuild \
        -project iosApp/iosApp.xcodeproj \
        -scheme iosApp \
        -configuration "${configuration}" \
        -sdk iphoneos \
        -destination 'generic/platform=iOS' \
        -derivedDataPath "${derived_data}" \
        -showBuildTimingSummary \
        "${signing_arguments[@]}" \
        build
    xcode_build_elapsed=$((SECONDS - xcode_build_started))
    echo "::notice title=Xcode build timing::${xcode_build_elapsed}s"

    app_path="${derived_data}/Build/Products/${configuration}-iphoneos/StreamBridge.app"
fi

ipa_validation_started=${SECONDS}
if [[ ! -d "${app_path}" ]]; then
    echo "iOS build did not produce ${app_path}." >&2
    exit 1
fi

built_version="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "${app_path}/Info.plist")"
if [[ "${built_version}" != "${version}" ]]; then
    echo "Built iOS version ${built_version} does not match ${version}." >&2
    exit 1
fi

built_name="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleName' "${app_path}/Info.plist")"
if [[ "${built_name}" != "StreamBridge" ]]; then
    echo "Built iOS application is named ${built_name}, expected StreamBridge." >&2
    exit 1
fi

built_bundle_id="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "${app_path}/Info.plist")"
if [[ "${built_bundle_id}" != com.streambridge.app* ]]; then
    echo "Built iOS application bundle identifier is ${built_bundle_id}, expected com.streambridge.app*." >&2
    exit 1
fi

# App Store validation rejects a bundle that contains two bundles with the same
# CFBundleIdentifier (ITMS-90685), so a nested framework must not reuse the
# application's identifier. The Kotlin framework is built with its own
# com.streambridge.app.ComposeApp id precisely so this holds.
nested_plists="$(find "${app_path}" -maxdepth 4 -path '*/Frameworks/*.framework/Info.plist' 2>/dev/null || true)"
if [[ -n "${nested_plists}" ]]; then
    while IFS= read -r nested_plist; do
        [[ -n "${nested_plist}" ]] || continue
        nested_id="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "${nested_plist}" 2>/dev/null || true)"
        if [[ -n "${nested_id}" && "${nested_id}" == "${built_bundle_id}" ]]; then
            echo "Nested bundle ${nested_plist} reuses the application bundle identifier ${built_bundle_id}." >&2
            exit 1
        fi
    done <<< "${nested_plists}"
fi

executable="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleExecutable' "${app_path}/Info.plist")"
architectures="$(xcrun lipo -archs "${app_path}/${executable}")"
if [[ " ${architectures} " != *" arm64 "* ]]; then
    echo "Built iOS application does not contain arm64." >&2
    exit 1
fi

if ! launch_screen_plist="$(plutil -extract UILaunchScreen xml1 -o - "${app_path}/Info.plist" 2>/dev/null)"; then
    echo "Built iOS application does not contain UILaunchScreen." >&2
    exit 1
fi
if [[ "${launch_screen_plist}" == *"<key>UILaunchScreen</key>"* ]]; then
    echo "Built iOS application contains a nested UILaunchScreen." >&2
    exit 1
fi

if [[ "${required_signing}" != "1" && -d "${app_path}/_CodeSignature" ]]; then
    echo "Built iOS application is unexpectedly signed." >&2
    exit 1
fi

widget_path="${app_path}/PlugIns/DownloadsWidgetExtension.appex"
if [[ ! -d "${widget_path}" ]]; then
    echo "Built iOS application does not contain the downloads widget." >&2
    exit 1
fi
widget_executable="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleExecutable' "${widget_path}/Info.plist")"
widget_architectures="$(xcrun lipo -archs "${widget_path}/${widget_executable}")"
if [[ " ${widget_architectures} " != *" arm64 "* ]]; then
    echo "Built downloads widget does not contain arm64." >&2
    exit 1
fi
ipa_validation_elapsed=$((SECONDS - ipa_validation_started))
echo "::notice title=IPA validation timing::${ipa_validation_elapsed}s"

ipa_packaging_started=${SECONDS}
mkdir -p "${output_directory}"
output_directory="$(cd "${output_directory}" && pwd -P)"

if [[ "${required_signing}" == "1" ]]; then
    ipa_path="${output_directory}/streambridge-${version}-full-${configuration_slug}.ipa"
    cp "${exported_ipa}" "${ipa_path}"
else
    package_root="$(mktemp -d "${TMPDIR:-/tmp}/streambridge-ios-ipa.XXXXXX")"
    trap 'rm -rf "${package_root}"; cleanup' EXIT
    mkdir -p "${package_root}/Payload"
    ditto "${app_path}" "${package_root}/Payload/StreamBridge.app"

    ipa_path="${output_directory}/streambridge-${version}-full-${configuration_slug}.ipa"
    temporary_ipa="${package_root}/streambridge-${version}-full-${configuration_slug}.ipa"
    (
        cd "${package_root}"
        /usr/bin/zip -qry "${temporary_ipa}" Payload
    )
    unzip -tq "${temporary_ipa}"
    mv "${temporary_ipa}" "${ipa_path}"
fi
ipa_packaging_elapsed=$((SECONDS - ipa_packaging_started))
echo "::notice title=IPA packaging timing::${ipa_packaging_elapsed}s"

{
    echo
    echo "### iOS IPA phase durations"
    echo
    if [[ -n "${xcode_build_elapsed:-}" ]]; then echo "- Xcode build/archive: ${xcode_build_elapsed}s"; fi
    echo "- IPA validation: ${ipa_validation_elapsed}s"
    echo "- IPA packaging: ${ipa_packaging_elapsed}s"
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"

echo "Created ${ipa_path}"
# Publish the size as a check-run annotation: the job log needs log scope, the
# annotation is part of the check run, so release evidence stays auditable.
ipa_bytes="$(wc -c <"${ipa_path}" | tr -d ' ')"
app_bytes="$(du -sk "${app_path}" | cut -f1)"
echo "::notice title=IPA size::$(basename "${ipa_path}") $(awk -v b="${ipa_bytes}" 'BEGIN {printf "%.2f", b/1048576}') MiB; StreamBridge.app $(awk -v k="${app_bytes}" 'BEGIN {printf "%.2f", k/1024}') MiB"
if [[ "${required_signing}" == "1" ]]; then
    echo "Signing: signed (${sign_identity})"
else
    echo "Signing: unsigned (no Apple signing material was provided)"
fi
