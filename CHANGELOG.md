<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# Blender Development for PyCharm Changelog

## [1.0.0-beta.4] - 2026-12-12

### Added

- Added optional `blender-workspace.toml` configuration for sharing portable project settings. Project Blender Manager can
  create the file and automatically keeps it synchronized while machine-specific paths and environment values remain local.
- Added a **Blend File to Open** control to Project Blender Manager. Launch Blender configurations persist and validate the
  selected `.blend` file, pass it to Blender at startup, and reject conflicting free-form launch arguments.
- Added full code insight for large Blender API stub files. `.pyi` files up to 11,000 KB are now parsed, so completion and
  Quick Documentation work on `bpy.types` without editing `idea.properties` or restarting the IDE.
- Added Blender API stub installation for uv-created virtual environments, which do not include pip. uv projects record the
  stubs with `uv add --dev`, keeping `pyproject.toml` and `uv.lock` in sync.
- Added a warning before installing stubs when the interpreter's Python major.minor version differs from the Python bundled
  with the target Blender version. Installation continues.
- Added Blender 5.1 to the built-in version table, so it resolves to `fake-bpy-module-5.1` stubs and its bundled Python.
- Added a **Run Extension** run configuration to newly generated projects. Extension and theme projects also get **Build
  Extension** and **Validate Extension** run configurations.

### Changed

- Raised the minimum supported PyCharm version to 2026.2. PyCharm 2026.1 continues to receive 1.0.0-beta.3.
- Expanded Blender installation discovery to find nested macOS application bundles and Blender installations managed through
  Homebrew on macOS and Linux.
- Changing the target Blender version now installs the new stubs first and then removes every other `fake-bpy-module`
  package, including ones the plugin did not install, while keeping unrelated packages.

### Removed

- Removed the unused code completion libraries install path from plugin Settings. Blender API stubs are installed directly
  into the project's virtual environment.

### Fixed

- Fixed external-process cancellation so descendant processes are terminated before the parent is forcibly stopped.
- Fixed stub installation failing in virtual environments without pip, such as those created by uv.
- Fixed a failed stub replacement leaving the project without stubs. The previous package now stays until the new one is
  installed, and files shared between stub versions are restored after older packages are removed.
- Fixed stub replacement in uv projects reporting a failure when `pyproject.toml` declared the same outdated stub package
  under more than one spelling.
- Fixed the Blender tool window and settings page refusing to shrink. Action buttons now stack, version cache buttons sit on
  their own row, and long text wraps.
- Fixed the `--access-token` value of Blender extension commands being written to `idea.log`. Process diagnostics now mask
  secret values as `***`.
- Fixed Blender installation scanning hanging indefinitely when a probed command started another process that kept its output
  open. The scan now stops waiting for output two seconds after the command exits and keeps the output received so far.
- Fixed new projects failing to build or validate when the name, tagline, maintainer, tags, or other wizard text contained
  quotes, backslashes, or line breaks. The generated `blender_manifest.toml`, `pyproject.toml`, and `__init__.py` now escape
  these characters.
- Fixed the plugin description and the README of newly generated projects linking to an outdated repository. They now link
  to the Forgejo repository and issue tracker.
- Fixed new extension and theme projects created without a description failing to enable in Blender. The generated
  `blender_manifest.toml` now uses "A Blender add-on" or "A Blender theme" as the tagline when the description is blank.

### Known Issues

- Runtime actions still target the most recently registered Blender session when multiple sessions are active.
- Reload on save can reload the previous version of a file, and saving several files sends one reload per file.
- **Run Script** runs the file in the active editor rather than the file selected in the Project view, and runs the last
  saved version of that file.
- Failures to enable the add-on or extension inside Blender are not reported in the IDE.
- If the debugger fails to attach, Blender keeps waiting for it and stops responding until it is closed.
- Debug only attaches when the project's Python debugger backend is set to debugpy. With pydevd selected, the debugger
  does not attach and the IDE log reports that no runner was found for the Blender debug attach configuration.
- Blender 4.x ignores the Blender log level setting and prints "not a number", because those versions expect a numeric
  log level.
- Each add-on reload logs a rejected-message warning in the IDE log.

## [1.0.0-beta.3] - 2026-08-16

