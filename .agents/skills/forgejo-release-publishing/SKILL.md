---
name: forgejo-release-publishing
description: Prepare and publish Blender Python Development releases through the repository's manually dispatched Forgejo Actions release workflow and synchronize published artifacts to the Sakura portfolio. Use for release preparation, changelog curation, release validation, Forgejo release publishing, or portfolio release-index updates.
---

# Forgejo release publishing

## Preserve repository state

- Work from the repository root containing `.forgejo/workflows/release.yml`, `build.gradle.kts`, and `CHANGELOG.md`.
- Inspect `git status --short --branch` before editing and preserve unrelated changes.
- Treat commits, tags, pushes, workflow dispatches, and portfolio synchronization as separate authorized stages.
- Never access protected secret paths or print Actions secrets and tokens.

## Prepare a release

1. Read the literal `version` in `build.gradle.kts`. Map `X.Y.Z-SNAPSHOT` to changelog version `X.Y.Z-Snapshot` and tag `vX.Y.Z-Snapshot`.
2. Establish the previous release tag and review the complete delta through `HEAD`.
3. Curate the matching `CHANGELOG.md` section from final user-visible behavior, not commit subjects.
4. Run `bash scripts/tests/prepare-release-test.sh`, `bash scripts/tests/publish-forgejo-release-test.sh`, and other targeted tests.
5. Run `bash scripts/local-ci.sh prepare` (Docker) or `bash scripts/ci-gates.sh prepare`, which runs every gate, builds the ZIP, and writes `.release/`.
6. Verify the generated tag, asset name, release notes, and SHA-256 manifest in `.release/`.
7. Check `git diff --check` and worktree status.

## Publish through Forgejo Actions

Perform remote actions only when the user explicitly requests them.

1. Commit and push the prepared release changes to the default branch only with explicit authorization.
2. In Forgejo, open **Actions > Release** and select **Run workflow** on the default branch with `publish` unchecked. Review the uploaded `validated-release` artifact and its release notes.
3. When the dry run is approved, dispatch **Release** again with `publish` checked. The run rebuilds and re-verifies the same commit, creates the tag and Forgejo release with the ZIP and `SHA256SUMS`, verifies the uploaded assets, and then signs and publishes that ZIP to JetBrains Marketplace.
4. Rerunning a publish run is safe: an existing release is completed or verified, never replaced.
5. Report the tag, release URL, artifact name, validation performed, and any skipped checks.

## Publish to JetBrains Marketplace manually

- Use `scripts/release-marketplace.sh --check` for local validation.
- Use `scripts/release-marketplace.sh` only for recovery, when Marketplace publication is explicitly authorized and `PUBLISH_TOKEN` is already available.

## Synchronize the portfolio

After verifying the Forgejo release, update the separate portfolio repository according to its own `AGENTS.md`. Copy the exact verified ZIP, update only the authoritative release-index data, validate hashes and metadata, run that repository's checks, and keep its commit separate. Never push without explicit authorization.

## Completion boundary

- Preparation ends after changelog reconciliation, successful validation/build, and metadata/checksum reporting.
- Publication ends after the publish run succeeds and the release assets are verified.
- Portfolio synchronization ends after its data, artifact, validation, and separate commit are complete.
