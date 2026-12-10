#!/usr/bin/env bash
# Prove the tracking credentials reached the generated build config.
#
# `materialize-tracking-properties.sh` runs before Gradle and fails when a value
# is missing, but that only shows the properties file was right at that moment.
# This checks the other end of that step: the Kotlin file Gradle generates from
# local.properties.
#
# SCOPE, learned the hard way: this reads a build INPUT. It proves generation ran
# and wrote values; it does NOT prove the app can read them. On 0.1.22 it reported
# present=true for every id while the map was keyed by names the resolver never
# looked up, so the installed app called Trakt, Simkl and MDBList unconfigured.
# Keys are matched in their storage-id form (lower_snake) because that is what
# IntegrationCredentials reads. The authoritative check is
# apk-credential-inspect.py against the packaged APK; this one only catches a
# mis-wired property early and cheaply.
#
# Only presence is reported. Values are read to decide "blank or not" and are
# never printed: the generated file is a source file, but its contents include
# credentials, so it is never dumped.
set -euo pipefail

generated="${1:-composeApp/build/generated/runtime-config/kotlin/com/nuvio/app/core/build/IntegrationCredentialBuildConfig.kt}"

if [ ! -f "${generated}" ]; then
    echo "::error::Generated IntegrationCredentialBuildConfig.kt was not found at ${generated}. generateRuntimeConfigs did not run, so no tracking credential can be in this build."
    exit 1
fi

failed=0
for name in TRAKT_CLIENT_ID SIMKL_CLIENT_ID MDBLIST_CLIENT_ID; do
    # The generated map is keyed by CredentialKey.storageId: trakt_client_id.
    storage_id="$(printf '%s' "${name}" | tr '[:upper:]' '[:lower:]')"
    # A populated entry looks like:  "trakt_client_id" to "<non-empty>",
    # An empty one:                  "trakt_client_id" to "",
    if grep -Eq "\"${storage_id}\"[[:space:]]+to[[:space:]]+\"[^\"]+\"" "${generated}"; then
        echo "${name} compiled_in=true"
        echo "::notice::${name} present=true (key ${storage_id})"
    else
        echo "${name} compiled_in=false"
        echo "::notice::${name} present=false (key ${storage_id})"
        echo "::error::${name} is empty in the generated build config, so the app would report it as unconfigured on device. The properties file defined it, but it did not reach Gradle. Check runtimeLocalPropertyValue/runtimeConfigValue wiring and the configuration cache."
        failed=1
    fi
done

# AniList and WeTrakr are OPTIONAL and never gate this check.
#
# Both ship a working built-in public client id, so a build without them is
# perfectly usable and must not fail.
#
# They are read at runtime from TrackingClientOverrides, a *different* generated
# file from the one above, so checking them here would only report what the
# credential map contains, not what the client actually uses. A mismatched
# constant name would pass a check on this file and still ship the built-in
# default. The overrides file is therefore verified separately below.
for name in ANILIST_CLIENT_ID WETRAKR_CLIENT_ID; do
    storage_id="$(printf '%s' "${name}" | tr '[:upper:]' '[:lower:]')"
    if grep -Eq "\"${storage_id}\"[[:space:]]+to[[:space:]]+\"[^\"]+\"" "${generated}"; then
        echo "${name} in_credential_map=true (optional)"
    else
        echo "${name} in_credential_map=false (optional)"
    fi
done

# The file AniListConfig / WeTrakrConfig actually read. Optional: absent means the
# built-in default applies, which is valid. Reported so a typo is visible.
overrides="${2:-composeApp/build/generated/runtime-config/kotlin/com/nuvio/app/core/build/TrackingClientOverrides.kt}"
if [ -f "${overrides}" ]; then
    for constant in ANILIST_CLIENT_ID WETRAKR_CLIENT_ID; do
        # A populated override looks like:  const val ANILIST_CLIENT_ID = "<non-empty>"
        if grep -Eq "const val ${constant}[[:space:]]*=[[:space:]]*\"[^\"]+\"" "${overrides}"; then
            echo "${constant} override_compiled_in=true (optional)"
            echo "::notice::${constant} build_override_present=true (optional)"
        else
            echo "${constant} override_compiled_in=false (optional; the built-in default applies)"
            echo "::notice::${constant} build_override_present=false (optional, built-in default applies)"
        fi
    done
else
    echo "::warning::${overrides} was not found; AniList/WeTrakr overrides could not be checked. They are optional, so this does not fail the build."
fi

# Trakt PKCE: a client id is the whole credential. Never require the secret.
if grep -Eq '"trakt_client_secret"[[:space:]]+to[[:space:]]+"[^"]+"' "${generated}"; then
    echo "TRAKT_CLIENT_SECRET compiled_in=true (optional, legacy)"
else
    echo "TRAKT_CLIENT_SECRET compiled_in=false (expected for PKCE)"
fi

if [ "${failed}" -ne 0 ]; then
    exit 1
fi
echo "All required tracking client ids reached the generated config (AniList/WeTrakr optional)."
echo "This is a build-input check. Its readability inside the APK is verified separately."
