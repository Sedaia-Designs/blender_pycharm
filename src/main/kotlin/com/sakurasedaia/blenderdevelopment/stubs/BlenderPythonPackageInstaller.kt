/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.Project
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.openapi.roots.OrderRootType
import com.intellij.openapi.vfs.VfsUtil
import com.sakurasedaia.blenderdevelopment.ui.MessageBundle
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible

internal sealed interface BlenderPackageOperationResult {
    /**
     * The package command succeeded.
     *
     * @property recordedInProjectMetadata whether the command already wrote the requirement to `pyproject.toml` (as `uv add` does), so the
     *   caller must not edit the file again.
     */
    data class Success(val recordedInProjectMetadata: Boolean = false) : BlenderPackageOperationResult

    data class Failure(val message: String) : BlenderPackageOperationResult
}

/** Result of listing package names from an environment or from project metadata. */
internal sealed interface BlenderPackageListResult {
    /** @property names distribution names or requirements, in the spelling the source reported. */
    data class Success(val names: List<String>) : BlenderPackageListResult

    data class Failure(val message: String) : BlenderPackageListResult
}

internal data class PythonPackageCommandResult(
    val exitCode: Int,
    val standardOutput: String,
    val standardError: String,
)

internal fun interface PythonPackageCommandExecutor {
    suspend fun execute(executable: Path, arguments: List<String>): PythonPackageCommandResult
}

/** Refreshes an SDK's roots after its packages change, so the IDE sees new stub files. */
internal fun interface SdkRootsRefresher {
    fun refresh(sdk: Sdk)
}

/** Isolates the package-manager commands used for Blender linting dependencies. */
internal interface BlenderPythonPackageInstaller {
    /**
     * Installs a development-only package into the supplied Python SDK, recording it in project metadata when the tool does so.
     *
     * @param project project that owns the Python environment.
     * @param module Python module whose dependency metadata should be updated.
     * @param sdk target Python SDK.
     * @param requirement exact package requirement.
     * @return project-owned success or failure result.
     */
    suspend fun installDevelopmentPackage(
        project: Project,
        module: Module,
        sdk: Sdk,
        requirement: String,
    ): BlenderPackageOperationResult

    /**
     * Lists the distributions installed in the SDK's environment, as reported by the package tool.
     *
     * @param project project that owns the Python environment.
     * @param sdk target Python SDK.
     * @return installed distribution names, or a failure.
     */
    suspend fun listInstalledPackages(project: Project, sdk: Sdk): BlenderPackageListResult

    /**
     * Lists the development requirements that uv manages in the project's `pyproject.toml`.
     *
     * @param project project that owns the Python environment.
     * @param sdk target Python SDK.
     * @return declared requirements; empty when the environment is not a uv project, because then the plugin edits the file itself.
     */
    suspend fun listDeclaredDevelopmentPackages(project: Project, sdk: Sdk): BlenderPackageListResult

    /**
     * Removes a development requirement from uv-managed project metadata without touching the environment.
     *
     * @param project project that owns the Python environment.
     * @param sdk target Python SDK.
     * @param requirement requirement or distribution name to remove.
     * @return success, including a no-op when the environment is not a uv project, or a failure.
     */
    suspend fun removeFromProjectMetadata(project: Project, sdk: Sdk, requirement: String): BlenderPackageOperationResult

    /**
     * Uninstalls a distribution from the SDK's environment only. Uninstalling an absent distribution succeeds.
     *
     * @param project project that owns the Python environment.
     * @param sdk target Python SDK.
     * @param name distribution name.
     * @return success or failure.
     */
    suspend fun uninstallPackage(project: Project, sdk: Sdk, name: String): BlenderPackageOperationResult

    /**
     * Reinstalls a requirement into the SDK's environment without dependencies, restoring files that another uninstall removed.
     *
     * @param project project that owns the Python environment.
     * @param sdk target Python SDK.
     * @param requirement exact package requirement.
     * @return success or failure.
     */
    suspend fun reinstallPackage(project: Project, sdk: Sdk, requirement: String): BlenderPackageOperationResult
}

