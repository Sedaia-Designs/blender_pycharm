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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.sakurasedaia.blenderdevelopment.wizard

import com.intellij.execution.RunManager
import com.intellij.execution.RunnerAndConfigurationSettings
import com.intellij.openapi.application.runWriteActionAndWait
import com.intellij.openapi.module.Module
import com.intellij.openapi.projectRoots.ProjectJdkTable
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.runInEdtAndGet
import com.intellij.testFramework.runInEdtAndWait
import com.jetbrains.python.Result
import com.jetbrains.python.sdk.PythonSdkType
import com.sakurasedaia.blenderdevelopment.lib.BlenderManifest
import com.sakurasedaia.blenderdevelopment.lib.ErrorTypes
import com.sakurasedaia.blenderdevelopment.run.BlenderExtensionBuildOperation
import com.sakurasedaia.blenderdevelopment.run.BlenderExtensionBuildRunConfiguration
import com.sakurasedaia.blenderdevelopment.run.BlenderLaunchRunConfiguration
import com.sakurasedaia.blenderdevelopment.run.blenderConfigurationType
import com.sakurasedaia.blenderdevelopment.state.ProjectConfig
import com.sakurasedaia.blenderdevelopment.ui.MessageBundle
import dev.eav.tomlkt.Toml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import org.jetbrains.jps.model.java.JavaSourceRootType

/** Reads only `[project].name` from a generated `pyproject.toml`. */
@Serializable
private data class PyprojectName(val project: Project) {
    /** The `[project]` table, reduced to its name. */
    @Serializable data class Project(val name: String)
}

/** Tests Blender scaffolding against the module and directory supplied by PyCharm. */
class BlenderProjectGeneratorTest : BasePlatformTestCase() {
    /** Runs suspendable generation from a worker thread so EDT write dispatch can complete. */
    override fun runInDispatchThread(): Boolean = false

    /** Removes generated run configurations, because the light test project is shared between tests. */
    override fun tearDown() {
        try {
            runInEdtAndWait {
                val runManager = RunManager.getInstance(project)
                runManager.allSettings.forEach(runManager::removeConfiguration)
            }
        } catch (exception: Throwable) {
            addSuppressedException(exception)
        } finally {
            super.tearDown()
        }
    }

    /** Verifies that generation writes the complete scaffold into the supplied module and directory. */
    fun testGenerationUsesSuppliedModuleAndCreatesProjectMetadata() {
        val baseDir = myFixture.tempDirFixture.findOrCreateDir("generated-project")
        addContentRoot(module, baseDir)

        val result = generate(module, baseDir, nestSourceInSrc = true)

        assertTrue(result is Result.Success)
        assertNotNull(baseDir.findFileByRelativePath("src/__init__.py"))
        assertNotNull(baseDir.findFileByRelativePath("src/blender_manifest.toml"))
        assertNotNull(baseDir.findChild("pyproject.toml"))
        assertTrue(VfsUtil.loadText(baseDir.findChild("pyproject.toml")!!).contains("\"fake-bpy-module-4.5\""))
        assertNotNull(baseDir.findChild("LICENSE"))
        assertEquals(
            listOf(baseDir.findChild("src")),
            ModuleRootManager.getInstance(module).getSourceRoots(JavaSourceRootType.SOURCE).toList(),
        )
        assertEquals("sample_project", ProjectConfig.getInstance(project).getAddonSymlinkName())
        assertEquals("src/", ProjectConfig.getInstance(project).getSourceFolder())
    }

    /** Verifies that the project root can itself be the extension source directory. */
    fun testGenerationWithoutNestedSourceUsesProjectRoot() {
        val baseDir = myFixture.tempDirFixture.findOrCreateDir("root-source-project")
        addContentRoot(module, baseDir)

        val result = generate(module, baseDir, nestSourceInSrc = false)

        assertTrue(result is Result.Success)
        assertNotNull(baseDir.findChild("__init__.py"))
        assertNotNull(baseDir.findChild("blender_manifest.toml"))
        assertNull(baseDir.findChild("src"))
        assertNotNull(baseDir.findChild("pyproject.toml"))
        assertTrue(ModuleRootManager.getInstance(module).getSourceRoots(JavaSourceRootType.SOURCE).contains(baseDir))
        assertEquals("./", ProjectConfig.getInstance(project).getSourceFolder())
    }