Beta 3 completes the V1 runtime-authentication gate and strengthens release readiness across managed installations, IDE
compatibility, and contributor validation. Runtime commands, setup messages, and early failure reports now share an
authenticated protocol with bounded, validated request handling.

Managed installations now honor post-install archive cleanup, and the plugin is verified against both supported PyCharm
versions.

### Added

- Added persisted ownership metadata that distinguishes user-managed Blender installations from installations managed by the
  plugin, while treating installations saved by earlier versions as user-managed.

### Fixed

- Fixed **Perform post-install cleanup?** so successful managed Blender installations remove their downloaded archives when
  enabled while preserving archives after failed installations or when cleanup is disabled.
- Fixed generated starter Python scripts so both minimal and example-code projects contain a correctly indented registration
  call.
- Fixed plugin compatibility metadata to depend on the bundled `PythonCore` plugin directly, so the plugin resolves the Python
  APIs it uses on every supported PyCharm version.

### Security

- Finalized per-launch HMAC-SHA-256 authentication for runtime commands, setup messages, and early bootstrap or dependency
  failures, with exact-body signing, bounded JSON requests, schema validation, replay and cross-session rejection, distinct
  HTTP failure responses, and authentication-key cleanup. Localhost traffic remains unencrypted; HMAC provides authenticity
  and integrity, not confidentiality.

### Known Issues

- Managed Blender archives are not yet verified against published checksums before extraction.
- Project-template values are not yet escaped specifically for TOML and Python output formats.
- Runtime actions still target the most recently registered Blender session when multiple sessions are active.
- Several visible cache, stub-path, and logging-path settings are persisted but not yet applied at runtime.
- Replacing an installed Blender API stub package is not transactional if installation of the new package fails.

## [1.0.0-beta.2] - 2026-08-10

This beta expands Blender's Run and Debug integration with dedicated command and extension-build configurations, while
improving compatibility with PyCharm 2026.1 and making managed Blender installations more reliable. Plugin settings now
present Blender discovery and version management as one workflow, with immediate installation-state updates and built-in
system diagnostics.

### Added

- Added a dedicated **Run Blender Command** configuration with an editable command selector, guided completion for built-in
  extension commands and options, validation, and support for installation-defined commands.
- Added a dedicated **Build or Validate Extension** configuration with operation-specific source and output path controls.
  Paths can be project-relative or absolute, with portable project-relative defaults.
- The Install Path now renders on the Settings Interface for the selected Blender version

### Changed

- Consolidated Blender discovery and version management into a single **Blender Versions** settings section.
- Reorganized the Visual Flow of the Blender settings.
- Moved managed-installation actions beside the version table as accessible icon-only buttons.
- Updated Blender API stub package installation and removal to invoke `pip` through the selected Python interpreter.
- Updated debugger attachment and the tool window to stay compatible with PyCharm 2026.1.
- Improved the Pyproject.toml file template to be more accurate to Blender's style guide.
- Changed macOS DMG extraction by mounting images through `diskutil`, copying only `Blender.app`, parsing the attached disk
  identifier, and ejecting the image during cleanup.
  - macOS 27 Golden Gate deprecates the `hdiutil` cli tool, as such, the extraction pipeline now uses its newer alternative, `diskutil`.

### Fixed

- Fixed managed installations so successful install and removal operations update the selected version row immediately.
- Fixed installation scans so the overall scan and each Blender version probe have bounded runtimes, active probes stop on
  cancellation, and interrupted scans preserve the previous detected-installation cache.
- Fixed archive extraction collisions by using an isolated temporary directory for each managed Blender installation.


### Known Issues

- Managed Blender installations do not yet support in-place version updates.
- Blender API stub integration and Python-version update workflows remain incomplete.
- Run and Debug integration still requires stabilization before the full 1.0 release.
- Managed Blender archives are not verified against published checksums before extraction.
- Live Blender integration and platform-specific archive extraction are not fully covered by automated tests.

## [1.0.0-beta.1] - 2026-08-07

The 1.0.0-beta.1 release begins the final stabilization phase toward 1.0. The core feature set is largely complete, while
the remaining work focuses on Python-version updates, Blender API stub integration, Run and Debug behavior, release
hardening, and code-quality review.

### Known Issues

