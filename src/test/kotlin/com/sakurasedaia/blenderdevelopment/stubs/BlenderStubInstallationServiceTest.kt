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
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.Project
import com.intellij.openapi.projectRoots.ProjectJdkTable
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jetbrains.python.sdk.PythonSdkType
import com.sakurasedaia.blenderdevelopment.state.ProjectConfig
import kotlinx.coroutines.runBlocking

/** Tests ordered linting-stub replacement through an isolated package installer. */
class BlenderStubInstallationServiceTest : BasePlatformTestCase() {
    private lateinit var config: ProjectConfig
    private lateinit var installer: FakePackageInstaller
    private lateinit var service: BlenderStubInstallationService

    override fun runInDispatchThread(): Boolean = false

    /** Initializes clean project state and a deterministic installer fake. */
    override fun setUp() {
        super.setUp()
        config = ProjectConfig.getInstance(project)
        config.loadState(ProjectConfig.ProjectState())
        installer = FakePackageInstaller()
        service = BlenderStubInstallationService(project).withPackageInstaller(installer)
    }

    /** Verifies install-first replacement: install, list, remove the stale package, then repair the target. */
    fun testChangedVersionInstallsTargetBeforeRemovingPreviousPackage() = runBlocking {
        config.setInstalledStubRequirement("fake-bpy-module-4.2")
        installer.installed += listOf("fake-bpy-module-4-2", "fake-bpy-module-4-5")

        val status = service.replaceForChangedVersion(module, testSdk(), "4.5")

        assertEquals(BlenderStubOperationStatus.UPDATED, status)
        assertEquals(
            listOf("install:fake-bpy-module-4.5", "list", "uninstall:fake-bpy-module-4-2", "reinstall:fake-bpy-module-4.5"),
            installer.operations,
        )
        assertEquals("fake-bpy-module-4.5", config.getInstalledStubRequirement())
    }

    /** Verifies that a registry override replaces the previous version-specific package. */
    fun testRegistryOverrideReplacesPreviousRequirement() = runBlocking {
        config.setInstalledStubRequirement("fake-bpy-module-4.5")
        installer.installed += listOf("fake-bpy-module-4-5")

        val status = service.replaceForChangedVersion(module, testSdk(), "5.2")

        assertEquals(BlenderStubOperationStatus.UPDATED, status)
        assertEquals(
            listOf("install:fake-bpy-module-latest", "list", "uninstall:fake-bpy-module-4-5", "reinstall:fake-bpy-module-latest"),
            installer.operations,
        )
        assertEquals("fake-bpy-module-latest", config.getInstalledStubRequirement())
    }

    /** Verifies that a target absent from the registry leaves the previous package untouched. */
    fun testUnknownTargetDoesNotUninstallPreviousRequirement() = runBlocking {
        config.setInstalledStubRequirement("fake-bpy-module-4.5")

        val status = service.replaceForChangedVersion(module, testSdk(), "9.9")

        assertEquals(BlenderStubOperationStatus.UNSUPPORTED, status)
        assertTrue(installer.operations.isEmpty())
        assertEquals("fake-bpy-module-4.5", config.getInstalledStubRequirement())
    }

    /** Verifies that a failed install keeps the previous package and the recorded requirement. */
    fun testFailedInstallKeepsPreviousPackageAndRecordedRequirement() = runBlocking {
        config.setInstalledStubRequirement("fake-bpy-module-4.2")
        installer.installed += listOf("fake-bpy-module-4-2")
        installer.failInstallation = true

        val status = service.replaceForChangedVersion(module, testSdk(), "4.5")

        assertEquals(BlenderStubOperationStatus.FAILED, status)
        assertEquals(listOf("install:fake-bpy-module-4.5"), installer.operations)
        assertEquals("fake-bpy-module-4.2", config.getInstalledStubRequirement())
    }

