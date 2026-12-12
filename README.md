# Blender Development for PyCharm

[![Kotlin](https://img.shields.io/badge/Kotlin-JVM%2021-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![License](https://img.shields.io/badge/License-GPL--3.0--or--later-blue.svg)](LICENSE)
[![Status](https://img.shields.io/badge/status-1.0.0--beta.2-orange)](CHANGELOG.md)

Blender Development is a beta PyCharm plugin for creating, configuring, running, debugging, building, and validating Blender
add-ons and extensions. It provides project templates, Blender installation discovery and management, project-scoped launch
settings, version-matched API stubs, and dedicated Blender run/debug configurations.

The plugin currently targets PyCharm 2026.2 or newer and Blender 4.2 or newer.

## Key capabilities

- Create add-on and extension projects through PyCharm's native Python environment workflow.
- Discover existing Blender installations or install and remove host-compatible versions from plugin Settings.
- Manage Blender discovery, compatible versions, installation locations, and system diagnostics from the unified
  **Blender Versions** settings section.
- Configure the active Blender installation, source folder, add-on symlink name, launch arguments, environment variables,
  and debugger preferences from **Project Blender Manager**.
- Install version-matched Blender API stubs during project creation or from the tool window, using uv for uv-managed
  environments and pip otherwise. Large `.pyi` stub files keep full code insight without changing IDE settings.
- Run or debug Blender with reload-on-save, script execution, add-on reload, and stop commands.
- Run Blender extension commands with guided completion for built-in commands and options.
- Build or validate an extension using project-relative or absolute source and output paths.

## Current status

The current development version is **1.0.0-beta.3**. The core project, installation-management, and run/debug workflows are
implemented, and development is focused on stabilization and release hardening before 1.0. Recent beta work added dedicated
run configurations for Blender commands and extension build/validation, improved PyCharm 2026.1 compatibility, and made
managed installation state and scanning more reliable.

The beta is not yet production-hardened. Current limitations include:

- Managed Blender installations cannot yet be updated in place.
- Python-version update workflows are not complete. The plugin warns when the interpreter's Python differs from the target
  Blender's, but does not recreate the virtual environment.
- Run and Debug integration still requires stabilization.
- Managed Blender archives are not verified against published checksums.
- Live Blender integration and platform-specific archive extraction are not fully covered by automated tests.

See [CHANGELOG.md](CHANGELOG.md) for the complete release history and current beta changes.

## Documentation

The [Blender Development documentation](https://docs.blender-development.sakura-sedaia.tech/) is the canonical source for:

- [Installing the plugin](https://docs.blender-development.sakura-sedaia.tech/getting-started/)
- [Creating a Blender project](https://docs.blender-development.sakura-sedaia.tech/guides/create-project/)
- [Running and debugging in Blender](https://docs.blender-development.sakura-sedaia.tech/guides/run-and-debug/)
- [Configuration](https://docs.blender-development.sakura-sedaia.tech/reference/configuration/)
- [Troubleshooting](https://docs.blender-development.sakura-sedaia.tech/guides/troubleshooting/)
- [Contributing and building from source](https://docs.blender-development.sakura-sedaia.tech/development/contributing/)

Release changes are recorded in the [changelog](CHANGELOG.md). Bugs and feature requests are tracked in the [Forgejo issue tracker](https://git.sedaia-designs.org/Sedaia-Designs/blender_pycharm/issues). External contributions are not accepted at this time, and accounts on the Forgejo instance are created by its administrators only. Copies on GitHub are mirrors; pull requests opened there will not be merged.

## Local CI validation

The required validation gates and release preparation can run in a Docker container using the same gate runner as Forgejo Actions. Docker Desktop with Docker Compose is required.

```shell
bash scripts/local-ci.sh validate
bash scripts/local-ci.sh prepare
```

`validate` runs the lockfile, Python, Ruff, Spotless, JVM, release-script, project configuration, and Plugin Verifier gates. `prepare` additionally builds and checks the ZIP and writes its checksum manifest. The harness never publishes, reads signing credentials, or includes `.env/` or `.venv/` in its Docker build context. Set `LOCAL_CI_PLATFORM` only when intentionally testing a different container architecture.

Forgejo Actions runs the same gates on pushes and pull requests to `main`. To release, dispatch the **Release** workflow on the default branch. With `publish` unchecked, it runs every gate, builds and verifies the ZIP, and stores the ZIP, release notes, metadata, and SHA-256 manifest as a run artifact for 30 days for review. With `publish` checked, the same run then creates the tag and Forgejo release, verifies the uploaded assets against the checksum manifest, and signs and publishes the verified ZIP to JetBrains Marketplace. Forgejo has no reviewer-gated environments, so dispatching with `publish` checked is the approval step. Provide `PUBLISH_TOKEN`, `PRIVATE_KEY`, and `CERTIFICATE_CHAIN` as repository Actions secrets.

## License

Blender Development is licensed under the [GNU General Public License v3.0 or later](LICENSE).

The bundled Blender runtime is substantially derived from Jacques Lucke's [Blender Development extension for Visual Studio Code](https://github.com/JacquesLucke/blender_vscode) and adapted for this plugin. See [NOTICE](NOTICE) for attribution and license details.

Blender is a trademark of the Blender Foundation. This project is not affiliated with or endorsed by the Blender Foundation.
