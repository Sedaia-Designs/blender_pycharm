#!/usr/bin/env bash

# Creates, completes, or verifies the Forgejo release for the build described by .release/release.env.
# Rerunning is safe: an existing release is accepted only when its tag and assets match the validated build.

publish_release_error() {
  printf 'Error: %s\n' "$*" >&2
  return 1
}

forgejo_api_url() {
  printf '%s\n' "${FORGEJO_API_URL:-${GITHUB_SERVER_URL%/}/api/v1}"
}

# Sends one API request for the current repository, writes the body to $2, and prints the HTTP status.
forgejo_request() {
  local method="$1"
  local output="$2"
  local path="$3"
  shift 3
  curl -sS -X "$method" -o "$output" -w '%{http_code}' \
    -H "@$publish_release_auth_header" -H 'Accept: application/json' \
    "$@" "$(forgejo_api_url)/repos/$GITHUB_REPOSITORY$path"
}

release_asset_url() {
  local release_json="$1"
  local asset_name="$2"
  jq -r --arg name "$asset_name" 'first(.assets[]? | select(.name == $name) | .browser_download_url) // empty' "$release_json"
}

release_payload() {
  local tag_name="$1"
  local source_sha="$2"
  local notes_file="$3"
  jq -n --arg tag "$tag_name" --arg sha "$source_sha" --rawfile body "$notes_file" \
    '{tag_name: $tag, target_commitish: $sha, name: ("Blender Python Development " + $tag), body: $body, draft: false, prerelease: false}'
}

require_tag_at() {
  local tag_name="$1"
  local source_sha="$2"
  git fetch -q --no-tags origin "refs/tags/$tag_name"
  [ "$(git rev-parse 'FETCH_HEAD^{commit}')" = "$source_sha" ] || publish_release_error "Release tag $tag_name points to another commit."
}

main() {
  set -euo pipefail

  local metadata=.release/release.env
  local tag_name asset_name source_sha release_id status file name url remote_status
  : "${FORGEJO_TOKEN:?FORGEJO_TOKEN is required}"
  : "${GITHUB_REPOSITORY:?GITHUB_REPOSITORY is required}"
  [ -n "${FORGEJO_API_URL:-}${GITHUB_SERVER_URL:-}" ] || publish_release_error 'GITHUB_SERVER_URL or FORGEJO_API_URL is required.'
  command -v jq >/dev/null || publish_release_error 'jq is required.'

  tag_name="$(sed -n 's/^TAG_NAME=//p' "$metadata")"
  asset_name="$(sed -n 's/^ASSET_NAME=//p' "$metadata")"
  source_sha="$(sed -n 's/^SOURCE_SHA=//p' "$metadata")"
  test -n "$tag_name"
  test -n "$asset_name"
  test -n "$source_sha"
  test "$(git rev-parse HEAD)" = "$source_sha" || publish_release_error 'The checkout is not the validated source commit.'
  shasum -a 256 -c .release/SHA256SUMS >/dev/null

  publish_release_work="$(mktemp -d "${TMPDIR:-/tmp}/blender-forgejo-release.XXXXXX")"
  trap 'rm -rf -- "$publish_release_work"' EXIT
  publish_release_auth_header="$publish_release_work/auth-header"
  (umask 077 && printf 'Authorization: token %s\n' "$FORGEJO_TOKEN" > "$publish_release_auth_header")

  status="$(forgejo_request GET "$publish_release_work/release.json" "/releases/tags/$tag_name")"
  case "$status" in
    200)
      require_tag_at "$tag_name" "$source_sha"
      ;;
    404)
      if git ls-remote --exit-code --tags origin "refs/tags/$tag_name" >/dev/null; then
        publish_release_error "Tag exists without a matching release: $tag_name"
      else
        remote_status=$?
        [ "$remote_status" = 2 ] || publish_release_error 'Could not check the remote release tag.'
      fi
      release_payload "$tag_name" "$source_sha" .release/release-notes.md > "$publish_release_work/payload.json"
      status="$(forgejo_request POST "$publish_release_work/release.json" /releases \
        -H 'Content-Type: application/json' --data-binary "@$publish_release_work/payload.json")"
      [ "$status" = 201 ] || publish_release_error "Release creation failed with HTTP $status."
      require_tag_at "$tag_name" "$source_sha"
      ;;
    *)
      publish_release_error "Release lookup failed with HTTP $status."
      ;;
  esac
  release_id="$(jq -r .id "$publish_release_work/release.json")"

  for file in "build/distributions/$asset_name" .release/SHA256SUMS; do
    name="$(basename "$file")"
    if [ -z "$(release_asset_url "$publish_release_work/release.json" "$name")" ]; then
      status="$(forgejo_request POST "$publish_release_work/asset.json" "/releases/$release_id/assets?name=$name" \
        -F "attachment=@$file")"
      [ "$status" = 201 ] || publish_release_error "Uploading $name failed with HTTP $status."
    fi
  done

  status="$(forgejo_request GET "$publish_release_work/release.json" "/releases/$release_id")"
  [ "$status" = 200 ] || publish_release_error "Release refresh failed with HTTP $status."
  mkdir "$publish_release_work/published"
  for name in "$asset_name" SHA256SUMS; do
    url="$(release_asset_url "$publish_release_work/release.json" "$name")"
    [ -n "$url" ] || publish_release_error "Release asset is missing: $name"
    curl -fsSL -H "@$publish_release_auth_header" -o "$publish_release_work/published/$name" "$url"
  done
  cmp -s .release/SHA256SUMS "$publish_release_work/published/SHA256SUMS" || publish_release_error 'Published SHA256SUMS differs from the validated build.'
  [ "$(awk '{print $1}' .release/SHA256SUMS)" = "$(shasum -a 256 "$publish_release_work/published/$asset_name" | awk '{print $1}')" ] ||
    publish_release_error 'Published plugin ZIP differs from the validated build.'
  printf 'Forgejo release %s matches the validated artifact.\n' "$tag_name"
}

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
  main "$@"
fi
