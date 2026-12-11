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
     * @property recordedInProjectMetadata whether the command already wrote the requirement to `pyproject.toml` (as `uv add` does), so
     *   the caller must not edit the file again.
     */
    data class Success(val recordedInProjectMetadata: Boolean = false) : BlenderPackageOperationResult

    data class Failure(val message: String) : BlenderPackageOperationResult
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

/** Isolates PyCharm package-management APIs used for Blender linting dependencies. */
internal interface BlenderPythonPackageInstaller {
    /**
     * Installs a development-only package into the supplied Python SDK.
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
     * Removes a previously installed development-only package from the supplied Python SDK.
     *
     * @param project project that owns the Python environment.
     * @param module Python module whose dependency metadata should be updated.
     * @param sdk target Python SDK.
     * @param requirement exact package requirement.
     * @return project-owned success or failure result.
     */
    suspend fun uninstallDevelopmentPackage(
        project: Project,
        module: Module,
        sdk: Sdk,
        requirement: String,
    ): BlenderPackageOperationResult
}

/** A resolved package command: the executable, its arguments, and whether it records the requirement in `pyproject.toml`. */
internal data class PythonPackageCommand(
    val executable: Path,
    val arguments: List<String>,
    val recordsInProjectMetadata: Boolean,
)

/** Chooses the package command for an environment: uv for uv-created environments, pip otherwise. */
internal object PythonPackageCommandPlanner {
    private val pipPrefix = listOf("-m", "pip", "--disable-pip-version-check")

    /**
     * Plans an install command.
     *
     * @param environment the detected environment.
     * @param requirement exact package requirement.
     * @return the command, or `null` when the environment needs uv but uv cannot be found.
     */
    fun install(environment: BlenderStubPythonEnvironment, requirement: String): PythonPackageCommand? =
        plan(
            environment,
            uvProjectArguments = { projectDirectory -> listOf("add", "--dev", "--project", projectDirectory.toString(), requirement) },
            uvPipArguments = listOf("pip", "install", "--python", environment.interpreterPath.toString(), requirement),
            pipArguments = pipPrefix + listOf("install", requirement),
        )

    /**
     * Plans an uninstall command.
     *
     * @param environment the detected environment.
     * @param requirement exact package requirement.
     * @return the command, or `null` when the environment needs uv but uv cannot be found.
     */
    fun uninstall(environment: BlenderStubPythonEnvironment, requirement: String): PythonPackageCommand? =
        plan(
            environment,
            uvProjectArguments = { projectDirectory -> listOf("remove", "--dev", "--project", projectDirectory.toString(), requirement) },
            uvPipArguments = listOf("pip", "uninstall", "--python", environment.interpreterPath.toString(), requirement),
            pipArguments = pipPrefix + listOf("uninstall", "--yes", requirement),
        )

    private fun plan(
        environment: BlenderStubPythonEnvironment,
        uvProjectArguments: (Path) -> List<String>,
        uvPipArguments: List<String>,
        pipArguments: List<String>,
    ): PythonPackageCommand? {
        if (!environment.isUvVirtualEnvironment) {
            return PythonPackageCommand(environment.interpreterPath, pipArguments, recordsInProjectMetadata = false)
        }
        val uv = environment.uvExecutable ?: return null
        val projectDirectory = environment.uvProjectDirectory
        return if (projectDirectory != null) {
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
        { interpreterPath, projectDirectory -> BlenderStubPythonEnvironmentDetector.detect(interpreterPath, projectDirectory) },
    private val sdkRootsRefresher: SdkRootsRefresher = PlatformSdkRootsRefresher,
) : BlenderPythonPackageInstaller {
    /** Installs the requirement as a development dependency. */
    override suspend fun installDevelopmentPackage(
        project: Project,
        module: Module,
        sdk: Sdk,
        requirement: String,
    ): BlenderPackageOperationResult = execute(project, sdk) { environment -> PythonPackageCommandPlanner.install(environment, requirement) }

    /** Removes the requirement from the SDK when present. */
    override suspend fun uninstallDevelopmentPackage(
        project: Project,
        module: Module,
        sdk: Sdk,
        requirement: String,
    ): BlenderPackageOperationResult = execute(project, sdk) { environment -> PythonPackageCommandPlanner.uninstall(environment, requirement) }

    private suspend fun execute(
        project: Project,
        sdk: Sdk,
        planCommand: (BlenderStubPythonEnvironment) -> PythonPackageCommand?,
    ): BlenderPackageOperationResult {
        val homePath =
            sdk.homePath?.takeIf(String::isNotBlank)
                ?: return BlenderPackageOperationResult.Failure(MessageBundle.message("notification.blender.stubs.interpreter.missing"))

        return try {
            val environment =
                runInterruptible(Dispatchers.IO) { environmentDetector(Path.of(homePath), project.basePath?.let(Path::of)) }
            val command =
                planCommand(environment)
                    ?: return BlenderPackageOperationResult.Failure(
                        MessageBundle.message("notification.blender.stubs.uv.missing", environment.interpreterPath.toString())
                    )

            val result = commandExecutor.execute(command.executable, command.arguments)
            if (result.exitCode == 0) {
                sdkRootsRefresher.refresh(sdk)
                BlenderPackageOperationResult.Success(recordedInProjectMetadata = command.recordsInProjectMetadata)
            } else {
                val diagnostic =
                    sequenceOf(result.standardError, result.standardOutput).map(String::trim).firstOrNull(String::isNotEmpty)
                        ?: MessageBundle.message("notification.blender.stubs.command.exit", result.exitCode.toString())
                BlenderPackageOperationResult.Failure(diagnostic.take(MAX_DIAGNOSTIC_LENGTH))
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            BlenderPackageOperationResult.Failure(
                MessageBundle.message(
                    "notification.blender.stubs.command.failed",
                    exception.message ?: exception.javaClass.simpleName,
                )
            )
        }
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