/** A resolved package command: the executable, its arguments, and whether it records the requirement in `pyproject.toml`. */
internal data class PythonPackageCommand(
    val executable: Path,
    val arguments: List<String>,
    val recordsInProjectMetadata: Boolean,
)

/**
 * Chooses package commands: uv for uv-created environments, pip otherwise. Every planner returns `null` when the environment needs uv but
 * uv cannot be found.
 *
 * Only [install] and [removeFromProjectMetadata] use uv's project mode. The others act on the environment through `uv pip`, because
 * project-mode commands other than `uv add` sync exactly and would remove every package the user installed without declaring it.
 */
internal object PythonPackageCommandPlanner {
    private val pipPrefix = listOf("-m", "pip", "--disable-pip-version-check")

    /**
     * Plans an install command.
     *
     * @param environment the detected environment.
     * @param requirement exact package requirement.
     * @return the command, or `null` when uv is required but missing.
     */
    fun install(environment: BlenderStubPythonEnvironment, requirement: String): PythonPackageCommand? =
        plan(
            environment,
            uvProjectArguments = { projectDirectory -> listOf("add", "--dev", "--project", projectDirectory.toString(), requirement) },
            uvPipArguments = listOf("pip", "install", "--python", environment.interpreterPath.toString(), requirement),
            pipArguments = pipPrefix + listOf("install", requirement),
        )

    /**
     * Plans removal of a requirement from uv project metadata. `--no-sync` keeps uv from syncing the environment exactly.
     *
     * @param environment the detected environment.
     * @param requirement requirement or distribution name.
     * @return the command, or `null` when the environment is not a uv project or uv is missing.
     */
    fun removeFromProjectMetadata(environment: BlenderStubPythonEnvironment, requirement: String): PythonPackageCommand? {
        val projectDirectory = environment.uvProjectDirectory ?: return null
        val uv = environment.uvExecutable ?: return null
        return PythonPackageCommand(
            uv,
            listOf("remove", "--dev", "--no-sync", "--project", projectDirectory.toString(), requirement),
            recordsInProjectMetadata = true,
        )
    }

    /**
     * Plans an environment-only uninstall command.
     *
     * @param environment the detected environment.
     * @param name distribution name.
     * @return the command, or `null` when uv is required but missing.
     */
    fun uninstall(environment: BlenderStubPythonEnvironment, name: String): PythonPackageCommand? =
        plan(
            environment,
            uvProjectArguments = null,
            uvPipArguments = listOf("pip", "uninstall", "--python", environment.interpreterPath.toString(), name),
            pipArguments = pipPrefix + listOf("uninstall", "--yes", name),
        )

    /**
     * Plans a command that lists installed distributions as `name==version` lines.
     *
     * @param environment the detected environment.
     * @return the command, or `null` when uv is required but missing.
     */
    fun listInstalled(environment: BlenderStubPythonEnvironment): PythonPackageCommand? =
        plan(
            environment,
            uvProjectArguments = null,
            uvPipArguments = listOf("pip", "list", "--python", environment.interpreterPath.toString(), "--format", "freeze"),
            pipArguments = pipPrefix + listOf("list", "--format", "freeze"),
        )

    /**
     * Plans a reinstall without dependencies.
     *
     * @param environment the detected environment.
     * @param requirement exact package requirement.
     * @return the command, or `null` when uv is required but missing.
     */
    fun reinstall(environment: BlenderStubPythonEnvironment, requirement: String): PythonPackageCommand? =
        plan(
            environment,
            uvProjectArguments = null,
            uvPipArguments =
                listOf("pip", "install", "--reinstall", "--no-deps", "--python", environment.interpreterPath.toString(), requirement),
            pipArguments = pipPrefix + listOf("install", "--force-reinstall", "--no-deps", requirement),
        )

    /**
     * Parses `name==version` lines from a freeze-format listing.
     *
     * @param output command standard output.
     * @return distribution names; editable (`-e`) and comment lines are skipped.
     */
    fun parseFreezeOutput(output: String): List<String> =
        output
            .lineSequence()
            .map(String::trim)
            .filter { line -> line.isNotEmpty() && !line.startsWith("#") && !line.startsWith("-") }
            .map(FakeBpyPackageNames::requirementName)
            .filter(String::isNotEmpty)
            .toList()