    /** Verifies that stub packages the plugin never recorded are removed, and unrelated packages are kept. */
    fun testUntrackedStalePackagesAreRemoved() = runBlocking {
        installer.installed += listOf("fake-bpy-module", "fake_bpy_module_4.2", "fake-bpy-module-4-5", "six", "fake-bpy-modules")

        val status = service.replaceForChangedVersion(module, testSdk(), "4.5")

        assertEquals(BlenderStubOperationStatus.UPDATED, status)
        assertEquals(
            listOf(
                "install:fake-bpy-module-4.5",
                "list",
                "uninstall:fake-bpy-module",
                "uninstall:fake_bpy_module_4.2",
                "reinstall:fake-bpy-module-4.5",
            ),
            installer.operations,
        )
    }

    /** Verifies that uv-declared stale requirements are removed from metadata before the environment is cleaned. */
    fun testUvDeclaredStaleRequirementsAreRemovedFromMetadata() = runBlocking {
        installer.recordsInProjectMetadata = true
        installer.declared += listOf("fake-bpy-module-4-2>=20260730", "fake-bpy-module-4-5>=20260730", "pytest")
        installer.installed += listOf("fake-bpy-module-4-5")

        val status = service.replaceForChangedVersion(module, testSdk(), "4.5")

        assertEquals(BlenderStubOperationStatus.INSTALLED, status)
        assertEquals(
            listOf("install:fake-bpy-module-4.5", "declared", "metadata-remove:fake-bpy-module-4-2>=20260730", "list"),
            installer.operations,
        )
    }

    /** Verifies that differently spelled declarations of one stale package trigger a single metadata removal. */
    fun testDuplicateDeclaredSpellingsAreRemovedOnce() = runBlocking<Unit> {
        installer.recordsInProjectMetadata = true
        installer.declared += listOf("fake-bpy-module-4-2>=20260730", "fake_bpy_module_4.2", "pytest")

        val status = service.replaceForChangedVersion(module, testSdk(), "4.5")

        assertEquals(BlenderStubOperationStatus.INSTALLED, status)
        assertEquals(
            listOf("install:fake-bpy-module-4.5", "declared", "metadata-remove:fake-bpy-module-4-2>=20260730", "list"),
            installer.operations,
        )
    }

    /** Verifies that a failed listing keeps the target installed without removing anything. */
    fun testListFailureKeepsTargetInstalled() = runBlocking {
        installer.failList = true

        val status = service.replaceForChangedVersion(module, testSdk(), "4.5")

        assertEquals(BlenderStubOperationStatus.INSTALLED, status)
        assertEquals(listOf("install:fake-bpy-module-4.5", "list"), installer.operations)
        assertEquals("fake-bpy-module-4.5", config.getInstalledStubRequirement())
    }

    /** Verifies that a failed stale uninstall still repairs the target and reports a non-fatal result. */
    fun testStaleUninstallFailureStillRepairsTarget() = runBlocking {
        installer.installed += listOf("fake-bpy-module-4-2")
        installer.failUninstall = true

        val status = service.replaceForChangedVersion(module, testSdk(), "4.5")

        assertEquals(BlenderStubOperationStatus.UPDATED, status)
        assertEquals(
            listOf("install:fake-bpy-module-4.5", "list", "uninstall:fake-bpy-module-4-2", "reinstall:fake-bpy-module-4.5"),
            installer.operations,
        )
    }

    /** Verifies that a failed repair is reported as a failure, because shared stub files may be missing. */
    fun testRepairFailureReportsFailure() = runBlocking {
        installer.installed += listOf("fake-bpy-module-4-2")
        installer.failReinstall = true

        val status = service.replaceForChangedVersion(module, testSdk(), "4.5")

        assertEquals(BlenderStubOperationStatus.FAILED, status)
        assertEquals("fake-bpy-module-4.5", config.getInstalledStubRequirement())
    }

    /** Verifies that initial and repeated requests safely use the exact same requirement. */
    fun testRepeatedInstallationIsSafe() = runBlocking {
        val sdk = testSdk()
        installer.installed += listOf("fake-bpy-module-4-2")
        assertEquals(
            BlenderStubOperationStatus.INSTALLED,
            service.installForGeneratedProject(module, sdk, "4.2"),
        )
        assertEquals(
            BlenderStubOperationStatus.INSTALLED,
            service.installForGeneratedProject(module, sdk, "4.2.19"),
        )

        assertEquals(
            listOf("install:fake-bpy-module-4.2", "list", "install:fake-bpy-module-4.2", "list"),
            installer.operations,
        )
    }

