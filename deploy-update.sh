#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

PROJECT=ourverse-98c44
REPO=Arun125arun/ourverse
VERSION_URL="https://$PROJECT.web.app/version.json"
ANDROID_SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
BUILD_TOOLS=$(find "$ANDROID_SDK/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)

tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT

fail() {
    echo "$*" >&2
    exit 1
}

curl -fsS --max-time 20 "$VERSION_URL" -o "$tmp/published.json"
published=$(python3 - "$tmp/published.json" <<'PY'
import json
import re
import sys

with open(sys.argv[1]) as file:
    release = json.load(file)
code = release["versionCode"]
name = release["versionName"]
url = release["url"]
if (
    type(code) is not int or code <= 0
    or not isinstance(name, str) or not re.fullmatch(r"[0-9][A-Za-z0-9._-]{0,63}", name)
    or url != f"https://github.com/Arun125arun/ourverse/releases/download/v{name}/OurVerse-v{name}.apk"
):
    sys.exit("Published update manifest is invalid.")
print(code, url)
PY
)
read -r published_code published_url <<< "$published"

./gradlew assembleRelease -x uploadCrashlyticsMappingFileRelease "$@"

apk=app/build/outputs/apk/release/app-release.apk
badging=$("$BUILD_TOOLS/aapt" dump badging "$apk")
[[ $badging =~ ^package:\ name=\'com\.lovenote\.app\'\ versionCode=\'([0-9]+)\'\ versionName=\'([0-9][A-Za-z0-9._-]{0,63})\' ]] ||
    fail "The APK does not have a valid OurVerse package and version."
code=${BASH_REMATCH[1]}
version=${BASH_REMATCH[2]}
tag="v$version"
asset="OurVerse-$tag.apk"
url="https://github.com/$REPO/releases/download/$tag/$asset"

if (( code < published_code )) || { (( code == published_code )) && [[ $url != "$published_url" ]]; }; then
    fail "Increase versionCode and choose a new versionName before publishing."
fi

curl -fsSL --proto '=https' --max-time 120 "$published_url" -o "$tmp/published.apk"
signature() {
    "$BUILD_TOOLS/apksigner" verify --print-certs "$1" |
        awk -F ': ' '/certificate SHA-256 digest:/ {print tolower($NF)}' | sort -u
}
published_signature=$(signature "$tmp/published.apk")
signature=$(signature "$apk")
[[ -n $signature && $signature == "$published_signature" ]] ||
    fail "The APK signing certificate does not match the installed release. Set OURVERSE_SIGNING_KEYSTORE to the original signing keystore."

if (( code == published_code )); then
    cmp -s "$apk" "$tmp/published.apk" ||
        fail "Version $version is already published with a different APK. Bump the version for any changes."
    echo "OurVerse $version is already published."
    exit 0
fi

cp "$apk" "$tmp/$asset"
if gh release view "$tag" --repo "$REPO" >/dev/null 2>&1; then
    # An upload can succeed before Hosting deploys. Reuse the same public APK on retry.
    curl -fsSL --proto '=https' --max-time 120 "$url" -o "$tmp/uploaded.apk"
else
    gh release create "$tag" "$tmp/$asset" --repo "$REPO" \
        --target "$(git rev-parse HEAD)" --title "OurVerse $version" --generate-notes
    curl -fsSL --proto '=https' --retry 3 --retry-all-errors --max-time 120 "$url" -o "$tmp/uploaded.apk"
fi
cmp -s "$apk" "$tmp/uploaded.apk" ||
    fail "The release tag already serves a different APK. Choose a new versionName."

curl -fsS --max-time 20 "$VERSION_URL" -o "$tmp/before-deploy.json"
cmp -s "$tmp/published.json" "$tmp/before-deploy.json" ||
    fail "The live update manifest changed while the APK was being uploaded. Run the release check again."

cp hosting/version.json "$tmp/local-version.json"
printf '{"versionCode": %s, "versionName": "%s", "url": "%s"}\n' "$code" "$version" "$url" > hosting/version.json
if ! npx --no-install firebase-tools deploy --only hosting --project "$PROJECT"; then
    cp "$tmp/local-version.json" hosting/version.json
    fail "Hosting deploy failed. Retry with the same APK."
fi

echo "Published OurVerse $version (code $code)"
echo "Download page  https://$PROJECT.web.app"
echo "Direct APK     $url"
