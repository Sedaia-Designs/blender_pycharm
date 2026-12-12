/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

import com.intellij.openapi.application.edtWriteAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.module.Module
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.projectRoots.Sdk
import com.jetbrains.python.sdk.PythonSdkUtil
import com.sakurasedaia.blenderdevelopment.lib.BlenderVersions
import com.sakurasedaia.blenderdevelopment.lib.ErrorTypes
import com.sakurasedaia.blenderdevelopment.logging.NotificationModal
import com.sakurasedaia.blenderdevelopment.logging.PluginLogger
import com.sakurasedaia.blenderdevelopment.state.ProjectConfig
import com.sakurasedaia.blenderdevelopment.ui.MessageBundle
import kotlinx.coroutines.CancellationException

/** Summarizes the outcome of a Blender linting-stub installation request. */
enum class BlenderStubOperationStatus {
    INSTALLED,
    UPDATED,
    UNSUPPORTED,
    FAILED,
}

/** Coordinates safe version-specific stub installation for a project Python SDK. */
@Service(Service.Level.PROJECT)
class BlenderStubInstallationService(private val project: Project) {
    private var packageInstaller: BlenderPythonPackageInstaller = PlatformBlenderPythonPackageInstaller()

    /**
     * Installs or replaces stubs using the first project module with a configured Python SDK.
     *
     * @param blenderVersion selected Blender version.
     * @return operation status for UI feedback.
     */
    suspend fun installForProject(blenderVersion: String): BlenderStubOperationStatus {
        val moduleAndSdk =
            ModuleManager.getInstance(project).modules.firstNotNullOfOrNull { module ->
                PythonSdkUtil.findPythonSdk(module)?.let { sdk -> module to sdk }
            }
        if (moduleAndSdk == null) {
            val message = MessageBundle.message("notification.blender.stubs.interpreter.missing")
            PluginLogger.getInstance(project).warn(ErrorTypes.STUB_INTERPRETER_MISSING.toString())
            NotificationModal.getInstance(project).sendWarning(message)
            return BlenderStubOperationStatus.FAILED
        }
        return replaceForChangedVersion(moduleAndSdk.first, moduleAndSdk.second, blenderVersion)
    }

    /**
     * Installs stubs for a generated project without making scaffolding depend on network success.
     *
     * @param module generated Python module.
     * @param sdk Python SDK assigned by PyCharm.
     * @param blenderVersion selected Blender version.
     * @return operation status for diagnostics and tests.
     */
    suspend fun installForGeneratedProject(
        module: Module,
        sdk: Sdk,
        blenderVersion: String,
    ): BlenderStubOperationStatus =
        try {
            installOrReplace(module, sdk, blenderVersion, replaceExisting = false)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            val message =
                MessageBundle.message(
                    "notification.blender.stubs.unexpected.failure",
                    exception.message ?: exception.javaClass.simpleName,
                )
            PluginLogger.getInstance(project)
                .warn(
                    ErrorTypes.STUB_OPERATION_FAILED.format(exception.message ?: exception.javaClass.simpleName),
                    exception,
                )
            NotificationModal.getInstance(project).sendError(message)
            BlenderStubOperationStatus.FAILED
        }

    /**
     * Replaces the installed stub package after the target Blender version changes.
     *
     * The target is resolved and installed before anything is removed, so an unsupported version or a failed install keeps the working
     * package.
     *
     * @param module project Python module.
     * @param sdk Python SDK assigned to the module.
     * @param blenderVersion newly selected Blender version.
     * @return operation status for UI refresh.
     */
    suspend fun replaceForChangedVersion(
        module: Module,
        sdk: Sdk,
        blenderVersion: String,
    ): BlenderStubOperationStatus = installOrReplace(module, sdk, blenderVersion, replaceExisting = true)

    /**
     * Replaces the package installer for a test and returns this service for fluent setup.
     *
     * @param installer deterministic installer fake.
     * @return this service.
     */
    internal fun withPackageInstaller(installer: BlenderPythonPackageInstaller): BlenderStubInstallationService {
        packageInstaller = installer
        return this
    }