    private fun plan(
        environment: BlenderStubPythonEnvironment,
        uvProjectArguments: ((Path) -> List<String>)?,
        uvPipArguments: List<String>,
        pipArguments: List<String>,
    ): PythonPackageCommand? {
        if (!environment.isUvVirtualEnvironment) {
            return PythonPackageCommand(environment.interpreterPath, pipArguments, recordsInProjectMetadata = false)
        }
        val uv = environment.uvExecutable ?: return null
        val projectDirectory = environment.uvProjectDirectory
        return if (projectDirectory != null && uvProjectArguments != null) {
            PythonPackageCommand(uv, uvProjectArguments(projectDirectory), recordsInProjectMetadata = true)
        } else {
            PythonPackageCommand(uv, uvPipArguments, recordsInProjectMetadata = false)
        }
    }
}

/** Production installer that runs uv for uv-created environments and pip for all others. */
internal class PlatformBlenderPythonPackageInstaller(
    private val commandExecutor: PythonPackageCommandExecutor = PlatformPythonPackageCommandExecutor,
    private val environmentDetector: (interpreterPath: Path, projectDirectory: Path?) -> BlenderStubPythonEnvironment =
        { interpreterPath, projectDirectory ->
            BlenderStubPythonEnvironmentDetector.detect(interpreterPath, projectDirectory)
        },
    private val sdkRootsRefresher: SdkRootsRefresher = PlatformSdkRootsRefresher,
) : BlenderPythonPackageInstaller {
    /** Installs the requirement as a development dependency. */
    override suspend fun installDevelopmentPackage(
        project: Project,
        module: Module,
        sdk: Sdk,
        requirement: String,
    ): BlenderPackageOperationResult =
        runPackageChange(project, sdk) { environment -> PythonPackageCommandPlanner.install(environment, requirement) }

    /** Lists installed distributions through `pip list` or `uv pip list`. */
    override suspend fun listInstalledPackages(project: Project, sdk: Sdk): BlenderPackageListResult =
        when (val outcome = run(project, sdk, PythonPackageCommandPlanner::listInstalled)) {
            is CommandOutcome.Completed -> BlenderPackageListResult.Success(PythonPackageCommandPlanner.parseFreezeOutput(outcome.output))
            is CommandOutcome.Failed -> BlenderPackageListResult.Failure(outcome.message)
        }

    /** Reads the `[dependency-groups] dev` requirements from the uv project's `pyproject.toml` on disk. */
    override suspend fun listDeclaredDevelopmentPackages(project: Project, sdk: Sdk): BlenderPackageListResult =
        try {
            val environment = detect(project, sdk) ?: return BlenderPackageListResult.Success(emptyList())
            val pyprojectFile = environment.uvProjectDirectory?.resolve("pyproject.toml")
            val requirements =
                runInterruptible(Dispatchers.IO) {
                    if (pyprojectFile == null || !Files.isRegularFile(pyprojectFile)) emptyList()
                    else BlenderStubDependencyFileUpdater.devGroupRequirements(Files.readString(pyprojectFile))
                }
            BlenderPackageListResult.Success(requirements)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            BlenderPackageListResult.Failure(exception.message ?: exception.javaClass.simpleName)
        }

    /** Runs `uv remove --dev --no-sync` for uv projects; succeeds without running anything otherwise. */
    override suspend fun removeFromProjectMetadata(project: Project, sdk: Sdk, requirement: String): BlenderPackageOperationResult {
        val environment = detect(project, sdk)
        if (environment != null && environment.uvProjectDirectory == null) return BlenderPackageOperationResult.Success()
        return runPackageChange(project, sdk, refreshRoots = false) { detected ->
            PythonPackageCommandPlanner.removeFromProjectMetadata(detected, requirement)
        }
    }

    /** Uninstalls the distribution from the environment only. */
    override suspend fun uninstallPackage(project: Project, sdk: Sdk, name: String): BlenderPackageOperationResult =
        runPackageChange(project, sdk) { environment -> PythonPackageCommandPlanner.uninstall(environment, name) }

    /** Reinstalls the requirement without dependencies. */
    override suspend fun reinstallPackage(project: Project, sdk: Sdk, requirement: String): BlenderPackageOperationResult =
        runPackageChange(project, sdk) { environment -> PythonPackageCommandPlanner.reinstall(environment, requirement) }

    private suspend fun runPackageChange(
        project: Project,
        sdk: Sdk,
        refreshRoots: Boolean = true,
        planCommand: (BlenderStubPythonEnvironment) -> PythonPackageCommand?,
    ): BlenderPackageOperationResult =
        when (val outcome = run(project, sdk, planCommand)) {
            is CommandOutcome.Completed -> {
                if (refreshRoots) sdkRootsRefresher.refresh(sdk)
                BlenderPackageOperationResult.Success(recordedInProjectMetadata = outcome.command.recordsInProjectMetadata)
            }
            is CommandOutcome.Failed -> BlenderPackageOperationResult.Failure(outcome.message)
        }

    /** Detects the environment, or returns `null` when the SDK has no interpreter path. */
    private suspend fun detect(project: Project, sdk: Sdk): BlenderStubPythonEnvironment? {
        val homePath = sdk.homePath?.takeIf(String::isNotBlank) ?: return null
        return runInterruptible(Dispatchers.IO) { environmentDetector(Path.of(homePath), project.basePath?.let(Path::of)) }
    }

    private suspend fun run(
        project: Project,
        sdk: Sdk,
        planCommand: (BlenderStubPythonEnvironment) -> PythonPackageCommand?,
    ): CommandOutcome =
        try {
            val environment =
                detect(project, sdk)
                    ?: return CommandOutcome.Failed(MessageBundle.message("notification.blender.stubs.interpreter.missing"))
            val command =
                planCommand(environment)
                    ?: return CommandOutcome.Failed(
                        MessageBundle.message("notification.blender.stubs.uv.missing", environment.interpreterPath.toString())
                    )

            val result = commandExecutor.execute(command.executable, command.arguments)
            if (result.exitCode == 0) {
                CommandOutcome.Completed(command, result.standardOutput)
            } else {
                val diagnostic =
                    sequenceOf(result.standardError, result.standardOutput).map(String::trim).firstOrNull(String::isNotEmpty)
                        ?: MessageBundle.message("notification.blender.stubs.command.exit", result.exitCode.toString())
                CommandOutcome.Failed(diagnostic.take(MAX_DIAGNOSTIC_LENGTH))
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            CommandOutcome.Failed(
                MessageBundle.message(
                    "notification.blender.stubs.command.failed",
                    exception.message ?: exception.javaClass.simpleName,
                )
            )
        }

    private sealed interface CommandOutcome {
        data class Completed(val command: PythonPackageCommand, val output: String) : CommandOutcome

        data class Failed(val message: String) : CommandOutcome
    }

    private companion object {
        const val MAX_DIAGNOSTIC_LENGTH = 2_000
    }
}

/** Refreshes the SDK's class roots (site-packages) asynchronously and recursively, so newly installed stub packages are indexed. */
private object PlatformSdkRootsRefresher : SdkRootsRefresher {
    override fun refresh(sdk: Sdk) {
        val roots = sdk.rootProvider.getFiles(OrderRootType.CLASSES)
        if (roots.isNotEmpty()) VfsUtil.markDirtyAndRefresh(true, true, true, *roots)
    }
}

private object PlatformPythonPackageCommandExecutor : PythonPackageCommandExecutor {
    override suspend fun execute(executable: Path, arguments: List<String>): PythonPackageCommandResult {
        val commandLine = GeneralCommandLine(executable.toString()).withParameters(arguments).withRedirectErrorStream(false)
        val process = commandLine.createProcess()

        return coroutineScope {
            val standardOutput = async(Dispatchers.IO) { process.inputStream.bufferedReader().use { it.readText() } }
            val standardError = async(Dispatchers.IO) { process.errorStream.bufferedReader().use { it.readText() } }
            try {
                PythonPackageCommandResult(
                    exitCode = runInterruptible(Dispatchers.IO) { process.waitFor() },
                    standardOutput = standardOutput.await(),
                    standardError = standardError.await(),
                )
            } catch (exception: CancellationException) {
                process.destroyForcibly()
                throw exception
            }
        }
    }
}
