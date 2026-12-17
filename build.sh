#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
tools="${ANDROID_BUILD_TOOLS:-$sdk/build-tools/${BUILD_TOOLS_VERSION:-36.0.0}}"
platform="${ANDROID_PLATFORM_JAR:-$sdk/platforms/android-${COMPILE_SDK:-35}/android.jar}"
[[ -f "$platform" && -x "$tools/aapt2" ]] || {
  echo "Android SDK platform or build tools not found." >&2
  exit 1
}
rm -rf build
mkdir -p build/{classes,gen,dex}
"$tools/aapt2" compile --dir res -o build/res.zip
"$tools/aapt2" link -I "$platform" --manifest AndroidManifest.xml --java build/gen -o build/unsigned.apk build/res.zip
mapfile -d '' sources < <(find src build/gen -name '*.java' -print0)
javac -source 8 -target 8 -classpath "$platform" -d build/classes "${sources[@]}"
mapfile -d '' classes < <(find build/classes -name '*.class' -print0)
"$tools/d8" --min-api 28 --lib "$platform" --output build/dex "${classes[@]}"
(cd build/dex && zip -q -j ../unsigned.apk classes*.dex)
"$tools/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
stamp="$(TZ=Europe/Moscow date +%Y-%m-%d_%H%M)"
if [[ -n "${GPDF_KEYSTORE:-}" ]]; then
  : "${GPDF_KEY_ALIAS:?}" "${GPDF_KEYSTORE_PASSWORD:?}" "${GPDF_KEY_PASSWORD:?}"
  out="build/G_PDF_Viewer_${stamp}.apk"
  "$tools/apksigner" sign --ks "$GPDF_KEYSTORE" --ks-key-alias "$GPDF_KEY_ALIAS" --ks-pass env:GPDF_KEYSTORE_PASSWORD --key-pass env:GPDF_KEY_PASSWORD --out "$out" build/aligned.apk
  "$tools/apksigner" verify --verbose "$out"
else
  out="build/G_PDF_Viewer_unsigned_${stamp}.apk"
  cp build/aligned.apk "$out"
  echo "Unsigned APK; sign before installing."
fi
printf 'APK: %s\n' "$out"
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  printf 'stamp=%s\napk=%s\n' "$stamp" "$out" >> "$GITHUB_OUTPUT"
fi
