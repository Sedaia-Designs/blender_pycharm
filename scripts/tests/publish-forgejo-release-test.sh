#!/usr/bin/env bash

set -euo pipefail

project_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
test_root="$(mktemp -d "${TMPDIR:-/tmp}/blender-forgejo-release-test.XXXXXX")"
trap 'rm -rf -- "$test_root"' EXIT

fixture="$test_root/fixture"
state="$test_root/forgejo"
mkdir -p "$fixture/build/distributions" "$fixture/.release" "$state/assets" "$test_root/bin"
git init -q --bare "$test_root/origin.git"
git -C "$fixture" init -q
git -C "$fixture" -c user.name='Release Test' -c user.email='release-test@example.invalid' commit --allow-empty -qm 'Release fixture'
git -C "$fixture" remote add origin "$test_root/origin.git"
git -C "$fixture" push -q origin HEAD:refs/heads/main
source_sha="$(git -C "$fixture" rev-parse HEAD)"
asset_name=BlenderPythonDevelopment-1.2.3.zip
printf 'fixture plugin archive\n' > "$fixture/build/distributions/$asset_name"
printf 'Release notes\n' > "$fixture/.release/release-notes.md"
printf 'TAG_NAME=v1.2.3\nRELEASE_VERSION=1.2.3\nASSET_NAME=%s\nSOURCE_SHA=%s\nSOURCE_RUN_ID=1\n' "$asset_name" "$source_sha" > "$fixture/.release/release.env"
(cd "$fixture" && shasum -a 256 "build/distributions/$asset_name" > .release/SHA256SUMS)

# Stub curl: emulates the Forgejo release endpoints used by the script and keeps state in $STUB_STATE.
cat > "$test_root/bin/curl" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
method=GET out=/dev/null url='' form='' data=''
while [ "$#" -gt 0 ]; do
  case "$1" in
    -X) method="$2"; shift ;;
    -o) out="$2"; shift ;;
    -F) form="${2#attachment=@}"; shift ;;
    --data-binary) data="${2#@}"; shift ;;
    -w|-H) shift ;;
    -*) ;;
    *) url="$1" ;;
  esac
  shift
done
printf '%s %s\n' "$method" "$url" >> "$STUB_STATE/log"
release="$STUB_STATE/release.json"
respond() { printf '%s' "$2" > "$out"; printf '%s' "$1"; }
case "$method $url" in
  "GET https://forge.test/dl/"*) cp "$STUB_STATE/assets/${url##*/}" "$out" ;;
  "GET "*/releases/tags/*) if [ -f "$release" ]; then respond 200 "$(cat "$release")"; else respond 404 '{}'; fi ;;
  "POST "*/releases)
    tag="$(jq -r .tag_name "$data")"
    git -C "$STUB_ORIGIN" tag "$tag" "$(jq -r .target_commitish "$data")"
    jq '{id: 7, tag_name, assets: []}' "$data" > "$release"
    respond 201 "$(cat "$release")" ;;
  "POST "*/releases/7/assets\?name=*)
    name="${url##*name=}"
    cp "$form" "$STUB_STATE/assets/$name"
    jq --arg n "$name" '.assets += [{name: $n, browser_download_url: ("https://forge.test/dl/" + $n)}]' "$release" > "$release.tmp"
    mv "$release.tmp" "$release"
    respond 201 '{}' ;;
  "GET "*/releases/7) respond 200 "$(cat "$release")" ;;
  *) printf 'Unexpected request: %s %s\n' "$method" "$url" >&2; exit 22 ;;
esac
STUB
chmod +x "$test_root/bin/curl"

publish() {
  (cd "$fixture" && PATH="$test_root/bin:$PATH" STUB_STATE="$state" STUB_ORIGIN="$test_root/origin.git" \
    FORGEJO_TOKEN=test-token GITHUB_REPOSITORY=owner/repo GITHUB_SERVER_URL=https://forge.test \
    bash "$project_root/scripts/publish-forgejo-release.sh")
}

if ! publish >/dev/null; then
  printf 'FAIL: a new release was not created.\n' >&2
  exit 1
fi
if [ "$(git -C "$test_root/origin.git" rev-parse 'v1.2.3^{commit}')" != "$source_sha" ] ||
   ! cmp -s "$state/assets/$asset_name" "$fixture/build/distributions/$asset_name"; then
  printf 'FAIL: the release tag or uploaded ZIP does not match the validated build.\n' >&2
  exit 1
fi
if ! jq -e '.assets | length == 2' "$state/release.json" >/dev/null; then
  printf 'FAIL: the release does not carry exactly the ZIP and checksum manifest.\n' >&2
  exit 1
fi

: > "$state/log"
if ! publish >/dev/null || grep -q '^POST' "$state/log"; then
  printf 'FAIL: rerunning against a matching release was not a read-only success.\n' >&2
  exit 1
fi

jq '.assets = []' "$state/release.json" > "$state/release.tmp" && mv "$state/release.tmp" "$state/release.json"
if ! publish >/dev/null || ! jq -e '.assets | length == 2' "$state/release.json" >/dev/null; then
  printf 'FAIL: a release left without assets was not completed.\n' >&2
  exit 1
fi

printf 'tampered\n' >> "$state/assets/$asset_name"
if publish >/dev/null 2>&1; then
  printf 'FAIL: a release asset that differs from the validated ZIP was accepted.\n' >&2
  exit 1
fi

rm "$state/release.json"
if publish >/dev/null 2>&1; then
  printf 'FAIL: an existing tag without a release was accepted.\n' >&2
  exit 1
fi

git -C "$test_root/origin.git" tag -d v1.2.3 >/dev/null
git -C "$fixture" -c user.name='Release Test' -c user.email='release-test@example.invalid' commit --allow-empty -qm 'Unvalidated'
if publish >/dev/null 2>&1; then
  printf 'FAIL: a checkout other than the validated commit was published.\n' >&2
  exit 1
fi

printf 'All Forgejo release publication tests passed.\n'