- Managed Blender installations do not yet support in-place version updates.
- Blender API stub integration and Python-version update workflows remain incomplete.
- Run and Debug integration still requires stabilization before the full 1.0 release.

## [0.10.0-Snapshot] - 2026-07-23

The 0.10.0 snapshot does not add many new features. With the plugin's core feature set largely established in 0.9.0, this
release instead focuses on refining the underlying configuration systems, improving state consistency, and polishing the
overall user experience.

The Project Blender Manager now stays in step with saved configuration, and persisted Blender installations are available
when a project starts. Blender installation discovery and caching were strengthened so detected names, versions, and paths survive IDE restarts, while
relative executable paths are resolved consistently against the project directory.

The Project Blender Manager was also reorganized to make its most important controls easier to find and understand. Blender
installation selection is more compact, related launch controls are grouped under `Run and Debug`, and redundant target
version and repository controls were removed. Alongside these structural changes, 0.10.0 fixes recursive table-editor updates
and other state synchronization problems that could previously cause stack overflows or leave the UI out of step with saved
configuration.

### Changed

- Compacted the Blender installation selector into a full-width combo box with a right-aligned, icon-only refresh action.
- Consolidated the add-on name, source folder, and launch controls under `Run and Debug`.

### Fixed

- Fixed stack overflows when editing environment variables or browsing for a script directory.
- Fixed discovered Blender installation caching so names, versions, and paths persist across IDE restarts.
- Fixed managed Blender installation and download paths so Settings changes take effect without restarting the IDE.
- Fixed Project Blender Manager startup so persisted Blender installations populate without requiring another scan.
- Fixed relative project Blender executable paths so they resolve against the project directory before being stored.

### Removed

- Removed the editable extension repository field from Project Blender Manager. The persisted repository name remains
  available for internal runtime use.
- Removed the redundant Target Blender Version selector, API stub update action, and persisted target-version setting from
  Project Blender Manager.

### Known Issues

- This remains a pre-release and is not production-hardened.
- Managed Blender installations do not yet support in-place version updates.
- Managed Blender downloads do not yet enforce automatic cleanup or cache-size limits.
- Managed Blender archives are not verified against published checksums before extraction.
- Managed Blender extraction uses a shared staging directory and is not isolated against concurrent or stale extractions.
- Live Blender integration and platform-specific archive extraction are not covered by the automated JVM and Python test
  suites.

## [0.9.0-Snapshot] - 2026-07-22

This pre-release adds online Blender release discovery and managed Blender installations, allowing compatible Blender
versions to be refreshed, installed, and removed directly from the plugin settings.

### Added

- Added online Blender release discovery with a persistent application-level cache and configurable minimum release.
- Added scheduled background refreshes, including an immediate refresh when no valid cache exists at startup.
- Added Settings controls to refresh and clear the version cache, with notification feedback and plugin logging.
- Added managed download, extraction, installation, and removal for host-compatible Blender distributions.
- Added compatibility-table rows for discovered minor releases while preserving declared Python metadata for built-in rows.

### Changed

- Updated Blender version management to retain the newest discovered patch per minor release, fall back to the built-in
  compatibility table while offline, and update the installation status without reopening Settings.
- Updated the plugin description to reflect the current PyCharm project, run, debug, and Blender integration workflows.

### Fixed

- Fixed Blender download URL generation and validation for the current host operating system and architecture.
- Fixed the plugin settings page so its content scrolls vertically when the available height is limited.

### Known Issues

- This remains a pre-release and is not production-hardened.
- Managed Blender installations do not yet support in-place version updates.
- Live Blender integration and platform-specific archive extraction are not covered by the automated JVM and Python test suites.

## [0.8.1-Snapshot] - 2026-07-22

This patch release makes repository-synced Blender extension launches reliably switch from stale source or symlink module
names to the extension ID declared in `blender_manifest.toml`.

### Fixed

- Fixed Run and Debug repository-sync launches by disabling stale extension module names before enabling the manifest ID.

### Known Issues

- This remains a pre-release and is not production-hardened.
- Live Blender integration is not covered by the automated JVM and Python test suites.

## [0.8.0-Snapshot] - 2026-07-20

This pre-release builds on `v0.7.0-Snapshot` with more reliable extension reloads based on `blender_manifest.toml` and
expanded runtime diagnostics.

### Added

