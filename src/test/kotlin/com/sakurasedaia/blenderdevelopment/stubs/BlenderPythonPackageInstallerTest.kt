/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.sakurasedaia.blenderdevelopment.stubs

import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.projectRoots.ProjectJdkTable
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jetbrains.python.sdk.PythonSdkType
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.runBlocking

internal class BlenderPythonPackageInstallerTest : BasePlatformTestCase() {
    private val interpreterPath = Path.of("test", "venv", "bin", "python")
    private val uvExecutable = Path.of("tools", "uv")
    private val projectDirectory = Path.of("test")

    override fun runInDispatchThread(): Boolean = false

    fun testInstallUsesSelectedInterpreterAndPip() = runBlocking {
        val executor = RecordingCommandExecutor()
        val installer = installerFor(executor, pipEnvironment())

        val result = installer.installDevelopmentPackage(project, module, testSdk(), "fake-bpy-module-4.5")

        assertEquals(BlenderPackageOperationResult.Success(recordedInProjectMetadata = false), result)
        assertEquals(interpreterPath, executor.executable)
        assertEquals(
            listOf("-m", "pip", "--disable-pip-version-check", "install", "fake-bpy-module-4.5"),
            executor.arguments,
        )
    }

    fun testUninstallIsIdempotentPipRequest() = runBlocking {
        val executor = RecordingCommandExecutor()
        val installer = installerFor(executor, pipEnvironment())

        val result = installer.uninstallPackage(project, testSdk(), "fake-bpy-module-4.2")

        assertEquals(BlenderPackageOperationResult.Success(), result)
        assertEquals(
            listOf("-m", "pip", "--disable-pip-version-check", "uninstall", "--yes", "fake-bpy-module-4.2"),
            executor.arguments,
        )
    }

    fun testUvProjectInstallUsesUvAddAndRecordsMetadata() = runBlocking {
        val executor = RecordingCommandExecutor()
        val installer = installerFor(executor, uvEnvironment(projectDirectory = projectDirectory))

        val result = installer.installDevelopmentPackage(project, module, testSdk(), "fake-bpy-module-4.2")

        assertEquals(BlenderPackageOperationResult.Success(recordedInProjectMetadata = true), result)
        assertEquals(uvExecutable, executor.executable)
        assertEquals(listOf("add", "--dev", "--project", projectDirectory.toString(), "fake-bpy-module-4.2"), executor.arguments)
    }

    /** Verifies that environment uninstalls in a uv project use `uv pip`, never an exact-syncing project command. */
    fun testUvProjectUninstallUsesUvPipNotProjectSync() = runBlocking {
        val executor = RecordingCommandExecutor()
        val installer = installerFor(executor, uvEnvironment(projectDirectory = projectDirectory))

        installer.uninstallPackage(project, testSdk(), "fake-bpy-module-4.2")

        assertEquals(listOf("pip", "uninstall", "--python", interpreterPath.toString(), "fake-bpy-module-4.2"), executor.arguments)
    }

    /** Verifies that metadata removal passes `--no-sync`, so uv does not remove undeclared user packages. */
    fun testUvProjectMetadataRemovalUsesNoSync() = runBlocking {
        val executor = RecordingCommandExecutor()
        val refresher = RecordingRefresher()
        val installer = installerFor(executor, uvEnvironment(projectDirectory = projectDirectory), refresher)

        val result = installer.removeFromProjectMetadata(project, testSdk(), "fake-bpy-module-4-2")

        assertEquals(BlenderPackageOperationResult.Success(recordedInProjectMetadata = true), result)
        assertEquals(
            listOf("remove", "--dev", "--no-sync", "--project", projectDirectory.toString(), "fake-bpy-module-4-2"),
            executor.arguments,
        )
        assertEquals(0, refresher.calls)
    }

    /** Verifies that metadata removal is a no-op outside uv projects. */
    fun testMetadataRemovalOutsideUvProjectRunsNothing() = runBlocking {
        val executor = RecordingCommandExecutor()
        val installer = installerFor(executor, uvEnvironment(projectDirectory = null))

        val result = installer.removeFromProjectMetadata(project, testSdk(), "fake-bpy-module-4.2")

        assertEquals(BlenderPackageOperationResult.Success(), result)
        assertNull(executor.executable)
    }