    /** Verifies that quotes, backslashes, control characters, and Unicode in user input still produce valid TOML and Python files. */
    fun testGenerationEscapesUserTextInManifestPyprojectAndMainScript() {
        val baseDir = myFixture.tempDirFixture.findOrCreateDir("escaped-project")
        addContentRoot(module, baseDir)
        val hostile = "Say \"hi\" C:\\tmp\nブレンダー 🎨"
        val tags = listOf("UV \"Tools\"", "back\\slash", "ブレンダー")
        val input =
            sampleManifest(baseDir, nestSourceInSrc = true)
                .copy(name = hostile, description = hostile, author = hostile, tags = tags, networkPermission = hostile)

        val result = runBlocking(Dispatchers.Default) { BlenderProjectGenerator(input).generateNewProject(module, baseDir, testSdk()) }

        assertTrue(result is Result.Success)
        val manifest = Toml {
            ignoreUnknownKeys = true
        }
            .decodeFromString<BlenderManifest>(VfsUtil.loadText(baseDir.findFileByRelativePath("src/blender_manifest.toml")!!))
        assertEquals(hostile, manifest.name)
        assertEquals(hostile, manifest.tagline)
        assertEquals(hostile, manifest.maintainer)
        assertEquals(tags, manifest.tags)
        assertEquals(hostile, manifest.permissions?.network)

        val pyproject = Toml {
            ignoreUnknownKeys = true
        }
            .decodeFromString<PyprojectName>(VfsUtil.loadText(baseDir.findChild("pyproject.toml")!!))
        assertEquals(hostile, pyproject.project.name)

        val mainScript = VfsUtil.loadText(baseDir.findFileByRelativePath("src/__init__.py")!!)
        assertTrue(mainScript.contains("\"name\" : \"Say \\\"hi\\\" C:\\\\tmp\\nブレンダー 🎨\","))
    }

    /** Verifies that a blank description produces a non-empty, type-based tagline, because Blender rejects an empty one. */
    fun testBlankDescriptionUsesProjectTypeTagline() {
        listOf(
                BlenderProjectGenerator.PROJECT_TYPE_EXTENSION to "A Blender add-on",
                BlenderProjectGenerator.PROJECT_TYPE_THEME to "A Blender theme",
            )
            .forEach { (projectType, expectedTagline) ->
                listOf("", "   ").forEach { blankDescription ->
                    val baseDir = myFixture.tempDirFixture.findOrCreateDir("tagline-$projectType-${blankDescription.length}")
                    addContentRoot(module, baseDir)
                    val input =
                        sampleManifest(baseDir, nestSourceInSrc = false, projectType = projectType).copy(description = blankDescription)

                    val result =
                        runBlocking(Dispatchers.Default) { BlenderProjectGenerator(input).generateNewProject(module, baseDir, testSdk()) }

                    assertTrue(result is Result.Success)
                    val manifest = Toml {
                        ignoreUnknownKeys = true
                    }
                        .decodeFromString<BlenderManifest>(VfsUtil.loadText(baseDir.findChild("blender_manifest.toml")!!))
                    assertEquals(expectedTagline, manifest.tagline)
                }
            }
    }