- Added Blender-side logging for runtime communication and repository sync.
- Added runtime workflow and troubleshooting documentation.

### Changed

- Expanded runtime command diagnostics around requests, responses, reloads, script execution, and Blender shutdown.

### Fixed

- Fixed extension reloads so the manifest extension ID is used instead of the source directory name.
- Fixed runtime repository-sync launch behavior.
- Fixed plugin packaging so transitive Kotlin standard-library jars cannot shadow the IntelliJ Platform runtime.

### Known Issues

- This remains a pre-release and is not production-hardened.
- Live Blender integration is not covered by the automated JVM and Python test suites.

## [0.7.0-Snapshot] - 2026-07-19

This pre-release is a substantial PyCharm-focused rewrite of the plugin, compared against `v0.6.0-Snapshot`.

### Added

- Added a PyCharm-native Blender project wizard with native Python environment selection, optional uv support,
  source-root setup, and generated add-on or extension scaffolding.
- Added generation of `pyproject.toml`, `blender_manifest.toml`, GPL licensing, project README content, and
  optional example add-on code.
- Added the Project Blender Manager tool window for Blender paths, target versions, source folders, module names,
  command-line arguments, log levels, reload-on-save, just-my-code, extension repositories, script directories,
  and project environment variables.
- Added application-level environment variables, installation scan configuration, and plugin log settings.
- Added Windows, macOS, Linux, and custom-root Blender installation discovery with version probing and cached
  selection state.
- Added Blender Run and Debug configurations, generated bootstrap scripts, bundled runtime extraction, debugger
  attachment, process-lifecycle cleanup, and stale-script cleanup.
- Added runtime actions for running a Python script, reloading configured add-ons, and stopping Blender.
- Added Debug reload-on-save support and project/add-on path mapping.
- Added version-matched `fake-bpy-module` dependency resolution and project dependency updates for Blender 4.2,
  4.5, and 5.2 targets.
- Added project documentation and Blender runtime attribution notices.

### Changed

- Retargeted the plugin to PyCharm 2026.1 or newer, Java 21, and Kotlin/JVM 21.
- Replaced the legacy project wizard and interpreter automation with PyCharm platform APIs and native Python
  environment controls.
- Refreshed icons for light and dark themes.
- Updated the selectable Blender/Python registry and added an explicit latest-stub mapping for Blender 5.2.

### Fixed

- Fixed Blender stub requirement overrides and project dependency-file updates.
- Fixed runtime bootstrap cleanup, session expiration, termination propagation, and missing-dependency reporting.
- Fixed project wizard layout, Python module-name validation, source-root assignment, and generated project
  metadata handling.
- Fixed notification title resolution.
- Fixed generated main-script indentation so the default example project is syntactically structured correctly.

### Removed

- Removed the legacy automated Blender download, installation, update, and sandbox workflows; installation
  management is discovery-only in this snapshot.
- Removed the legacy automated Python/uv setup path in favor of native PyCharm environment selection.
- Removed the old telemetry, status widget, localized bundle set, live templates, and superseded project/run
  configuration implementations.

### Known Issues

- This remains a pre-release and is not production-hardened.
- Local runtime HTTP command channels are loopback-only but are not yet authenticated.
- Some discovered Windows and custom installation records may contain a directory rather than the final executable.
- The default runtime dependency bootstrap does not yet enforce installed versions or wheel hashes.
- Normal Run does not establish the full runtime command/debug handshake used by Debug.
- Live Blender integration is not covered by the JVM test suite.

## [0.6.0] - 4-26-2026
### Added
- **uv-Powered Python Integration**: Implemented a mandatory `uv` integration for ultra-fast virtual environment management and linter installation.
  - Added automated `uv` installation for the user and support for specific Python versions per Blender release.
  - Deep integration with PyCharm's native `uv` metadata.
  - Enhanced `uv` venv creation with the `--seed` flag to ensure `pip`, `setuptools`, and `wheel` are always present, resolving packaging tool failures.
- **Project Traits Management**: Added new capabilities to the Blender tool window to generate essential project files for existing projects.
  - Supports generation of Junie Agent Guidelines, default Run Configurations, `.gitignore` templates, and GPL V3 LICENSE files.
