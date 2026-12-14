#!/usr/bin/env bash
# Materialise local.properties from the NUVIO_LOCAL_PROPERTIES_BASE64 secret.
#
# Used by the Android build job so a CI-built APK carries the same tracking
# credentials a release does. Before this existed the build job never created
# local.properties at all, so Trakt/Simkl/MDBList composed fine but shipped with
# empty client ids and the app reported "not configured" on device.
#
# Safety properties, all deliberate:
#   * Only property NAMES are ever printed. Values never reach the log.
#   * A malformed secret is decoded to a temp file first, so a half-written
#     local.properties can never be consumed by Gradle.
#   * A missing secret is a hard error, not a silent empty build. An APK that
#     cannot connect the required providers is worse than a failed job.
#   * TRAKT_CLIENT_SECRET is never required: Trakt signs in with PKCE and needs
#     only the client id.
#
# Usage: materialize-tracking-properties.sh [--optional]
#   --optional  warn instead of failing when the secret is absent
set -euo pipefail

optional="${1:-}"

property_present() {
    grep -Eq "^[[:space:]]*$1[[:space:]]*=[[:space:]]*[^[:space:]]" local.properties
}

if [ -z "${NUVIO_LOCAL_PROPERTIES_BASE64:-}" ]; then
    if [ "${optional}" = "--optional" ]; then
        : > local.properties
        echo "::warning::NUVIO_LOCAL_PROPERTIES_BASE64 is not set; this build carries no tracking credentials."
        exit 0
    fi
    echo "::error::NUVIO_LOCAL_PROPERTIES_BASE64 is not set, so no tracking credentials can be compiled in. Set it to the base64 of local.properties (base64 -w0 local.properties; macOS: base64 -i local.properties). See docs/TRACKING-CREDENTIAL-SETUP.md."
    exit 1
fi

decoded="$(mktemp)"
trap 'rm -f "${decoded}"' EXIT
if ! printf '%s' "${NUVIO_LOCAL_PROPERTIES_BASE64:-}" | base64 --decode > "${decoded}" 2>/dev/null; then
    echo "::error::NUVIO_LOCAL_PROPERTIES_BASE64 is set but is not valid base64, so no local.properties can be produced. Recreate it with: base64 -w0 local.properties  (macOS: base64 -i local.properties). See docs/TRACKING-CREDENTIAL-SETUP.md."
    exit 1
fi

# Reject a secret that decoded to nothing or to binary instead of properties.
if ! grep -Eq '^[[:space:]]*[A-Za-z0-9_.-]+[[:space:]]*=' "${decoded}"; then
    echo "::error::NUVIO_LOCAL_PROPERTIES_BASE64 decoded but contains no KEY=value lines, so it is not a local.properties file. Encode the properties file itself, not a single value."
    exit 1
fi

mv "${decoded}" local.properties

# sdk.dir points at the CI runner's SDK and would break a developer machine; the
# release workflow strips the same keys for the same reason.
sed -i -E '/^[[:space:]]*(sdk\.dir|NUVIO_RELEASE_STORE_FILE)[[:space:]]*=/d' local.properties

echo "Decoded local.properties defines these properties (names only, never values):"
grep -E '^[[:space:]]*[A-Za-z0-9_.-]+[[:space:]]*=' local.properties \
    | sed -E 's/^[[:space:]]*([A-Za-z0-9_.-]+)[[:space:]]*=.*$/\1/' \
    | sort -u

# Presence-only gate. TRAKT_CLIENT_SECRET is absent on purpose: PKCE needs only
# the client id, and requiring a secret pushed users into compiling one in.
missing=()
for property_name in TRAKT_CLIENT_ID SIMKL_CLIENT_ID MDBLIST_CLIENT_ID; do
    if property_present "${property_name}"; then
        echo "${property_name} present=true"
    else
        echo "${property_name} present=false"
        missing+=("${property_name}")
    fi
done

# Optional, never gated: both ship a built-in public client id, so their absence
# is not an error. Reported so a typo is visible rather than silently ignored.
for property_name in ANILIST_CLIENT_ID WETRAKR_CLIENT_ID; do
    if property_present "${property_name}"; then
        echo "${property_name} present=true (optional)"
    else
        echo "${property_name} present=false (optional; built-in default applies)"
    fi
done

{
    echo "### Tracking credentials in this build"
    echo
    echo "Source: \`NUVIO_LOCAL_PROPERTIES_BASE64\` (presence only, values never printed)."
    echo
    echo "| Property | Present |"
    echo "| --- | --- |"
    for property_name in TRAKT_CLIENT_ID SIMKL_CLIENT_ID MDBLIST_CLIENT_ID; do
        if property_present "${property_name}"; then
            echo "| \`${property_name}\` | yes |"
        else
            echo "| \`${property_name}\` | **no** |"
        fi
    done
    for property_name in ANILIST_CLIENT_ID WETRAKR_CLIENT_ID; do
        if property_present "${property_name}"; then
            echo "| \`${property_name}\` (optional) | yes |"
        else
            echo "| \`${property_name}\` (optional) | no — built-in default applies |"
        fi
    done
    if property_present TRAKT_CLIENT_SECRET; then
        echo "| \`TRAKT_CLIENT_SECRET\` (optional, legacy) | yes |"
    else
        echo "| \`TRAKT_CLIENT_SECRET\` (optional, legacy) | no — expected for a PKCE app |"
    fi
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"

if [ "${#missing[@]}" -gt 0 ]; then
    echo "::error::The decoded local.properties is missing: ${missing[*]}. This APK would show those providers as unconfigured, so the build is stopped instead."
    exit 1
fi

echo "All required tracking properties present."
