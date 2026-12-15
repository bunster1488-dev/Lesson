#!/usr/bin/env bash
set -euo pipefail
umask 077
export LC_ALL=C

input_dir="${1:?Provide the unsigned APK directory}"
output_dir="${2:?Provide the signed APK directory}"
: "${LESSON_KEYSTORE_BASE64:?Configure LESSON_KEYSTORE_BASE64 in the signing environment}"
: "${LESSON_KEYSTORE_PASSWORD:?Configure LESSON_KEYSTORE_PASSWORD}"
: "${LESSON_KEY_ALIAS:?Configure LESSON_KEY_ALIAS}"
: "${LESSON_KEY_PASSWORD:?Configure LESSON_KEY_PASSWORD}"
: "${LESSON_SIGNING_CERT_SHA256:?Configure the expected certificate fingerprint}"

sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
build_tools="$sdk_root/build-tools/35.0.0"
if [[ ! -x "$build_tools/apksigner" || ! -x "$build_tools/aapt" ]]; then
    printf 'Android Build Tools 35.0.0 are required.\n' >&2
    exit 1
fi
expected_fingerprint="${LESSON_SIGNING_CERT_SHA256//:/}"
expected_fingerprint="${expected_fingerprint,,}"
[[ "$expected_fingerprint" =~ ^[0-9a-f]{64}$ ]]

work_dir="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/lesson-signing.XXXXXXXX")"
keystore="$work_dir/app.keystore"
aligned_apk="$work_dir/aligned.apk"
cleanup() {
    [[ ! -f "$keystore" ]] || unlink "$keystore"
    [[ ! -f "$aligned_apk" ]] || unlink "$aligned_apk"
    rmdir "$work_dir"
}
trap cleanup EXIT
printf '%s' "$LESSON_KEYSTORE_BASE64" | base64 --decode > "$keystore"
unset LESSON_KEYSTORE_BASE64

mkdir -p "$output_dir"
version=''
version_code=''
asset_names=()
for abi in universal arm64-v8a armeabi-v7a x86 x86_64; do
    source_apk="$input_dir/app-$abi-release-unsigned.apk"
    [[ -f "$source_apk" ]]
    "$build_tools/zipalign" -f -P 16 4 "$source_apk" "$aligned_apk"
    badging="$("$build_tools/aapt" dump badging "$source_apk")"
    native_code="$(sed -n 's/^native-code: //p' <<< "$badging" | tr -d "'")"
    read -r -a apk_abis <<< "$native_code"
    if [[ "$abi" == universal ]]; then
        [[ "${#apk_abis[@]}" -eq 4 ]]
        for required_abi in arm64-v8a armeabi-v7a x86 x86_64; do
            [[ " ${apk_abis[*]} " == *" $required_abi "* ]]
        done
    else
        [[ "${apk_abis[*]}" == "$abi" ]]
    fi
    package_line="${badging%%$'\n'*}"
    package_pattern="^package: name='app\.lesson' versionCode='([0-9]+)' versionName='([0-9]+\.[0-9]+(\.[0-9]+)?)'"
    [[ "$package_line" =~ $package_pattern ]]
    apk_version_code="${BASH_REMATCH[1]}"
    apk_version="${BASH_REMATCH[2]}"
    version="${version:-$apk_version}"
    version_code="${version_code:-$apk_version_code}"
    [[ "$version" == "$apk_version" && "$version_code" == "$apk_version_code" ]]
    apk_name="Lesson-$version-$abi.apk"
    signed_apk="$output_dir/$apk_name"
    idsig_file="$signed_apk.idsig"
    "$build_tools/apksigner" sign --ks "$keystore" --ks-key-alias "$LESSON_KEY_ALIAS" \
        --ks-pass env:LESSON_KEYSTORE_PASSWORD --key-pass env:LESSON_KEY_PASSWORD \
        --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled true \
        --out "$signed_apk" "$aligned_apk"
    if [[ ! -s "$idsig_file" ]]; then
        printf 'Missing APK Signature Scheme v4 sidecar for %s\n' "$abi" >&2
        exit 1
    fi
    # Build Tools 35.0.0 does not verify adjacent .idsig files implicitly.
    # A mismatched sidecar can leave the command successful with v4=false.
    certificate_report="$("$build_tools/apksigner" verify --verbose --print-certs \
        --v4-signature-file "$idsig_file" "$signed_apk")"
    for scheme in 2 3 4; do
        if ! grep -Fxq "Verified using v$scheme scheme (APK Signature Scheme v$scheme): true" <<< "$certificate_report"; then
            printf 'APK Signature Scheme v%s did not verify for %s\n' "$scheme" "$abi" >&2
            exit 1
        fi
    done
    if ! grep -Fxq 'Number of signers: 1' <<< "$certificate_report"; then
        printf 'Expected exactly one signer for %s\n' "$abi" >&2
        exit 1
    fi
    if grep -Eq '^Signer #1 certificate DN: .*CN=Android Debug(,|$)' <<< "$certificate_report"; then
        printf 'The Android debug certificate cannot sign the stable release APKs\n' >&2
        exit 1
    fi
    fingerprint="$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' <<< "$certificate_report")"
    if [[ "$fingerprint" != "$expected_fingerprint" ]]; then
        printf 'Unexpected signing certificate for %s\n' "$abi" >&2
        exit 1
    fi
    asset_names+=("$apk_name" "$apk_name.idsig")
done
(cd "$output_dir" && sha256sum "${asset_names[@]}" > SHA256SUMS.txt)
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
    printf 'tag=v%s\n' "$version" >> "$GITHUB_OUTPUT"
fi