    /** Verifies the uv listing command and freeze-output parsing. */
    fun testUvListUsesFreezeFormat() = runBlocking {
        val executor = RecordingCommandExecutor(result = PythonPackageCommandResult(0, "fake-bpy-module-4-2==20260730\nsix==1.17.0\n", ""))
        val installer = installerFor(executor, uvEnvironment(projectDirectory = projectDirectory))

        val result = installer.listInstalledPackages(project, testSdk())

        assertEquals(BlenderPackageListResult.Success(listOf("fake-bpy-module-4-2", "six")), result)
        assertEquals(listOf("pip", "list", "--python", interpreterPath.toString(), "--format", "freeze"), executor.arguments)
    }

    /** Verifies the pip listing command and that a failed listing is reported. */
    fun testPipListFailureIsReported() = runBlocking {
        val executor = RecordingCommandExecutor(result = PythonPackageCommandResult(1, "", "No module named pip"))
        val installer = installerFor(executor, pipEnvironment())

        val result = installer.listInstalledPackages(project, testSdk())

        assertEquals(BlenderPackageListResult.Failure("No module named pip"), result)
        assertEquals(listOf("-m", "pip", "--disable-pip-version-check", "list", "--format", "freeze"), executor.arguments)
    }

    /** Verifies reinstall commands skip dependencies for both tools. */
    fun testReinstallSkipsDependencies() = runBlocking {
        val uvExecutor = RecordingCommandExecutor()
        installerFor(uvExecutor, uvEnvironment(projectDirectory = projectDirectory))
            .reinstallPackage(project, testSdk(), "fake-bpy-module-4.5")
        assertEquals(
            listOf("pip", "install", "--reinstall", "--no-deps", "--python", interpreterPath.toString(), "fake-bpy-module-4.5"),
            uvExecutor.arguments,
        )

        val pipExecutor = RecordingCommandExecutor()
        installerFor(pipExecutor, pipEnvironment()).reinstallPackage(project, testSdk(), "fake-bpy-module-4.5")
        assertEquals(
            listOf("-m", "pip", "--disable-pip-version-check", "install", "--force-reinstall", "--no-deps", "fake-bpy-module-4.5"),
            pipExecutor.arguments,
        )
    }