    /**
     * Installs the target, records it, then removes every other `fake-bpy-module*` distribution.
     *
     * @param module project Python module.
     * @param sdk target Python SDK.
     * @param blenderVersion requested Blender version.
     * @param replaceExisting whether this is a user-requested replacement, which reports success with a notification.
     * @return final operation status.
     */
    private suspend fun installOrReplace(
        module: Module,
        sdk: Sdk,
        blenderVersion: String,
        replaceExisting: Boolean,
    ): BlenderStubOperationStatus {
        val config = ProjectConfig.getInstance(project)
        val logger = PluginLogger.getInstance(project)
        val notifications = NotificationModal.getInstance(project)
        val requirement = BlenderStubRequirementResolver.resolve(blenderVersion)
        if (requirement == null) {
            val message = MessageBundle.message("notification.blender.stubs.unsupported", blenderVersion)
            logger.warn(ErrorTypes.STUB_VERSION_UNSUPPORTED.format(blenderVersion))
            notifications.sendWarning(message)
            return BlenderStubOperationStatus.UNSUPPORTED
        }
        warnOnPythonVersionMismatch(sdk, blenderVersion)

        // Install first: a failed install leaves the previous package and the recorded requirement untouched.
        val installResult = packageInstaller.installDevelopmentPackage(project, module, sdk, requirement)
        if (installResult is BlenderPackageOperationResult.Failure) {
            val message = MessageBundle.message("notification.blender.stubs.install.failed", requirement, installResult.message)
            logger.warn(ErrorTypes.STUB_INSTALL_FAILED.format(requirement, installResult.message))
            notifications.sendError(message)
            return BlenderStubOperationStatus.FAILED
        }
        val recordedInProjectMetadata = (installResult as BlenderPackageOperationResult.Success).recordedInProjectMetadata

        config.setInstalledStubRequirement(requirement)
        try {
            if (!recordedInProjectMetadata) {
                edtWriteAction {
                    BlenderStubDependencyFileUpdater.update(project, requirement)
                }
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            val message =
                MessageBundle.message(
                    "notification.blender.stubs.metadata.failed",
                    requirement,
                    exception.message ?: exception.javaClass.simpleName,
                )
            logger.warn(
                ErrorTypes.STUB_METADATA_FAILED.format(requirement, exception.message ?: exception.javaClass.simpleName),
                exception,
            )
            notifications.sendWarning(message)
        }

        return when (removeStaleStubPackages(sdk, requirement, recordedInProjectMetadata)) {
            StaleStubCleanup.TARGET_DAMAGED -> BlenderStubOperationStatus.FAILED
            StaleStubCleanup.REMOVED -> {
                if (replaceExisting)
                    notifications.sendInfo(MessageBundle.message("notification.blender.stubs.install.succeeded", requirement))
                BlenderStubOperationStatus.UPDATED
            }
            StaleStubCleanup.NOTHING_REMOVED -> {
                if (replaceExisting)
                    notifications.sendInfo(MessageBundle.message("notification.blender.stubs.install.succeeded", requirement))
                BlenderStubOperationStatus.INSTALLED
            }
        }
    }

    /**
     * Removes every `fake-bpy-module*` distribution other than the target, then reinstalls the target.
     *
     * Stub packages for different Blender versions install into the same `bpy-stubs` folders, so uninstalling an older one deletes files
     * the target needs. The reinstall restores them. Failures other than the reinstall are reported and leave the target usable.
     *
     * @param sdk target Python SDK.
     * @param requirement the requirement that was just installed.
     * @param recordedInProjectMetadata whether uv manages `pyproject.toml`, so stale declarations must be removed through uv.
     * @return cleanup outcome.
     */
    private suspend fun removeStaleStubPackages(
        sdk: Sdk,
        requirement: String,
        recordedInProjectMetadata: Boolean,
    ): StaleStubCleanup {
        val logger = PluginLogger.getInstance(project)
        val notifications = NotificationModal.getInstance(project)
        fun isStale(name: String) = FakeBpyPackageNames.isStubPackage(name) && !FakeBpyPackageNames.isSamePackage(name, requirement)
        fun reportRemovalFailure(name: String, diagnostic: String) {
            logger.warn(ErrorTypes.STUB_UNINSTALL_FAILED.format(name, diagnostic))
            notifications.sendWarning(MessageBundle.message("notification.blender.stubs.uninstall.failed", name, diagnostic))
        }

        if (recordedInProjectMetadata) {
            when (val declared = packageInstaller.listDeclaredDevelopmentPackages(project, sdk)) {
                is BlenderPackageListResult.Success ->
                    // One `uv remove` deletes every spelling of a name, so a second call for another spelling would fail.
                    declared.names
                        .filter(::isStale)
                        .distinctBy { FakeBpyPackageNames.normalize(FakeBpyPackageNames.requirementName(it)) }
                        .forEach { staleRequirement ->
                            val result = packageInstaller.removeFromProjectMetadata(project, sdk, staleRequirement)
                            if (result is BlenderPackageOperationResult.Failure) reportRemovalFailure(staleRequirement, result.message)
                        }
                is BlenderPackageListResult.Failure -> reportListFailure(requirement, declared.message)
            }
        }

        val staleNames =
            when (val installed = packageInstaller.listInstalledPackages(project, sdk)) {
                is BlenderPackageListResult.Success -> installed.names.filter(::isStale).distinctBy(FakeBpyPackageNames::normalize)
                is BlenderPackageListResult.Failure -> {
                    reportListFailure(requirement, installed.message)
                    return StaleStubCleanup.NOTHING_REMOVED
                }
            }
        if (staleNames.isEmpty()) return StaleStubCleanup.NOTHING_REMOVED

        staleNames.forEach { name ->
            val result = packageInstaller.uninstallPackage(project, sdk, name)
            if (result is BlenderPackageOperationResult.Failure) reportRemovalFailure(name, result.message)
        }

        val repair = packageInstaller.reinstallPackage(project, sdk, requirement)
        if (repair is BlenderPackageOperationResult.Failure) {
            logger.warn(ErrorTypes.STUB_REPAIR_FAILED.format(requirement, repair.message))
            notifications.sendError(MessageBundle.message("notification.blender.stubs.repair.failed", requirement, repair.message))
            return StaleStubCleanup.TARGET_DAMAGED
        }
        return StaleStubCleanup.REMOVED
    }

    /**
     * Reports that stale stubs could not be looked up; the target stays installed.
     *
     * @param requirement the requirement that was just installed.
     * @param diagnostic tool diagnostic.
     */
    private fun reportListFailure(requirement: String, diagnostic: String) {
        PluginLogger.getInstance(project).warn(ErrorTypes.STUB_LIST_FAILED.format(diagnostic))
        NotificationModal.getInstance(project)
            .sendWarning(MessageBundle.message("notification.blender.stubs.list.failed", requirement, diagnostic))
    }

    /** Outcome of removing stale stub distributions after the target was installed. */
    private enum class StaleStubCleanup {
        NOTHING_REMOVED,
        REMOVED,
        TARGET_DAMAGED,
    }

    /**
     * Warns, without blocking installation, when the SDK's Python major.minor differs from the target Blender's bundled Python.
     *
     * @param sdk target Python SDK; its platform version string is typically `Python X.Y.Z`.
     * @param blenderVersion requested Blender version.
     */
    private fun warnOnPythonVersionMismatch(sdk: Sdk, blenderVersion: String) {
        val comparison = BlenderStubPythonVersionCheck.compare(sdk.versionString, BlenderVersions.getPythonVersion(blenderVersion))
        if (comparison !is BlenderStubPythonVersionComparison.Mismatch) return

        val blenderMajorMinor = BlenderVersions.normalizeVersion(blenderVersion)
        PluginLogger.getInstance(project)
            .warn(
                ErrorTypes.STUB_PYTHON_VERSION_MISMATCH.format(
                    comparison.sdkMajorMinor,
                    blenderMajorMinor,
                    comparison.blenderMajorMinor,
                )
            )
        NotificationModal.getInstance(project)
            .sendWarning(
                MessageBundle.message(
                    "notification.blender.stubs.python.mismatch",
                    comparison.sdkMajorMinor,
                    blenderMajorMinor,
                    comparison.blenderMajorMinor,
                )
            )
    }

    companion object {
        /**
         * Returns the project-scoped installation service.
         *
         * @param project target project.
         * @return installation service.
         */
        fun getInstance(project: Project): BlenderStubInstallationService = project.service()
    }
}
