# Blender API Stubs

How the plugin installs and maintains `fake-bpy-module` stubs so PyCharm can complete and document the `bpy` API.

## Table of Contents

- [Overview](#overview)
- [IntelliSense File Size Limit](#intellisense-file-size-limit)
- [Choosing the Stub Package](#choosing-the-stub-package)
- [Package Commands](#package-commands)
- [Install and Replacement Flow](#install-and-replacement-flow)
- [Python Version Mismatch Warning](#python-version-mismatch-warning)
- [Error Codes](#error-codes)
- [Troubleshooting](#troubleshooting)
- [Source References](#source-references)

## Overview

`fake-bpy-module-<version>` packages are PEP 561 stub-only distributions: they install `bpy-stubs/`, `mathutils-stubs/` and similar folders of `.pyi` files into the project interpreter's `site-packages`. `import bpy` still fails at runtime by design; only the IDE reads the stubs.

Stubs are installed by the project wizard (when "Install Blender API linting stubs" is enabled) and from the tool window's "Install Stubs" action. `BlenderStubInstallationService` coordinates both paths. The package-manager boundary is the internal `BlenderPythonPackageInstaller` interface, which tests replace with a fake.

## IntelliSense File Size Limit

The largest stub file, `bpy-stubs/types/__init__.pyi`, is about 4.4 MB, above the platform's default IntelliSense limit of 2500 KB. Above that limit PyCharm treats the file as plain text, so completion and Quick Documentation on `bpy.types` stop working.

`PyiStubFileSizeLimit` registers on the `com.intellij.fileEditor.fileSizeChecker` extension point and raises the limit for the `pyi` extension only, to 11000 KB. The extension point only raises limits: if the user configured a higher `idea.max.intellisense.filesize`, theirs wins. No `idea.properties` edit and no IDE restart are needed.

## Choosing the Stub Package

`BlenderStubRequirementResolver` maps the selected Blender version to a requirement through the `BlenderVersions` registry: `fake-bpy-module-<major.minor>` by default, or the row's `fakeBpy` override (Blender 5.2 uses `fake-bpy-module-latest`). A version with no registry row, or a row without a Python version, is reported as unsupported and nothing is installed or removed.

Package names are compared after PEP 503 normalization (`FakeBpyPackageNames`), because tools spell the same distribution differently: `fake-bpy-module-4.2` in package metadata, `fake-bpy-module-4-2>=20260730` in what `uv add` writes.

## Package Commands

`BlenderStubPythonEnvironmentDetector` classifies the SDK. A uv environment has a `uv =` line in `pyvenv.cfg`; it is a *uv project* when it is the project's `.venv` and the project's `pyproject.toml` declares `project.name`. uv environments do not include pip, so uv must be on `PATH` or in `~/.local/bin` or `~/.cargo/bin`; otherwise installation fails with a warning and does not fall back to pip.

| Operation | uv project | Other uv environment | pip environment |
|---|---|---|---|
| Install target | `uv add --dev --project <dir> <req>` | `uv pip install --python <interp> <req>` | `python -m pip install <req>` |
| List installed | `uv pip list --python <interp> --format freeze` | same | `python -m pip list --format freeze` |
| Remove stale declaration | `uv remove --dev --no-sync --project <dir> <req>` | not applicable | not applicable (the plugin edits `pyproject.toml`) |
| Uninstall stale | `uv pip uninstall --python <interp> <name>` | same | `python -m pip uninstall --yes <name>` |
| Repair target | `uv pip install --reinstall --no-deps --python <interp> <req>` | same | `python -m pip install --force-reinstall --no-deps <req>` |

Only `uv add` and `uv remove --no-sync` use uv's project mode. Other project-mode commands, including a plain `uv remove`, sync the environment exactly and would uninstall every package the user installed without declaring it.

When uv does not record the requirement (any non-uv-project environment), `BlenderStubDependencyFileUpdater` writes it into `[dependency-groups] dev` in `pyproject.toml` and drops any other `fake-bpy-module*` entry.

## Install and Replacement Flow

1. Resolve the requirement. Stop if the version is unsupported.
2. Warn if the interpreter's Python differs from Blender's (see below). This never blocks.
3. Install the target. On failure, stop: nothing was removed and `ProjectConfig` still records the previous requirement.
4. Record the requirement in `ProjectConfig` and, when uv did not, in `pyproject.toml`.
5. For uv projects, remove every other declared `fake-bpy-module*` requirement from `pyproject.toml` and `uv.lock`, so a later `uv sync` does not restore it.
6. List installed distributions and uninstall every `fake-bpy-module*` distribution other than the target, including ones the plugin never recorded.
7. If anything was uninstalled, reinstall the target without dependencies.

Step 7 is required because stub packages for different Blender versions install into the same folders. Uninstalling an older package deletes files the target needs, while the package manager still reports the target as installed.

A failed listing or stale uninstall is reported as a warning and leaves the target usable. A failed repair is reported as an error and returns `FAILED`, because shared stub files may be missing; installing the stubs again fixes it.

## Python Version Mismatch Warning

Before installing, the service compares the SDK's Python version (`Sdk.getVersionString()`, for example `Python 3.14.0`) with the target Blender's bundled Python from `BlenderVersions.getPythonVersion`, using major.minor only. On a mismatch it shows a warning naming both versions and continues. When either version is unknown or unparsable, no warning is shown.

`Sdk.getVersionString()` is used because the PyCharm alternatives are not public API in 2026.1: `PySdkUtil` is deprecated for removal and internal, and `PythonSdkFlavor.getFlavor(Sdk)` is internal.

## Error Codes

| Code | `ErrorTypes` entry | Meaning |
|---|---|---|
| BL-500 | `STUB_INTERPRETER_MISSING` | No module has a Python SDK with an interpreter path. |
| BL-501 | `STUB_OPERATION_FAILED` | Unexpected exception during wizard-time installation. |
| BL-502 | `STUB_VERSION_UNSUPPORTED` | The Blender version has no stub package mapping. |
| BL-503 | `STUB_UNINSTALL_FAILED` | A stale stub package or declaration could not be removed. |
| BL-504 | `STUB_METADATA_FAILED` | The requirement could not be written to `pyproject.toml`. |
| BL-505 | `STUB_INSTALL_FAILED` | The target package could not be installed. |
| BL-506 | `STUB_PYTHON_VERSION_MISMATCH` | The interpreter's Python differs from Blender's (warning only). |
| BL-507 | `STUB_LIST_FAILED` | Installed packages could not be listed, so stale stubs were not removed. |
| BL-508 | `STUB_REPAIR_FAILED` | The target could not be reinstalled after stale stubs were removed. |

## Troubleshooting

- `bpy` symbols are unresolved but the package is installed: check that `site-packages/bpy-stubs/types/__init__.pyi` exists. If files are missing, install the stubs again to run the repair step.
- "created by uv, but the uv executable was not found": install uv or add it to `PATH`, then install the stubs again.
- Completions mention APIs that Blender lacks, or the reverse: check for the Python version mismatch warning and create the virtual environment with Blender's Python version.

## Source References

- `src/main/kotlin/com/sakurasedaia/blenderdevelopment/stubs/BlenderStubInstallationService.kt`
- `src/main/kotlin/com/sakurasedaia/blenderdevelopment/stubs/BlenderPythonPackageInstaller.kt`
- `src/main/kotlin/com/sakurasedaia/blenderdevelopment/stubs/BlenderStubPythonEnvironment.kt`
- `src/main/kotlin/com/sakurasedaia/blenderdevelopment/stubs/BlenderStubDependencyFileUpdater.kt`
- `src/main/kotlin/com/sakurasedaia/blenderdevelopment/stubs/BlenderStubRequirementResolver.kt`
- `src/main/kotlin/com/sakurasedaia/blenderdevelopment/stubs/BlenderStubPythonVersionCheck.kt`
- `src/main/kotlin/com/sakurasedaia/blenderdevelopment/stubs/FakeBpyPackageNames.kt`
- `src/main/kotlin/com/sakurasedaia/blenderdevelopment/stubs/PyiStubFileSizeLimit.kt`
- `src/main/kotlin/com/sakurasedaia/blenderdevelopment/lib/BlenderVersions.kt`
- `src/main/kotlin/com/sakurasedaia/blenderdevelopment/lib/ErrorTypes.kt`
- `/intellij-community/platform/core-api/src/com/intellij/openapi/vfs/limits/FileSizeLimit.kt`
- `/intellij-community/platform/projectModel-api/src/com/intellij/openapi/projectRoots/Sdk.java`
- `/intellij-community/python/python-sdk/backend/src/com/jetbrains/python/sdk/PySdkUtil.java`
