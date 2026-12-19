#!/usr/bin/env bash
# Copyright (c) 2026 Ziur / OpControl IT Solutions
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
SECRETS_DIR="${OC_SECRETS_DIR:-$HOME/oc-workspace/secrets}"
CACHE_DIR="${OC_ANDROID_CACHE_DIR:-$HOME/oc-workspace/.android-cache}"
ARTIFACTS_DIR="${OC_ARTIFACTS_DIR:-$HOME/oc-workspace/artifacts}"
IMAGE="${OC_ANDROID_BUILDER_IMAGE:-opcontrol-android-builder:latest}"
KEYSTORE="$SECRETS_DIR/android-release.jks"
ENV_FILE="$SECRETS_DIR/android-release.env"
KEY_ALIAS="opcontrolparental"

VERSION="$(sed -n 's:.*<Version>\(.*\)</Version>.*:\1:p' "$ROOT_DIR/Directory.Build.props" | head -n 1 | tr -d '\r')"
if [[ -z "$VERSION" ]]; then
    echo "Could not read <Version> from $ROOT_DIR/Directory.Build.props" >&2
    exit 1
fi

mkdir -p "$SECRETS_DIR" "$CACHE_DIR/android-sdk" "$CACHE_DIR/gradle" "$CACHE_DIR/home" "$CACHE_DIR/android-home" "$SCRIPT_DIR/dist" "$ARTIFACTS_DIR"
chmod 700 "$SECRETS_DIR"

echo "==> Building Android builder image ($IMAGE)"
docker build -t "$IMAGE" "$SCRIPT_DIR"

if [[ ! -f "$KEYSTORE" ]]; then
    if [[ ! -f "$ENV_FILE" ]]; then
        echo "==> Generating release signing passwords"
        umask 077
        STORE_PASS="$(openssl rand -hex 20)"
        KEY_PASS="$STORE_PASS"
        cat > "$ENV_FILE" <<EOF
KEYSTORE_PASSWORD=$STORE_PASS
KEY_PASSWORD=$KEY_PASS
KEY_ALIAS=$KEY_ALIAS
EOF
        chmod 600 "$ENV_FILE"
    fi
    if [[ ! -f "$ENV_FILE" ]]; then
        echo "Keystore $KEYSTORE is missing and $ENV_FILE does not exist." >&2
        exit 1
    fi
    # shellcheck disable=SC1090
    source "$ENV_FILE"
    echo "==> Generating release keystore at $KEYSTORE"
    docker run --rm --user "$(id -u):$(id -g)" \
        -v "$SECRETS_DIR":/secrets \
        "$IMAGE" \
        keytool -genkeypair -v \
            -keystore "/secrets/$(basename "$KEYSTORE")" \
            -alias "${KEY_ALIAS}" \
            -keyalg RSA -keysize 4096 -validity 10000 \
            -storetype PKCS12 \
            -storepass "$KEYSTORE_PASSWORD" \
            -keypass "$KEY_PASSWORD" \
            -dname "CN=OpControl IT Solutions, OU=Parental OpControl, O=OpControl IT Solutions, C=MX"
    chmod 600 "$KEYSTORE"
fi

if [[ ! -f "$ENV_FILE" ]]; then
    echo "Missing $ENV_FILE for existing keystore $KEYSTORE" >&2
    exit 1
fi
chmod 600 "$ENV_FILE"
# shellcheck disable=SC1090
source "$ENV_FILE"
KEY_ALIAS="${KEY_ALIAS:-$KEY_ALIAS}"

echo "==> Building Parental OpControl Android $VERSION in Docker"
docker run --rm --user "$(id -u):$(id -g)" \
    -v "$ROOT_DIR":/src \
    -v "$CACHE_DIR":/cache \
    -v "$SECRETS_DIR":/secrets:ro \
    -e HOME=/cache/home \
    -e APP_VERSION="$VERSION" \
    -e OC_KEYSTORE_PATH=/secrets/$(basename "$KEYSTORE") \
    -e OC_KEYSTORE_PASSWORD="$KEYSTORE_PASSWORD" \
    -e OC_KEY_ALIAS="$KEY_ALIAS" \
    -e OC_KEY_PASSWORD="$KEY_PASSWORD" \
    -w /src/android \
    "$IMAGE" \
    bash -euo pipefail -c '
        SDK=/cache/android-sdk
        export ANDROID_HOME="$SDK"
        export ANDROID_SDK_ROOT="$SDK"
        export ANDROID_USER_HOME=/cache/android-home
        export GRADLE_USER_HOME=/cache/gradle
        export PATH="$ANDROID_CMDLINE_TOOLS_DIR:$PATH"

        if [ ! -d "$SDK/platforms/android-37.2" ] || [ ! -d "$SDK/build-tools/37.0.0" ]; then
            echo "==> Installing Android SDK packages into cache"
            printf "y\n%.0s" {1..80} | sdkmanager --sdk_root="$SDK" --licenses >/dev/null
            sdkmanager --sdk_root="$SDK" "platforms;android-37.2" "build-tools;37.0.0" "platform-tools" >/dev/null
        fi

        ./gradlew --no-daemon -PappVersion="$APP_VERSION" test assembleRelease
    '

OUT_APK="$SCRIPT_DIR/dist/OpControlParental-$VERSION.apk"
cp "$SCRIPT_DIR/app/build/outputs/apk/release/app-release.apk" "$OUT_APK"
cp "$OUT_APK" "$ARTIFACTS_DIR/OpControlParental-$VERSION.apk"

echo "==> APK: $OUT_APK"
ls -l "$OUT_APK"

echo "==> Release certificate SHA-256"
docker run --rm --user "$(id -u):$(id -g)" \
    -v "$SECRETS_DIR":/secrets:ro \
    "$IMAGE" \
    keytool -list -v -keystore "/secrets/$(basename "$KEYSTORE")" -alias "$KEY_ALIAS" -storepass "$KEYSTORE_PASSWORD" \
    | grep -E "SHA256:|SHA-256:" || true
