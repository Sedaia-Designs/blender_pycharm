/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Tests the on-disk detection that decides between uv and pip for stub installation. */
class BlenderStubPythonEnvironmentTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private val validPyproject =
        """
        [project]
        name = "my-addon"
        version = "0.1.0"
        """
            .trimIndent()

    /** Verifies the `uv = <version>` line that uv writes to `pyvenv.cfg`. */
    @Test
    fun declaresUvRecognizesUvVersionLine() {
        assertTrue(BlenderStubPythonEnvironmentDetector.declaresUv("home = /usr/bin\nuv = 0.9.7\nversion_info = 3.11.7\n"))
        assertTrue(BlenderStubPythonEnvironmentDetector.declaresUv("uv=0.9.7"))
        assertTrue(BlenderStubPythonEnvironmentDetector.declaresUv("home = C:\\Python311\r\nuv = 0.9.7\r\n"))
    }

    /** Verifies that venv-module and virtualenv configs, blank values, and similar keys are not treated as uv. */
    @Test
    fun declaresUvRejectsOtherEnvironments() {
        assertFalse(BlenderStubPythonEnvironmentDetector.declaresUv("home = /usr/bin\nversion = 3.11.7\n"))
        assertFalse(BlenderStubPythonEnvironmentDetector.declaresUv("virtualenv = 20.26.0\n"))
        assertFalse(BlenderStubPythonEnvironmentDetector.declaresUv("uv =\n"))
        assertFalse(BlenderStubPythonEnvironmentDetector.declaresUv("uvx = 1\n"))
        assertFalse(BlenderStubPythonEnvironmentDetector.declaresUv(""))
    }

    /** Verifies that only a parseable `pyproject.toml` with `project.name` can be managed by `uv add`. */
    @Test
    fun isUvProjectRequiresProjectName() {
        assertTrue(BlenderStubPythonEnvironmentDetector.isUvProject(validPyproject))
        assertFalse(BlenderStubPythonEnvironmentDetector.isUvProject("[tool.ruff]\nline-length = 120\n"))
        assertFalse(BlenderStubPythonEnvironmentDetector.isUvProject("[project]\nversion = \"0.1.0\"\n"))
        assertFalse(BlenderStubPythonEnvironmentDetector.isUvProject("[project]\nname = \"\"\n"))
        assertFalse(BlenderStubPythonEnvironmentDetector.isUvProject("[project\nname = "))
    }

    /** Verifies the venv directory for both POSIX and Windows interpreter layouts. */
    @Test
    fun virtualEnvironmentDirectoryIsTwoLevelsAboveInterpreter() {
        val venv = Path.of("project", ".venv")
        assertEquals(venv, BlenderStubPythonEnvironmentDetector.virtualEnvironmentDirectory(venv.resolve("bin").resolve("python")))
        assertEquals(venv, BlenderStubPythonEnvironmentDetector.virtualEnvironmentDirectory(venv.resolve("Scripts").resolve("python.exe")))
        assertNull(BlenderStubPythonEnvironmentDetector.virtualEnvironmentDirectory(Path.of("python")))
    }

    /** Verifies that the project's own uv `.venv` with a valid `pyproject.toml` targets `uv add`. */
    @Test
    fun detectsProjectUvEnvironment() {
        val project = createProject(pyproject = validPyproject)
        val interpreter = createVenv(project.resolve(".venv"), pyvenvConfig = "uv = 0.9.7\n")
        val uv = Path.of("tools", "uv")

        val environment = BlenderStubPythonEnvironmentDetector.detect(interpreter, project) { uv }

        assertTrue(environment.isUvVirtualEnvironment)
        assertEquals(uv, environment.uvExecutable)
        assertEquals(project, environment.uvProjectDirectory)
    }

    /** Verifies that a uv venv outside the project falls back to `uv pip`, so `uv add` cannot sync a different environment. */
    @Test
    fun externalUvEnvironmentHasNoProjectDirectory() {
        val project = createProject(pyproject = validPyproject)
        val interpreter = createVenv(temporaryFolder.root.toPath().resolve("elsewhere"), pyvenvConfig = "uv = 0.9.7\n")

        val environment = BlenderStubPythonEnvironmentDetector.detect(interpreter, project) { Path.of("uv") }

        assertTrue(environment.isUvVirtualEnvironment)
        assertNull(environment.uvProjectDirectory)
    }

    /** Verifies that a project `.venv` without a usable `pyproject.toml` falls back to `uv pip`. */
    @Test
    fun uvEnvironmentWithoutUsablePyprojectHasNoProjectDirectory() {
        val withoutPyproject = createProject(pyproject = null)
        val withoutName = createProject(pyproject = "[tool.uv]\npackage = false\n", name = "nameless")

        val first =
            BlenderStubPythonEnvironmentDetector.detect(createVenv(withoutPyproject.resolve(".venv"), "uv = 0.9.7\n"), withoutPyproject) {
                null
            }
        val second =
            BlenderStubPythonEnvironmentDetector.detect(createVenv(withoutName.resolve(".venv"), "uv = 0.9.7\n"), withoutName) { null }

        assertNull(first.uvProjectDirectory)
        assertNull(second.uvProjectDirectory)
    }

    /** Verifies that a missing uv executable is reported as `null` rather than guessed. */
    @Test
    fun missingUvExecutableIsNull() {
        val project = createProject(pyproject = validPyproject)
        val interpreter = createVenv(project.resolve(".venv"), pyvenvConfig = "uv = 0.9.7\n")

        val environment = BlenderStubPythonEnvironmentDetector.detect(interpreter, project) { null }

        assertTrue(environment.isUvVirtualEnvironment)
        assertNull(environment.uvExecutable)
    }

    /** Verifies that non-uv environments never consult the uv locator. */
    @Test
    fun pipEnvironmentDoesNotLocateUv() {
        val project = createProject(pyproject = validPyproject)
        val interpreter = createVenv(project.resolve(".venv"), pyvenvConfig = "home = /usr/bin\n")
        var locatorCalled = false

        val environment =
            BlenderStubPythonEnvironmentDetector.detect(interpreter, project) {
                locatorCalled = true
                null
            }

        assertFalse(environment.isUvVirtualEnvironment)
        assertFalse(locatorCalled)
    }

    /** Verifies that an interpreter without `pyvenv.cfg` (for example a system Python) is treated as pip. */
    @Test
    fun interpreterWithoutPyvenvConfigIsPip() {
        val interpreter = temporaryFolder.root.toPath().resolve("system").resolve("bin").resolve("python")

        val environment = BlenderStubPythonEnvironmentDetector.detect(interpreter, projectDirectory = null) { Path.of("uv") }

        assertFalse(environment.isUvVirtualEnvironment)
    }

    /** Verifies that `PATH` wins over the default install directories. */
    @Test
    fun locatorPrefersPath() {
        val fromPath = Path.of("path", "uv")
        val locator = UvExecutableLocator(pathLookup = { fromPath }, homeDirectory = temporaryFolder.root.toPath(), isWindows = false)

        assertEquals(fromPath, locator.locate())
    }

    /** Verifies the `~/.local/bin` fallback and the Windows executable name. */
    @Test
    fun locatorFallsBackToDefaultInstallDirectory() {
        val home = temporaryFolder.root.toPath()
        val posixUv = createExecutable(home.resolve(".local").resolve("bin").resolve("uv"))
        val windowsUv = createExecutable(home.resolve(".local").resolve("bin").resolve("uv.exe"))

        assertEquals(posixUv, UvExecutableLocator(pathLookup = { null }, homeDirectory = home, isWindows = false).locate())
        assertEquals(windowsUv, UvExecutableLocator(pathLookup = { null }, homeDirectory = home, isWindows = true).locate())
    }

    /** Verifies that the locator returns `null` when uv is nowhere to be found. */
    @Test
    fun locatorReturnsNullWhenUvIsMissing() {
        assertNull(UvExecutableLocator(pathLookup = { null }, homeDirectory = temporaryFolder.root.toPath(), isWindows = false).locate())
        assertNull(UvExecutableLocator(pathLookup = { null }, homeDirectory = null, isWindows = false).locate())
    }

    private fun createProject(pyproject: String?, name: String = "project"): Path {
        val project = temporaryFolder.root.toPath().resolve(name).createDirectories()
        pyproject?.let { project.resolve("pyproject.toml").writeText(it) }
        return project
    }

    private fun createVenv(venv: Path, pyvenvConfig: String): Path {
        venv.createDirectories()
        venv.resolve("pyvenv.cfg").writeText(pyvenvConfig)
        return venv.resolve("bin").resolve("python")
    }

    private fun createExecutable(file: Path): Path {
        file.parent.createDirectories()
        Files.createFile(file)
        file.toFile().setExecutable(true)
        return file
    }
}