    /** Verifies that an extension project gets a selected launch configuration plus build and validate configurations. */
    fun testExtensionGenerationCreatesLaunchBuildAndValidateConfigurations() {
        val baseDir = myFixture.tempDirFixture.findOrCreateDir("run-config-extension")
        addContentRoot(module, baseDir)

        val result = generate(module, baseDir, nestSourceInSrc = true)

        assertTrue(result is Result.Success)
        val configType = blenderConfigurationType()
        val launch = settingsNamed("ui.project.wizard.run.configuration.launch.name")
        val build = settingsNamed("ui.project.wizard.run.configuration.build.name")
        val validate = settingsNamed("ui.project.wizard.run.configuration.validate.name")

        assertEquals(3, allGeneratedSettings().size)
        assertSame(configType.launchFactory, launch.factory)
        assertSame(configType.buildFactory, build.factory)
        assertSame(configType.buildFactory, validate.factory)
        assertTrue(launch.configuration is BlenderLaunchRunConfiguration)
        assertEquals(BlenderExtensionBuildOperation.BUILD, (build.configuration as BlenderExtensionBuildRunConfiguration).operation)
        assertEquals(BlenderExtensionBuildOperation.VALIDATE, (validate.configuration as BlenderExtensionBuildRunConfiguration).operation)
        assertSame(launch, runInEdtAndGet { RunManager.getInstance(project).selectedConfiguration })
    }

    /** Verifies that add-on projects, which have no extension manifest, only get the launch configuration. */
    fun testAddonGenerationCreatesOnlyLaunchConfiguration() {
        val baseDir = myFixture.tempDirFixture.findOrCreateDir("run-config-addon")
        addContentRoot(module, baseDir)

        val result = generate(module, baseDir, nestSourceInSrc = true, projectType = BlenderProjectGenerator.PROJECT_TYPE_ADD_ON)

        assertTrue(result is Result.Success)
        val launch = settingsNamed("ui.project.wizard.run.configuration.launch.name")
        assertEquals(listOf(launch), allGeneratedSettings())
        assertSame(launch, runInEdtAndGet { RunManager.getInstance(project).selectedConfiguration })
    }

    /** Verifies that the configure block runs after the factory template, keeping defaults it does not touch. */
    fun testRunConfigTemplateAppliesConfigureBlockOverFactoryDefaults() {
        val generator =
            BlenderProjectGenerator(sampleManifest(myFixture.tempDirFixture.findOrCreateDir("template"), nestSourceInSrc = true))

        val settings = runInEdtAndGet {
            generator.generateRunConfigTemplate<BlenderExtensionBuildRunConfiguration>(
                RunManager.getInstance(project),
                blenderConfigurationType().buildFactory,
                "Validate",
            ) {
                operation = BlenderExtensionBuildOperation.VALIDATE
            }
        }

        val configuration = settings.configuration as BlenderExtensionBuildRunConfiguration
        assertEquals(BlenderExtensionBuildOperation.VALIDATE, configuration.operation)
        assertEquals(".", configuration.outputDirectory)
        assertEquals(listOf(settings), allGeneratedSettings())
        assertNotSame(settings, runInEdtAndGet { RunManager.getInstance(project).selectedConfiguration })
    }

    /** Verifies that pairing a factory with the wrong configuration class fails with BL-408 and registers nothing. */
    fun testRunConfigTemplateRejectsMismatchedConfigurationType() {
        val generator =
            BlenderProjectGenerator(sampleManifest(myFixture.tempDirFixture.findOrCreateDir("mismatch"), nestSourceInSrc = true))
        val factory = blenderConfigurationType().buildFactory

        val exception = runInEdtAndGet {
            runCatching {
                generator.generateRunConfigTemplate<BlenderLaunchRunConfiguration>(RunManager.getInstance(project), factory, "Mismatch")
            }
                .exceptionOrNull()
        }

        assertTrue(exception is IllegalStateException)
        assertEquals(
            ErrorTypes.RUN_CONFIGURATION_MISMATCH.format(
                factory.id,
                BlenderExtensionBuildRunConfiguration::class.java.simpleName,
                BlenderLaunchRunConfiguration::class.java.simpleName,
            ),
            exception?.message,
        )
        assertEmpty(allGeneratedSettings())
    }

    /** Verifies that a missing content root is returned as a PyResult failure instead of being swallowed. */
    fun testMissingModuleContentRootReturnsFailure() {
        val baseDir = myFixture.tempDirFixture.findOrCreateDir("unowned-project")
        removeContentRoots(module)

        val result = generate(module, baseDir, nestSourceInSrc = true)

        assertTrue(result is Result.Failure)
        assertTrue(result.errorOrNull.toString().contains(baseDir.path))
        assertNotNull(baseDir.findChild("src"))
        assertNull(baseDir.findChild("pyproject.toml"))
    }

