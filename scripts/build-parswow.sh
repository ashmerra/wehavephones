#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEFAULT_JAVA17="/Library/Java/JavaVirtualMachines/openjdk-17.jdk/Contents/Home"
GRADLE_RESET=0
RELEASE=0
# The release signing key: four settings, read from the environment or else from
# this file (KEY=value lines; PARSWOW_SIGNING_ENV names another file).
SIGNING_ENV_FILE="${PARSWOW_SIGNING_ENV:-$HOME/.config/parswow/signing.env}"
SIGNING_VARS=(PARSWOW_KEYSTORE PARSWOW_KEYSTORE_PASS PARSWOW_KEY_ALIAS PARSWOW_KEY_PASS)

if [[ -f "$ROOT_DIR/.tools/env.sh" ]]; then
  # shellcheck disable=SC1091
  source "$ROOT_DIR/.tools/env.sh"
fi

java_major_version() {
  local java_home="$1"
  if [[ -x "$java_home/bin/java" ]]; then
    "$java_home/bin/java" -version 2>&1 | head -n 1 | sed -E 's/.*version "([0-9]+).*/\1/'
  fi
}

usage() {
  cat <<'USAGE'
Build the ParsWow APK (parswow flavor).

Usage:
  scripts/build-parswow.sh [--release] [--reset-gradle]

Without --release this builds the debug APK. It installs as com.parswow.dev
("ParsWow Dev"), next to a release build, and is signed with your local debug
key unless PARSWOW_KEYSTORE (with PARSWOW_KEYSTORE_PASS,
PARSWOW_KEY_ALIAS and PARSWOW_KEY_PASS) names another key.
  app/build/outputs/apk/parswow/debug/app-parswow-debug.apk

--release builds com.parswow (ParsWow), signed with the release key.
The four PARSWOW_* signing settings above come from the environment or, for
those not set there, from ~/.config/parswow/signing.env (KEY=value lines;
PARSWOW_SIGNING_ENV names another file). The file is read, never executed,
and no value from it is printed. The script then verifies the signature and the
manifest and writes
  out/release/ParsWow-<version>.apk
  out/release/SHA256SUMS

Options:
  --release        Build, verify and stage the signed release APK.
  --reset-gradle   Clear Gradle native and wrapper caches (~/.gradle) before build.
USAGE
}