- **Background Task Management**: Centralized all long-running operations (linter setup, downloads, reloads) into a new `BlenderTaskManager` to ensure a smooth, non-blocking IDE experience.
- **Execution Validation**: Implemented proactive detection of filesystem execution restrictions (e.g., `noexec` on Linux). The plugin now identifies restricted partitions and provides actionable troubleshooting guides.
- **User Permission Prompt**: Added explicit confirmation dialogs before the plugin performs invasive operations like Python SDK management or environment recreation.
  - Improved Python version tracking to use full semantic versions (e.g., 3.11.7) for better compatibility with specific Blender releases.
- **Enhanced Blender Discovery**: Improved `BlenderScanner` and `PathUtils` for more reliable detection of system-wide installations across all platforms.
- **Robust Downloader**: Overhauled `BlenderDownloader` and `ArchiveUtil` to improve extraction reliability and properly handle Unix execution permissions.
- **Internationalization (i18n)**: Standardized UI terminology, using "Module" consistently for Blender components, and made
  confirmation dialog buttons consistent across all 11 supported languages.
- **Version Updates**: Updated supported Blender and Python version metadata to include the latest releases.

### Changed
- **UI Modernization**: Updated the Virtual Environment recreation prompt to display the project name instead of the absolute file path for a cleaner, more user-friendly interface.
  - Refactored the Tool Window, Settings, and Run Configuration editors using modern Kotlin DSL components for a cleaner, more responsive interface.
- **Process Management**: Refactored Blender process launching to use `KillableProcessHandler`, improving responsiveness and termination handling.
- **Run Configuration Flow**: Improved path resolution and validation to ensure managed versions are correctly handled before launch.
- **Enhanced Build & Validate**: Added dedicated inputs for source and output directories in Build and Validate run configurations, allowing for more flexible extension packaging.
- **Reactive Error Handling**: Refactored permission checks to be reactive, triggering detailed diagnostics only when a "Permission denied" error occurs.
- **Sandbox Management**: Relocated the Sandbox directory from `.venv/blender_sandbox` to `.blender_sandbox` at the project root level.
  - This preserves sandbox data when switching Python virtual environments or recreating the `.venv`.
  - The folder is now automatically marked as "excluded" in the IDE to prevent indexing and tracking.

### Fixed
- **Filesystem Safety & Protection**: Implemented robust protections to prevent accidental deletion of source files or system directories.
  - Added strict `isVenv` validation that excludes system paths and requires the presence of `pyvenv.cfg`.
  - Introduced `isSafeToDelete` checks for all recursive deletion operations, ensuring they are contained within project boundaries or managed download directories.
  - Added explicit blacklisting for critical system paths and common user folders (Documents, Desktop, etc.).
- **Thread Safety & EDT Compliance**: Fixed an issue where "Access is allowed from Event Dispatch Thread (EDT) only" would occur during Python SDK initialization and linter setup by ensuring all model-modifying calls (like `PythonSdkUpdater.update`, SDK creation, and virtual environment management) are correctly synchronized on the EDT.
- **Archive & Download Reliability**: Implemented robust extraction using temporary directories, atomic moves, file size verification, and improved top-level directory stripping to prevent corrupted installations.
- **Thread Safety & Synchronization**: Resolved race conditions and `ConcurrentModificationException` in shared caches. Added synchronization locks in `BlenderService` to ensure atomic process initialization.
- **Communication Server Leak**: Implemented a robust cleanup mechanism in `BlenderCommunicationService` to prevent resource leaks and ensure only one active client connection.
- **Linter & Setup Stability**: Ensured valid version string usage during linter setup and improved New Project Wizard validation for sandbox settings.
- **Command & Reload Safety**: Implemented proper shell-style quoting for project paths with spaces and robust JSON serialization for extension reload commands.
- **Cancellation Responsiveness**: Improved responsiveness by adding `checkCanceled()` calls throughout long-running processes, allowing users to abort operations.
- **Linux Execution (Error 13)**: Resolved issues where Blender failed to launch on Linux partitions with restrictive mount flags by providing clear diagnostic feedback.
- **Sandbox Extension Path**: Fixed a path mismatch in sandbox mode by correctly aligning the linker path with `BLENDER_USER_SCRIPTS`.
- **Process Execution**: Replaced inefficient busy-wait loops with a listener-based approach and improved resource cleanup.

