#!/bin/bash
# Publica una versión nueva de la app en GitHub (las TVs la ofrecen solas al abrir la app).
#
#   1. Sube versionCode y versionName en app/build.gradle.kts
#   2. ./publicar.sh "Qué trae esta versión"
set -euo pipefail
cd "$(dirname "$0")"

REPO=galazdanilo-dot/fluxiptv-releases
NOTES="${1:-}"
CODE=$(grep -m1 'versionCode = ' app/build.gradle.kts | grep -oE '[0-9]+')
NAME=$(grep -m1 'versionName = ' app/build.gradle.kts | sed -E 's/.*"(.*)".*/\1/')
TAG="v$NAME"

if gh release view "$TAG" -R "$REPO" >/dev/null 2>&1; then
    echo "Ya existe la versión $NAME: sube versionCode y versionName en app/build.gradle.kts" >&2
    exit 1
fi

./gradlew :app:assembleRelease
APK="$(mktemp -d)/flux.apk"
cp app/build/outputs/apk/release/app-release.apk "$APK"

# primero el APK y después version.json: así ninguna TV ve una versión que aún no se puede descargar
gh release create "$TAG" "$APK" -R "$REPO" --title "Flux IPTV $NAME" --notes "$NOTES"
URL="https://github.com/$REPO/releases/download/$TAG/flux.apk"
JSON=$(python3 -c 'import json,sys; print(json.dumps({"versionCode": int(sys.argv[1]), "versionName": sys.argv[2], "apk": sys.argv[3], "notes": sys.argv[4]}, ensure_ascii=False, indent=2))' \
    "$CODE" "$NAME" "$URL" "$NOTES")
SHA=$(gh api "repos/$REPO/contents/version.json" --jq .sha 2>/dev/null || true)
gh api -X PUT "repos/$REPO/contents/version.json" -f message="Versión $NAME" \
    -f content="$(printf '%s\n' "$JSON" | base64)" ${SHA:+-f sha="$SHA"} >/dev/null

echo "Publicada la versión $NAME."
echo "Descarga directa: $URL"