    /** Verifies that package-manager failure is reported without throwing into project generation. */
    fun testInstallationFailureReturnsNonfatalStatus() = runBlocking {
        installer.failInstallation = true

        val status = service.installForGeneratedProject(module, testSdk(), "4.5")

        assertEquals(BlenderStubOperationStatus.FAILED, status)
        assertEquals("", config.getInstalledStubRequirement())
    }

    /** Verifies that a Python version mismatch warns without blocking installation. */
    fun testPythonVersionMismatchDoesNotBlockInstallation() = runBlocking {
        val sdk = testSdk()
        val modificator = sdk.sdkModificator
        modificator.versionString = "Python 3.14.0"
        edtWriteAction { modificator.commitChanges() }
        assertEquals("Python 3.14.0", sdk.versionString)

        val status = service.installForGeneratedProject(module, sdk, "4.2")

        assertEquals(BlenderStubOperationStatus.INSTALLED, status)
        assertEquals(listOf("install:fake-bpy-module-4.2", "list"), installer.operations)
        assertEquals("fake-bpy-module-4.2", config.getInstalledStubRequirement())
    }

    /** Creates a lightweight Python SDK for installer-boundary tests. */
    fun testSdk(): Sdk = ProjectJdkTable.getInstance().createSdk("Blender stub test SDK", PythonSdkType.getInstance())

    /** Records package operations and simulates an environment with configurable installed and declared packages. */
    private class FakePackageInstaller : BlenderPythonPackageInstaller {
        val operations = mutableListOf<String>()
        val installed = mutableListOf<String>()
        val declared = mutableListOf<String>()
        var recordsInProjectMetadata = false
        var failInstallation = false
        var failList = false
        var failUninstall = false
        var failReinstall = false

        /** Records an installation request. */
        override suspend fun installDevelopmentPackage(
            project: Project,
            module: Module,
            sdk: Sdk,
            requirement: String,
        ): BlenderPackageOperationResult {
            operations += "install:$requirement"
            if (failInstallation) return BlenderPackageOperationResult.Failure("Simulated installation failure")
            return BlenderPackageOperationResult.Success(recordedInProjectMetadata = recordsInProjectMetadata)
        }

        /** Records a listing request and returns the simulated environment. */
        override suspend fun listInstalledPackages(project: Project, sdk: Sdk): BlenderPackageListResult {
            operations += "list"
            if (failList) return BlenderPackageListResult.Failure("Simulated listing failure")
            return BlenderPackageListResult.Success(installed.toList())
        }

        /** Records a declared-package request and returns the simulated metadata. */
        override suspend fun listDeclaredDevelopmentPackages(project: Project, sdk: Sdk): BlenderPackageListResult {
            operations += "declared"
            return BlenderPackageListResult.Success(declared.toList())
        }

        /** Records a metadata removal request. */
        override suspend fun removeFromProjectMetadata(project: Project, sdk: Sdk, requirement: String): BlenderPackageOperationResult {
            operations += "metadata-remove:$requirement"
            return BlenderPackageOperationResult.Success(recordedInProjectMetadata = true)
        }

        /** Records an environment uninstall request. */
        override suspend fun uninstallPackage(project: Project, sdk: Sdk, name: String): BlenderPackageOperationResult {
            operations += "uninstall:$name"
            if (failUninstall) return BlenderPackageOperationResult.Failure("Simulated uninstall failure")
            return BlenderPackageOperationResult.Success()
        }

        /** Records a reinstall request. */
        override suspend fun reinstallPackage(project: Project, sdk: Sdk, requirement: String): BlenderPackageOperationResult {
            operations += "reinstall:$requirement"
            if (failReinstall) return BlenderPackageOperationResult.Failure("Simulated reinstall failure")
            return BlenderPackageOperationResult.Success()
        }
    }
}
