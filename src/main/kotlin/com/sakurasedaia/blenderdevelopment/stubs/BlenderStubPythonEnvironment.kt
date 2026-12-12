/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

import com.intellij.execution.configurations.PathEnvironmentVariableUtil
import com.intellij.openapi.util.SystemInfo
import dev.eav.tomlkt.Toml
import dev.eav.tomlkt.TomlLiteral
import dev.eav.tomlkt.TomlTable
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/**
 * Describes the Python environment that Blender stubs are installed into.
 *
 * @property interpreterPath the SDK's Python interpreter.
 * @property isUvVirtualEnvironment whether uv created the interpreter's virtual environment.
 * @property uvExecutable the located uv executable, or `null` when it cannot be found.
 * @property uvProjectDirectory the project directory to pass to `uv add`/`uv remove`, or `null` when the environment is not the project's
 *   own uv environment.
 */
internal data class BlenderStubPythonEnvironment(
    val interpreterPath: Path,
    val isUvVirtualEnvironment: Boolean,
    val uvExecutable: Path?,
    val uvProjectDirectory: Path?,
)

/** Reads the facts that decide how stubs are installed, using only files on disk. */
internal object BlenderStubPythonEnvironmentDetector {
    private const val PYVENV_CONFIG_FILE = "pyvenv.cfg"
    private const val PYPROJECT_FILE = "pyproject.toml"
    private const val PROJECT_VIRTUAL_ENVIRONMENT_DIRECTORY = ".venv"

    /**
     * Detects the environment for an interpreter.
     *
     * @param interpreterPath the SDK's Python interpreter.
     * @param projectDirectory the project root, or `null` when unknown.
     * @param uvLocator locates the uv executable; only consulted for uv environments.
     * @return the detected environment.
     */
    fun detect(
        interpreterPath: Path,
        projectDirectory: Path?,
        uvLocator: () -> Path? = UvExecutableLocator()::locate,
    ): BlenderStubPythonEnvironment {
        val virtualEnvironmentDirectory = virtualEnvironmentDirectory(interpreterPath)
        val isUv = virtualEnvironmentDirectory?.let { readTextOrNull(it.resolve(PYVENV_CONFIG_FILE)) }?.let(::declaresUv) == true
        if (!isUv)
            return BlenderStubPythonEnvironment(
                interpreterPath,
                isUvVirtualEnvironment = false,
                uvExecutable = null,
                uvProjectDirectory = null,
            )

        val uvProjectDirectory = projectDirectory?.takeIf { directory ->
            isSamePath(virtualEnvironmentDirectory, directory.resolve(PROJECT_VIRTUAL_ENVIRONMENT_DIRECTORY)) &&
                readTextOrNull(directory.resolve(PYPROJECT_FILE))?.let(::isUvProject) == true
        }
        return BlenderStubPythonEnvironment(interpreterPath, isUvVirtualEnvironment = true, uvExecutable = uvLocator(), uvProjectDirectory)
    }

    /**
     * Returns the virtual environment directory for an interpreter at `<venv>/bin/python` or `<venv>\Scripts\python.exe`.
     *
     * @param interpreterPath the SDK's Python interpreter.
     * @return the directory two levels above the interpreter, or `null` when there is none.
     */
    fun virtualEnvironmentDirectory(interpreterPath: Path): Path? = interpreterPath.parent?.parent

    /**
     * Returns whether a `pyvenv.cfg` was written by uv, which records its version as a `uv = <version>` line.
     *
     * @param pyvenvConfig the `pyvenv.cfg` content.
     * @return `true` when a non-blank `uv` key is present.
     */
    fun declaresUv(pyvenvConfig: String): Boolean =
        pyvenvConfig.lineSequence().any { line ->
            val key = line.substringBefore('=', missingDelimiterValue = "").trim()
            val value = line.substringAfter('=', missingDelimiterValue = "").trim()
            key == "uv" && value.isNotEmpty()
        }

    /**
     * Returns whether `uv add`/`uv remove` can manage a `pyproject.toml`, which requires a `[project]` table with a `name`.
     *
     * The file is only read here. Writing is left to uv, because re-encoding a parsed TOML table drops comments and formatting.
     *
     * @param pyprojectContent the `pyproject.toml` content.
     * @return `true` when the content parses and declares `project.name`; `false` otherwise.
     */
    fun isUvProject(pyprojectContent: String): Boolean {
        val document = runCatching { Toml.parseToTomlTable(pyprojectContent) }.getOrNull() ?: return false
        val projectName = ((document["project"] as? TomlTable)?.get("name") as? TomlLiteral)?.content
        return !projectName.isNullOrBlank()
    }

    private fun readTextOrNull(file: Path): String? =
        try {
            if (file.isRegularFile()) file.readText() else null
        } catch (_: IOException) {
            null
        }

    private fun isSamePath(first: Path, second: Path): Boolean =
        try {
            Files.isSameFile(first, second)
        } catch (_: IOException) {
            first.toAbsolutePath().normalize() == second.toAbsolutePath().normalize()
        }
}

/**
 * Locates the uv executable on `PATH`, then in uv's default install directories.
 *
 * @param pathLookup finds an executable by name on the IDE's `PATH`.
 * @param homeDirectory the user's home directory.
 * @param isWindows whether to look for `uv.exe`.
 */
internal class UvExecutableLocator(
    private val pathLookup: (String) -> Path? = { name -> PathEnvironmentVariableUtil.findInPath(name)?.toPath() },
    private val homeDirectory: Path? = System.getProperty("user.home")?.let(Path::of),
    private val isWindows: Boolean = SystemInfo.isWindows,
) {
    /**
     * Returns the uv executable, or `null` when it is not installed in a known location.
     *
     * @return the absolute path to uv, or `null`.
     */
    fun locate(): Path? {
        val executableName = if (isWindows) "uv.exe" else "uv"
        pathLookup(executableName)?.let {
            return it
        }
        return defaultInstallDirectories()
            .map { it.resolve(executableName) }
            .firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) }
    }

    private fun defaultInstallDirectories(): List<Path> {
        val home = homeDirectory ?: return emptyList()
        return listOf(home.resolve(".local").resolve("bin"), home.resolve(".cargo").resolve("bin"))
    }
}