## [0.5.0] - 2026-03-29
### Added
- **Virtual Environment Guardrail**: Introduced a project-wide guardrail that automatically ensures all Python-related operations (linter setup, etc.) run within a dedicated virtual environment (`.venv`) at the project root. It creates one using the latest available system Python if it doesn't exist.
- **Linter Setup Improvements**:
  - Enhanced the "Setup Linter" process to explicitly use the virtual environment's `pip`. It now runs `ensurepip` to guarantee `pip` availability before installation.
  - Simplified the linter setup by ensuring only the Blender Major.Minor version is passed to the Linter from the UI, adding logic to automatically use the "Latest" option if the latest version of Blender is specified.

### Changed
- **Refactored UI**: Moved the Tables for managing and seeing Blender Versions to the User Preferences, and focused the Tool Window to only contain Sandbox Settings, Version Selection, and Linter Setup.
- **Refocused UI**: Simplified the Tool Window and Settings UI by removing the dedicated Python installations table and consolidating interpreter setup into a direct linter installation flow.
- **Internationalization (i18n)**: Migrated all hardcoded strings in `logger.log` and notifications to the Language Bundle. Synchronized all supported languages (`de`, `es`, `fr`, `it`, `ja`, `ko`, `nl`, `pl`, `pt`, `ru`, `zh`) with the updated English keys.
- **SDK Metadata Management**: Improved SDK creation to reliably identify virtual environments and correctly set the home path and version metadata.

### Fixed
- **EDT Conflict**: Fixed an issue where the plugin would attempt to run both the Telemetry and Debug Instance of Blender at the same time, causing a thread conflict.

### Removed
- **Automated Python Installation**: Removed the plugin's capability to download, install, and manage system-level Python interpreters.

## [0.4.0] - 2026-03-15
### Added
- **Integrated Linter Setup**: The "Setup Python Interpreter" action now automatically triggers the installation and configuration of the `fake-bpy-module` linter for the selected Blender version.
- **Linter Progress Indicators**: Real-time progress for linter file installations is now visible in the Tool Window's progress panels, providing clear feedback during the `pip` installation process.
- **Managed/System Blender Actions**: Refactored the tool window to use dedicated button panels below both the Managed and System tables for easier management.
- **Setup Linter**: Connected the "Setup Linter" buttons in the Tool Window to the automatic linter installation and configuration logic, allowing users to manually trigger `fake-bpy-module` installation for any Blender version.
- **Python Interpreter Setup**: Added functionality to automatically configure the project's Python interpreter to use the one bundled with a selected Blender installation.
- **Linting Support**: Automatically installs `fake-bpy-module` via `pip` when a Blender version is downloaded.
- **Interpreter Path Configuration**: Programmatically configures the Python SDK's classpath to include the standard library, Blender modules, and the installed `fake-bpy-module` linting files.

### Changed
- **Blender Downloader**: Simplified the Blender extraction process and flattened the directory structure to reduce nesting, now using a dedicated `app` subfolder (e.g., `system/blender_downloads/app/<version>`). Improved version management by ensuring version directories are created only during extraction and added macOS-specific app renaming (e.g., `Blender 4.2.app`) for better identification.
- **Table Layout**: Separated Managed and System Blender installation tables into individual classes and adjusted column widths for better readability.
- **Run Configuration**: Removed the "Custom" Blender path selection from Run Configurations to focus on using managed and detected system installations.

### Fixed
- **SDK Management**: Resolved a `SymbolicIdAlreadyExistsException` and potential infinite loops when programmatically configuring Python interpreters and linting paths.
- **UI Improvements**: Moved the Blender installation path to a dedicated read-only field in the System table for easier access and added an "Interpreter" column to the tables.
- **Python Interpreter Setup**: Fixed a `Write access is allowed inside write-action only` error and an `Unknown Sdk type` error when configuring the Blender Python interpreter.
- **Fixed Softlock in NPW**: Addressed a softlock issue in the New Project Wizard.