    /**
     * Returns every run configuration registered in the test project.
     *
     * @return registered run configuration settings.
     */
    private fun allGeneratedSettings(): List<RunnerAndConfigurationSettings> = runInEdtAndGet {
        RunManager.getInstance(project).allSettings
    }

    /**
     * Finds the single registered run configuration with the localized name behind [messageKey].
     *
     * @param messageKey MessageBundle key of the expected configuration name.
     * @return the matching run configuration settings.
     */
    private fun settingsNamed(messageKey: String): RunnerAndConfigurationSettings {
        val name = MessageBundle.message(messageKey)
        return allGeneratedSettings().singleOrNull { it.name == name }
            ?: throw AssertionError("Expected exactly one run configuration named `$name`")
    }

    /**
     * Removes content roots to exercise the generator's module-boundary failure path.
     *
     * @param generatedModule module to detach from its content roots.
     */
    private fun removeContentRoots(generatedModule: Module) {
        runWriteActionAndWait {
            val model = ModuleRootManager.getInstance(generatedModule).modifiableModel
            model.contentEntries.forEach(model::removeContentEntry)
            model.commit()
        }
    }

    /**
     * Adds the generated project directory as a module content root.
     *
     * @param generatedModule module receiving the content root.
     * @param baseDir generated project directory.
     */
    private fun addContentRoot(generatedModule: Module, baseDir: VirtualFile) {
        runWriteActionAndWait {
            val model = ModuleRootManager.getInstance(generatedModule).modifiableModel
            model.addContentEntry(baseDir)
            model.commit()
        }
    }

    /**
     * Runs generation with a minimal SDK and representative Blender manifest.
     *
     * @param generatedModule target module.
     * @param baseDir target project directory.
     * @param nestSourceInSrc whether to generate the extension under `src`.
     * @param projectType generated project type.
     * @return generation result.
     */
    private fun generate(
        generatedModule: Module,
        baseDir: VirtualFile,
        nestSourceInSrc: Boolean,
        projectType: String = BlenderProjectGenerator.PROJECT_TYPE_EXTENSION,
    ): Result<Unit, *> =
        runBlocking(Dispatchers.Default) {
            BlenderProjectGenerator(sampleManifest(baseDir, nestSourceInSrc, projectType))
                .generateNewProject(generatedModule, baseDir, testSdk())
        }

    /**
     * Creates an unregistered Python SDK for the generator contract.
     *
     * @return test Python SDK.
     */
    fun testSdk(): Sdk = ProjectJdkTable.getInstance().createSdk("Blender scaffolding test SDK", PythonSdkType.getInstance())

    /**
     * Creates representative generator input.
     *
     * @param baseDir generated project directory.
     * @param nestSourceInSrc whether to generate the extension under `src`.
     * @param projectType generated project type.
     * @return manifest used by the generator.
     */
    private fun sampleManifest(
        baseDir: VirtualFile,
        nestSourceInSrc: Boolean,
        projectType: String = BlenderProjectGenerator.PROJECT_TYPE_EXTENSION,
    ): BlenderExtensionManifest =
        BlenderExtensionManifest(
            name = "Sample Project",
            path = baseDir.path,
            description = "Generator integration test",
            extensionVersion = "1.0.0",
            isGitInitialized = false,
            blenderVersion = "4.5",
            addExampleCode = true,
            author = "Sakura",
            projectType = projectType,
            extensionId = "sample_project",
            projectLicense = "SPDX:GPL-3.0-or-later",
            minBlenderVersion = "4.5",
            maxBlenderVersion = "",
            website = "",
            tags = emptyList(),
            filesPermission = "",
            networkPermission = "",
            clipboardPermission = "",
            cameraPermission = "",
            microphonePermission = "",
            nestSourceInSrc = nestSourceInSrc,
        )
}