trim() {
  local text="$1"
  text="${text#"${text%%[![:space:]]*}"}"
  printf '%s' "${text%"${text##*[![:space:]]}"}"
}

# Fill each release signing setting that the environment leaves empty from the
# signing file. The file is parsed and never sourced, and only the names of
# missing settings are ever printed, never a value.
load_release_signing() {
  local file="$SIGNING_ENV_FILE" line key value number=0 name missing="" note=""
  if [[ -f "$file" ]]; then
    while IFS= read -r line || [[ -n "$line" ]]; do
      number=$((number + 1))
      line="$(trim "${line%$'\r'}")"
      if [[ -z "$line" || "$line" == \#* ]]; then
        continue
      fi
      line="${line#export }"
      key="$(trim "${line%%=*}")"
      if [[ "$line" != *=* || ! "$key" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]]; then
        echo "[build-parswow] $file:$number ignored, expected KEY=value" >&2
        continue
      fi
      value="$(trim "${line#*=}")"
      case "$value" in
        \"*\" | \'*\') value="${value:1:${#value}-2}" ;;
      esac
      case "$key" in
        PARSWOW_KEYSTORE | PARSWOW_KEYSTORE_PASS | PARSWOW_KEY_ALIAS | PARSWOW_KEY_PASS)
          if [[ -z "${!key:-}" ]]; then
            printf -v "$key" '%s' "$value"
          fi
          ;;
      esac
    done < "$file"
  else
    note=" (that file does not exist)"
  fi
  for name in "${SIGNING_VARS[@]}"; do
    if [[ -z "${!name:-}" ]]; then
      missing="${missing:+$missing, }$name"
    fi
  done
  if [[ -n "$missing" ]]; then
    {
      echo "[build-parswow] --release needs the release signing key, but these are not set: $missing"
      echo "[build-parswow] Set PARSWOW_KEYSTORE, PARSWOW_KEYSTORE_PASS, PARSWOW_KEY_ALIAS and"
      echo "[build-parswow] PARSWOW_KEY_PASS in the environment, or as KEY=value lines in $file$note."
    } >&2
    return 1
  fi
  # shellcheck disable=SC2088 # match a literal ~/ prefix, then expand it
  case "$PARSWOW_KEYSTORE" in
    "~/"*) PARSWOW_KEYSTORE="$HOME/${PARSWOW_KEYSTORE#"~/"}" ;;
    /*) ;;
    *) PARSWOW_KEYSTORE="$ROOT_DIR/$PARSWOW_KEYSTORE" ;;
  esac
  if [[ ! -f "$PARSWOW_KEYSTORE" ]]; then
    echo "[build-parswow] The release keystore does not exist: $PARSWOW_KEYSTORE" >&2
    return 1
  fi
  return 0
}

# Check the signed release APK and copy it to out/release/ with a checksum file.
package_release() {
  local apk="$1" apksigner badging signer package_name version_name release_dir release_apk checksum
  apksigner="${APKSIGNER:-$(dirname "$AAPT2")/apksigner}"
  if [[ ! -x "$apksigner" ]]; then
    apksigner="$(command -v apksigner || true)"
  fi
  if [[ -z "$apksigner" ]]; then
    echo "[build-parswow] apksigner not found next to $AAPT2. Run scripts/setup-dev.sh or set APKSIGNER." >&2
    return 1
  fi

  echo "[build-parswow] Verifying the release signature ..."
  # apksigner starts whichever java is first on PATH; use the JDK this script selected.
  if ! signer="$(PATH="$JAVA_HOME/bin:$PATH" "$apksigner" verify --print-certs "$apk" 2>&1)"; then
    printf '%s\n' "$signer" >&2
    echo "[build-parswow] apksigner could not verify $apk" >&2
    return 1
  fi
  printf '%s\n' "$signer"

  echo "[build-parswow] Checking the release manifest ..."
  badging="$("$AAPT2" dump badging "$apk")"
  package_name="$(sed -n "s/^package: name='\([^']*\)'.*/\1/p" <<<"$badging" | head -n 1)"
  version_name="$(sed -n "s/^package: .*versionName='\([^']*\)'.*/\1/p" <<<"$badging" | head -n 1)"
  if [[ "$package_name" != "com.parswow" ]]; then
    echo "[build-parswow] The release APK is package '$package_name', expected com.parswow." >&2
    return 1
  fi
  if grep -q '^application-debuggable' <<<"$badging"; then
    echo "[build-parswow] The release APK is debuggable; refusing to stage it." >&2
    return 1
  fi
  if [[ ! "$version_name" =~ ^[0-9A-Za-z][0-9A-Za-z._+-]*$ ]]; then
    echo "[build-parswow] Unexpected versionName '$version_name' in the release APK." >&2
    return 1
  fi

  release_dir="$ROOT_DIR/out/release"
  release_apk="$release_dir/ParsWow-$version_name.apk"
  mkdir -p "$release_dir"
  cp -f "$apk" "$release_apk"
  (cd "$release_dir" && sha256sum "ParsWow-$version_name.apk" > SHA256SUMS)
  checksum="$(awk '{ print $1 }' "$release_dir/SHA256SUMS")"
  echo "[build-parswow] Release APK: $release_apk"
  echo "[build-parswow] SHA-256: $checksum"
}

for arg in "$@"; do
  case "$arg" in
    --release)
      RELEASE=1
      ;;
    --reset-gradle)
      GRADLE_RESET=1
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $arg" >&2
      usage >&2
      exit 2
      ;;
  esac
done

# Fail before any download or compilation when the release key is not available.
if [[ "$RELEASE" -eq 1 ]]; then
  load_release_signing
fi

if [[ "$GRADLE_RESET" -eq 1 ]]; then
  echo "[build-parswow] Resetting Gradle caches in ~/.gradle ..."
  rm -rf "$HOME/.gradle/wrapper/dists/gradle-7.4-bin"* "$HOME/.gradle/native"
fi

if [[ -n "${JAVA_HOME:-}" ]]; then
  major="$(java_major_version "$JAVA_HOME")"
  if [[ "$major" != "17" ]]; then
    echo "[build-parswow] Detected JAVA_HOME=$JAVA_HOME (java major=$major), overriding to JDK 17 for compatibility."
    unset JAVA_HOME
  fi
fi

if [[ -z "${JAVA_HOME:-}" ]]; then
  if [[ -d "$DEFAULT_JAVA17" ]]; then
    export JAVA_HOME="$DEFAULT_JAVA17"
  elif command -v /usr/libexec/java_home >/dev/null 2>&1; then
    JAVA_HOME="$(/usr/libexec/java_home -v 17)"
    export JAVA_HOME
  else
    echo "[build-parswow] Could not find JDK 17. Run scripts/setup-dev.sh or set JAVA_HOME." >&2
    exit 1
  fi