## [0.3.0] - 2026-03-08
### Added
- **Blender Status Bar Widget**: New indicator in the IDE status bar showing connection status to Blender.
- **Support for Multiple Source Folders**: Projects can now designate and manage multiple folders as Blender source directories.
- **Automatic Python Interpreter Setup**: Streamlined environment configuration for new projects.
- **Offline Telemetry**: Added local-only telemetry for debugging and error reporting.
- **Internationalization**: Full i18n support for 11 languages (Spanish, German, French, Italian, Japanese, Korean, Dutch, Polish, Portuguese, Russian, and Chinese).
- **Sandbox Management**: New tool window for clearing and managing Blender sandboxed environments.
- **Bidirectional Heartbeat**: Implemented a more robust TCP client with bidirectional heartbeat and automatic retry logic for connection stability.

### Changed
- **Improved Blender Downloader**: Refined extraction logic and updated the selectable version list to focus on LTS releases.
- **Documentation Migration**: Moved comprehensive guides to a new Sphinx-based documentation site.
- **License Change**: Updated project license to officially use GNU GPL v3.
- **Configuration Discovery**: Switched to dynamic detection and copying of Blender configuration subdirectories (system vs. user) to handle different OS layouts.

### Fixed
- **macOS Compatibility**: Prevented installation of Blender 5.0+ on Intel-based Macs and integrated `tryWhich` for better executable detection.
- **Manifest Validation**: Switched extension Manifest IDs to `snake_case` to comply with Blender requirements.
- **Run Configuration Stability**: Fixed absolute path handling for sandboxed installations and corrected CLI argument syntax for preset configurations.
- **UI Stability**: Resolved crashes in the version management tool window and improved New Project Wizard validation.
- **Logging**: Added log rotation for better disk usage management and expanded debug output for connection handshakes.

## [0.2.0] - 2026-03-01
### Added
- **Blender Status Indicator**: Added a real-time status bar widget to monitor Blender connection states (Connected, Disconnected, Not Running).
- **Internationalization**: Comprehensive i18n support for all user-facing UI, logs, and console outputs across 11 languages (Spanish, German, French, Italian, Japanese, Korean, Dutch, Polish, Portuguese, Russian, and Chinese).
- **Blender Development Project**: New specialized project type for Blender extension development.
- **Improved Scanner**: Enhanced macOS and Linux Blender detection using the `which` command, and improved custom path labeling.
- **Custom Versions**: Support for manual specification of Blender executable paths and versioning.
- **Source Management**: Option to mark project folders as Blender source directories for better organization.
- **Cross-Platform Compatibility**: Refined path handling for Windows, macOS, and Linux.
- **Documentation**: Moved comprehensive and localized guides to the [external documentation site](https://wiki.sakura-sedaia.com/docs/blender-development-pycharm/index.html).
- **Sandbox Control**: New setting to toggle sandboxing for Blender instances within the New Project Wizard.

### Changed
- **Branding**: Renamed the plugin to **Blender Development** and updated all icons to comply with JetBrains Icon guidelines. Added standardized scaling and positioning for Blender logo icons.
- **Improved**: Added folder icons for directories marked as Blender source folders in the project view.
- **Environment Setup**: Automated the detection and replication of system Blender configuration subdirectories to ensure a consistent sandboxed environment.
- **Diagnostics**: Improved logging with per-day rotation, more detailed configuration, and specific error reporting for extraction/mounting failures.
- **Run Configurations**: Updated templates for testing, building, and validation with a dynamic UI.
  - Removed redundant `--app-template pycharm` arguments when executing `build` and `validate` commands.
  - Enhanced logic for detecting extension-specific commands.
- **Licensing**: Transitioned to GNU GPL v3 and moved license text to a standalone template.

### Fixed
- **Management UI**: Reworked the Blender version and sandbox management tool window for better stability.
- **Manifest Formatting**: Switched Manifest IDs from kebab-case to snake_case to comply with Blender's validation requirements.
- **CLI Arguments**: Corrected the extension command syntax in run configurations, fixing a pluralization error.
- **Stability**: Fixed crashes in the version management tool window and resolved validation issues in the New Project Wizard.
- **Path Resolution**: Fixed the `FATAL_ERROR: Missing local "src"` by utilizing absolute paths for the `--source-dir` argument.
- **Process Management**: Configured the `GeneralCommandLine` working directory to ensure correct resolution of relative paths.
- **Extension Logic**: Fixed a bug where `--app-template` was incorrectly applied to CLI-based extension operations.

## [0.1.0] - 2026-02-20
- Initial release of Blender Development for PyCharm in alpha