    /** Verifies that declared requirements are read from the uv project's pyproject.toml on disk. */
    fun testDeclaredPackagesAreReadFromUvProjectFile() = runBlocking {
        val directory = Files.createTempDirectory("blender-stub-declared")
        try {
            Files.writeString(
                directory.resolve("pyproject.toml"),
                "[project]\nname = \"sample\"\n\n[dependency-groups]\ndev = [\n    \"fake-bpy-module-4-2>=20260730\",\n    \"pytest\",\n]\n",
            )
            val installer = installerFor(RecordingCommandExecutor(), uvEnvironment(projectDirectory = directory))

            val result = installer.listDeclaredDevelopmentPackages(project, testSdk())

            assertEquals(BlenderPackageListResult.Success(listOf("fake-bpy-module-4-2>=20260730", "pytest")), result)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    /** Verifies that non-uv environments report no declared packages, because the plugin edits that file itself. */
    fun testDeclaredPackagesAreEmptyOutsideUvProject() = runBlocking {
        val result = installerFor(RecordingCommandExecutor(), pipEnvironment()).listDeclaredDevelopmentPackages(project, testSdk())

        assertEquals(BlenderPackageListResult.Success(emptyList<String>()), result)
    }

    /** Verifies that freeze parsing skips editable, comment and blank lines. */
    fun testFreezeParsingSkipsNonRequirementLines() {
        assertEquals(
            listOf("fake-bpy-module", "six"),
            PythonPackageCommandPlanner.parseFreezeOutput("# comment\n\nfake-bpy-module==20261210\r\n-e /work/pkg\nsix==1.17.0"),
        )
    }

    fun testUvEnvironmentWithoutProjectUsesUvPip() = runBlocking {
        val executor = RecordingCommandExecutor()
        val installer = installerFor(executor, uvEnvironment(projectDirectory = null))

        val result = installer.installDevelopmentPackage(project, module, testSdk(), "fake-bpy-module-4.2")

        assertEquals(BlenderPackageOperationResult.Success(recordedInProjectMetadata = false), result)
        assertEquals(uvExecutable, executor.executable)
        assertEquals(listOf("pip", "install", "--python", interpreterPath.toString(), "fake-bpy-module-4.2"), executor.arguments)
    }

    fun testUvEnvironmentWithoutProjectUninstallUsesUvPip() = runBlocking {
        val executor = RecordingCommandExecutor()
        val installer = installerFor(executor, uvEnvironment(projectDirectory = null))

        installer.uninstallPackage(project, testSdk(), "fake-bpy-module-4.2")

        assertEquals(listOf("pip", "uninstall", "--python", interpreterPath.toString(), "fake-bpy-module-4.2"), executor.arguments)
    }

    fun testMissingUvExecutableFailsWithoutRunningAnyCommand() = runBlocking {
        val executor = RecordingCommandExecutor()
        val refresher = RecordingRefresher()
        val installer = installerFor(executor, uvEnvironment(projectDirectory = projectDirectory, uv = null), refresher)

        val result = installer.installDevelopmentPackage(project, module, testSdk(), "fake-bpy-module-4.2")

        assertTrue(result is BlenderPackageOperationResult.Failure)
        assertTrue((result as BlenderPackageOperationResult.Failure).message.contains(interpreterPath.toString()))
        assertNull(executor.executable)
        assertEquals(0, refresher.calls)
    }

    fun testSuccessRefreshesSdkRoots() = runBlocking {
        val refresher = RecordingRefresher()
        val installer = installerFor(RecordingCommandExecutor(), pipEnvironment(), refresher)

        installer.installDevelopmentPackage(project, module, testSdk(), "fake-bpy-module-4.2")

        assertEquals(1, refresher.calls)
    }

    fun testNonZeroExitUsesStandardErrorAsFailureDiagnostic() = runBlocking {
        val executor =
            RecordingCommandExecutor(
                result =
                    PythonPackageCommandResult(
                        exitCode = 1,
                        standardOutput = "ignored output",
                        standardError = "package installation failed",
                    )
            )
        val refresher = RecordingRefresher()
        val installer = installerFor(executor, pipEnvironment(), refresher)

        val result = installer.installDevelopmentPackage(project, module, testSdk(), "fake-bpy-module-4.5")

        assertEquals(
            BlenderPackageOperationResult.Failure("package installation failed"),
            result,
        )
        assertEquals(0, refresher.calls)
    }

    fun testMissingInterpreterReturnsFailureWithoutExecutingCommand() = runBlocking {
        val executor = RecordingCommandExecutor()
        val installer = installerFor(executor, pipEnvironment())
        val sdk = ProjectJdkTable.getInstance().createSdk("Missing interpreter SDK", PythonSdkType.getInstance())

        val result = installer.installDevelopmentPackage(project, module, sdk, "fake-bpy-module-4.5")

        assertTrue(result is BlenderPackageOperationResult.Failure)
        assertNull(executor.executable)
    }

    private fun installerFor(
        executor: RecordingCommandExecutor,
        environment: BlenderStubPythonEnvironment,
        refresher: SdkRootsRefresher = RecordingRefresher(),
    ) = PlatformBlenderPythonPackageInstaller(executor, { _, _ -> environment }, refresher)

    private fun pipEnvironment() =
        BlenderStubPythonEnvironment(interpreterPath, isUvVirtualEnvironment = false, uvExecutable = null, uvProjectDirectory = null)

    private fun uvEnvironment(projectDirectory: Path?, uv: Path? = uvExecutable) =
        BlenderStubPythonEnvironment(
            interpreterPath,
            isUvVirtualEnvironment = true,
            uvExecutable = uv,
            uvProjectDirectory = projectDirectory,
        )

    fun testSdk(): Sdk {
        val sdk = ProjectJdkTable.getInstance().createSdk("Package installer test SDK", PythonSdkType.getInstance())
        WriteAction.runAndWait<RuntimeException> {
            sdk.sdkModificator.apply {
                homePath = interpreterPath.toString()
                commitChanges()
            }
        }
        return sdk
    }

    private class RecordingCommandExecutor(private val result: PythonPackageCommandResult = PythonPackageCommandResult(0, "", "")) :
        PythonPackageCommandExecutor {
        var executable: Path? = null
        var arguments: List<String> = emptyList()

        override suspend fun execute(executable: Path, arguments: List<String>): PythonPackageCommandResult {
            this.executable = executable
            this.arguments = arguments
            return result
        }
    }

    private class RecordingRefresher : SdkRootsRefresher {
        var calls = 0

        override fun refresh(sdk: Sdk) {
            calls++
        }
    }
}