fi

if [[ ! -x "$JAVA_HOME/bin/java" ]]; then
  echo "[build-parswow] JAVA_HOME does not contain a usable java binary: $JAVA_HOME" >&2
  exit 1
fi

echo "[build-parswow] Using JAVA_HOME=$JAVA_HOME"
"$JAVA_HOME/bin/java" -version

cd "$ROOT_DIR"

echo "[build-parswow] Ensuring native dependencies are available..."
bash "$ROOT_DIR/scripts/fetch-native-deps.sh"

echo "[build-parswow] Ensuring large assets are available..."
bash "$ROOT_DIR/scripts/fetch-large-assets.sh"

echo "[build-parswow] Verifying the pinned Mesa Turnip bundle..."
python3 "$ROOT_DIR/scripts/verify-parswow-turnip.py"

echo "[build-parswow] Ensuring the bundled ConsolePort addon is available..."
bash "$ROOT_DIR/scripts/fetch-consoleport.sh"

echo "[build-parswow] Ensuring the pinned GE-Proton layer is bundled..."
python3 "$ROOT_DIR/scripts/fetch-parswow-wine.py"

if [[ "$RELEASE" -eq 1 ]]; then
  VARIANT="release"
  GRADLE_TASK=":app:assembleParswowRelease"
else
  VARIANT="debug"
  GRADLE_TASK=":app:assembleParswowDebug"
fi
echo "[build-parswow] Running Gradle ${GRADLE_TASK#:app:} ..."
GRADLE_SIGN_ARGS=()
if [[ "$RELEASE" -eq 1 ]]; then
  # Never echo these arguments: they carry the key passwords.
  echo "[build-parswow] Release signing: key alias $PARSWOW_KEY_ALIAS in $PARSWOW_KEYSTORE"
  GRADLE_SIGN_ARGS+=(
    "-Pandroid.injected.signing.store.file=$PARSWOW_KEYSTORE"
    "-Pandroid.injected.signing.store.password=$PARSWOW_KEYSTORE_PASS"
    "-Pandroid.injected.signing.key.alias=$PARSWOW_KEY_ALIAS"
    "-Pandroid.injected.signing.key.password=$PARSWOW_KEY_PASS"
  )
elif [[ -n "${PARSWOW_KEYSTORE:-}" ]]; then
  echo "[build-parswow] Signing overrides: PARSWOW_KEYSTORE=$PARSWOW_KEYSTORE"
  GRADLE_SIGN_ARGS+=("-Pandroid.injected.signing.store.file=$PARSWOW_KEYSTORE")
  if [[ -n "${PARSWOW_KEYSTORE_PASS:-}" ]]; then
    GRADLE_SIGN_ARGS+=("-Pandroid.injected.signing.store.password=$PARSWOW_KEYSTORE_PASS")
  fi
  if [[ -n "${PARSWOW_KEY_ALIAS:-}" ]]; then
    GRADLE_SIGN_ARGS+=("-Pandroid.injected.signing.key.alias=$PARSWOW_KEY_ALIAS")
  fi
  if [[ -n "${PARSWOW_KEY_PASS:-}" ]]; then
    GRADLE_SIGN_ARGS+=("-Pandroid.injected.signing.key.password=$PARSWOW_KEY_PASS")
  fi
fi
# AGP 7.4's bundled aapt2 cannot read the compileSdk 36 android.jar, which
# provides android:pageSizeCompat. Use the matching build-tools aapt2 instead.
SDK_DIR="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$SDK_DIR" && -f local.properties ]]; then
  SDK_DIR="$(sed -n 's/^sdk\.dir=//p' local.properties)"
fi
AAPT2="${AAPT2:-$SDK_DIR/build-tools/36.0.0/aapt2}"
if [[ ! -x "$AAPT2" ]]; then
  echo "[build-parswow] aapt2 36.0.0 not found at $AAPT2. Run scripts/setup-dev.sh or set AAPT2." >&2
  exit 1
fi
bash ./gradlew "$GRADLE_TASK" "-Pandroid.aapt2FromMavenOverride=$AAPT2" "${GRADLE_SIGN_ARGS[@]}"

APK_PATH="app/build/outputs/apk/parswow/$VARIANT/app-parswow-$VARIANT.apk"
if [[ -f "$APK_PATH" ]]; then
  echo "[build-parswow] Build succeeded: $APK_PATH"
else
  echo "[build-parswow] Build completed but APK not found at $APK_PATH" >&2
  exit 1
fi

if [[ "$RELEASE" -eq 1 ]]; then
  package_release "$APK_PATH"
fi
