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
import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.edtWriteAction
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.Project
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.jetbrains.python.errorProcessing.MessageError
import com.jetbrains.python.errorProcessing.PyResult
import com.sakurasedaia.blenderdevelopment.lib.BlenderVersions
import com.sakurasedaia.blenderdevelopment.lib.ErrorTypes
import com.sakurasedaia.blenderdevelopment.logging.PluginLogger
import com.sakurasedaia.blenderdevelopment.run.BlenderExtensionBuildOperation
import com.sakurasedaia.blenderdevelopment.run.BlenderExtensionBuildRunConfiguration
import com.sakurasedaia.blenderdevelopment.run.BlenderLaunchRunConfiguration
import com.sakurasedaia.blenderdevelopment.run.blenderConfigurationType
import com.sakurasedaia.blenderdevelopment.state.ProjectConfig
import com.sakurasedaia.blenderdevelopment.stubs.BlenderStubRequirementResolver
import com.sakurasedaia.blenderdevelopment.ui.MessageBundle
import com.sakurasedaia.blenderdevelopment.util.PluginResources
import com.sakurasedaia.blenderdevelopment.util.toPythonDoubleQuotedStringContent
import com.sakurasedaia.blenderdevelopment.util.toTomlBasicStringContent
import com.sakurasedaia.blenderdevelopment.util.toTomlStringArray
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.annotations.Nls
import org.jetbrains.jps.model.java.JavaSourceRootType

/** Immutable configuration payload consumed by [BlenderProjectGenerator]. */
data class BlenderExtensionManifest(
    // Base Project Info
    val name: String,
    val author: String,
    val path: String,
    val description: String,
    val extensionVersion: String,

    // Blender Environment
    val blenderVersion: String,
    val projectType: String,

    // Blender Manifest Mandatory Settings
    val extensionId: String,
    val projectLicense: String,
    val minBlenderVersion: String,
    val maxBlenderVersion: String,

    // Blender Manifest Optional Settings
    val website: String,
    val tags: List<String>,

    // Permissions
    val filesPermission: String,
    val networkPermission: String,
    val clipboardPermission: String,
    val cameraPermission: String,
    val microphonePermission: String,

    // Project Setup
    val addExampleCode: Boolean,
    val isGitInitialized: Boolean,
    val nestSourceInSrc: Boolean,
    val installBlenderApiStubs: Boolean = true,
)

/**
 * The `BlenderProjectGenerator` class is the core logic and distribution center of the new project wizard. Its primary purpose is to create
 * the new project directory based on the user provided input, and the BlenderExtensionManifest data class passed to it by the
 * NewProjectWizard. On top of handling the project creation, the generator functions below the main `generate` function can be called after
 * project creation
 */
class BlenderProjectGenerator(private val data: BlenderExtensionManifest) {
    /**
     * Generates Blender scaffolding in the module and directory selected by PyCharm.
     *
     * @param module module being initialized.
     * @param baseDir project root directory.
     * @param sdk Python SDK assigned to the module by PyCharm.
     * @return successful generation result, or a localized failure PyCharm can report.
     */
    suspend fun generateNewProject(module: Module, baseDir: VirtualFile, sdk: Sdk): PyResult<Unit> {
        val project = module.project
        val logger = PluginLogger.getInstance(project)
        logger.log("Creating new project for ${data.name} at ${baseDir.path} with SDK ${sdk.name}")

        val sourceDirectory =
            when (data.nestSourceInSrc) {
                true -> "src"
                false -> "."
            }

        return try {
            edtWriteAction {
                val sourceDir =
                    when (data.nestSourceInSrc) {
                        true -> baseDir.findChild("src") ?: baseDir.createChildDirectory(this, "src")
                        false -> baseDir
                    }
                addSourceRoot(module, baseDir, sourceDir)

                // Necessary Components for a Blender Project
                if (data.projectType != PROJECT_TYPE_ADD_ON) generateManifest(project, sourceDir)
                generateMainScript(project, sourceDir)

                // Package metadata must exist before later phases install development dependencies.
                generatePyproject(project, baseDir)

                // Repository Extras
                if (data.isGitInitialized) {
                    logger.log("Initializing Git instance")
                    generateGitIgnore(project, baseDir)
                    generateReadme(project, baseDir)
                }
                generateLicense(project, baseDir)

                VfsUtil.markDirtyAndRefresh(false, true, true, baseDir)
            }

            ProjectConfig.getInstance(project).apply {
                setAddonSymlinkName(data.extensionId)
                setSourceFolder("$sourceDirectory/")
            }

            // Run configurations need no write lock; the EDT keeps the Run toolbar selection update on the UI thread.
            withContext(Dispatchers.EDT) {
                val runManager = RunManager.getInstance(project)
                val configType = blenderConfigurationType()

                generateRunConfigTemplate<BlenderLaunchRunConfiguration>(
                    runManager,
                    configType.launchFactory,
                    MessageBundle.message("ui.project.wizard.run.configuration.launch.name"),
                    selected = true,
                )

                if (data.projectType != PROJECT_TYPE_ADD_ON) {
                    generateRunConfigTemplate<BlenderExtensionBuildRunConfiguration>(
                        runManager,
                        configType.buildFactory,
                        MessageBundle.message("ui.project.wizard.run.configuration.build.name"),
                    ) {
                        operation = BlenderExtensionBuildOperation.BUILD
                    }

                    generateRunConfigTemplate<BlenderExtensionBuildRunConfiguration>(
                        runManager,
                        configType.buildFactory,
                        MessageBundle.message("ui.project.wizard.run.configuration.validate.name"),
                    ) {
                        operation = BlenderExtensionBuildOperation.VALIDATE
                    }
                }
            }

            logger.log("Project generation complete")
            PyResult.success(Unit)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            logger.warn(ErrorTypes.PROJECT_GENERATION_FAILED.format(data.name, baseDir.path), exception)

            @Suppress("UnstableApiUsage")
            PyResult.failure(
                MessageError(
                    MessageBundle.message(
                        "ui.project.wizard.error.project.generation.failed",
                        exception.message ?: exception.javaClass.simpleName,
                    )
                )
            )
        }
    }

    /**
     * Marks the generated source directory on the module supplied by PyCharm.
     *
     * @param module generated Python module.
     * @param baseDir project root used to locate the matching content entry.
     * @param sourceDir generated source directory.
     */
    private fun addSourceRoot(module: Module, baseDir: VirtualFile, sourceDir: VirtualFile) {
        val model = ModuleRootManager.getInstance(module).modifiableModel
        try {
            val contentEntry =
                model.contentEntries.find { entry ->
                    entry.file == baseDir || entry.file?.let { VfsUtil.isAncestor(it, baseDir, false) } == true
                }
                    ?: throw IllegalStateException(
                        MessageBundle.message("ui.project.wizard.error.project.module.content.root.missing", baseDir.path)
                    )

            contentEntry.addSourceFolder(sourceDir, JavaSourceRootType.SOURCE)
            model.commit()
        } finally {
            if (!model.isDisposed) {
                model.dispose()
            }
        }
    }

    /**
     * Creates `pyproject.toml` from the internal file template.
     *
     * @param project active project context.
     * @param baseDir project root directory.
     */
    private fun generatePyproject(project: Project, baseDir: VirtualFile) {
        PluginResources.createFromTemplate(
            project,
            name = "pyproject.toml",
            template = "Pyproject",
            destination = baseDir,
            internal = true,
            // Values land inside TOML basic strings, so each one is escaped for that format.
            Pair("name", toTomlBasicStringContent(data.name)),
            Pair("version", toTomlBasicStringContent(data.extensionVersion)),
            Pair("python", toTomlBasicStringContent(BlenderVersions.getPythonVersion(data.blenderVersion).orEmpty())),
            Pair("license", toTomlBasicStringContent(data.projectLicense)),
            Pair(
                "stubRequirement",
                if (data.installBlenderApiStubs) {
                    toTomlBasicStringContent(BlenderStubRequirementResolver.resolve(data.blenderVersion).orEmpty())
                } else {
                    ""
                },
            ),
        )
    }

    /**
     * Creates `blender_manifest.toml` from wizard configuration values.
     *
     * @param project active project context.
     * @param baseDir output directory for the manifest file.
     */
    private fun generateManifest(project: Project, baseDir: VirtualFile) {
        // Every value lands inside a TOML basic string, so blank values become "" for the Velocity checks and the rest are escaped.
        fun String?.toml(): String = if (this.isNullOrBlank()) "" else toTomlBasicStringContent(this)

        // Convert Extension to 'add-on', since the type key in the blender_manifest expects "add-on" or "theme", not extension.
        val projectType =
            when (data.projectType) {
                PROJECT_TYPE_EXTENSION -> "add-on"
                PROJECT_TYPE_THEME -> "theme"
                else -> ""
            }
        // Blender rejects an empty tagline, so a blank description falls back to a type-based default such as "A Blender add-on".
        val tagline =
            data.description.takeUnless { it.isNullOrBlank() }
                ?: MessageBundle.message("ui.project.wizard.manifest.default.tagline", projectType)

        PluginResources.createFromTemplate(
            project = project,
            name = "blender_manifest.toml",
            template = "BlenderManifest",
            destination = baseDir,
            internal = true,

            // Base Info
            "extensionId" to data.extensionId.toml(),
            "extensionVersion" to data.extensionVersion.toml(),
            "name" to data.name.toml(),
            "tagline" to tagline.toml(),
            "author" to data.author.toml(),
            "extensionType" to projectType.toml(),

            // Mandatory & Optional Blender Settings
            "website" to data.website.toml(),
            "tags" to toTomlStringArray(data.tags),
            "minBlenderVersion" to data.minBlenderVersion.toml(),
            "maxBlendVersion" to data.maxBlenderVersion.toml(),
            "license" to data.projectLicense.toml(),

            // Permissions (Mapped from textFields)
            "network" to data.networkPermission.toml(),
            "files" to data.filesPermission.toml(),
            "clipboard" to data.clipboardPermission.toml(),
            "camera" to data.cameraPermission.toml(),
            "microphone" to data.microphonePermission.toml(),
        )
    }

    /**
     * Creates the initial add-on `__init__.py` script from template.
     *
     * @param project active project context.
     * @param baseDir output directory for the script.
     */
    private fun generateMainScript(project: Project, baseDir: VirtualFile) {
        // Metadata lands inside Python double-quoted strings, so blank values become "" and the rest are escaped.
        fun String?.python(): String = if (this.isNullOrBlank()) "" else toPythonDoubleQuotedStringContent(this)

        PluginResources.createFromTemplate(
            project = project,
            name = "__init__.py",
            template = "NewProjectMainScript", // Ensure this matches your plugin.xml registration
            destination = baseDir,
            internal = true,

            // Flags for the #if blocks
            "newProject" to "true", // Usually true for a new wizard project
            "exampleCode" to data.addExampleCode.toString(),

            // Metadata
            "name" to data.name.python(),
            "author" to data.author.python(),
            "version" to data.extensionVersion.python(),
            "blenderVersion" to data.minBlenderVersion.python(),
            "description" to data.description.python(),
        )
    }

    /**
     * Creates the `.gitignore` template file.
     *
     * @param project active project context.
     * @param baseDir project root directory.
     */
    private fun generateGitIgnore(project: Project, baseDir: VirtualFile) {
        PluginResources.createFromTemplate(
            project,
            name = ".gitignore",
            template = "GitIgnore",
            destination = baseDir,
            internal = true,
        )
    }

    /**
     * Creates a GPLv3 license file from template.
     *
     * @param project active project context.
     * @param baseDir project root directory.
     */
    private fun generateLicense(project: Project, baseDir: VirtualFile) {
        PluginResources.createFromTemplate(
            project,
            name = "LICENSE",
            template = "GplLicenseV3",
            destination = baseDir,
            internal = true,
        )
    }

    /**
     * Creates `README.md` from template.
     *
     * @param project active project context.
     * @param baseDir project root directory.
     */
    private fun generateReadme(project: Project, baseDir: VirtualFile) {
        // Helper for normalizing nullable strings.
        fun String?.valOrEmpty(): String = if (this.isNullOrBlank()) "" else this
        PluginResources.createFromTemplate(
            project,
            name = "README.md",
            template = "README",
            destination = baseDir,
            internal = true,

            // Metadata
            "name" to data.name.valOrEmpty(),
            "description" to data.description.valOrEmpty(),
            "blenderVersion" to data.blenderVersion.valOrEmpty(),
        )
    }

    /**
     * Creates, configures, and registers one run configuration from [factory].
     *
     * The configuration starts from the factory's template, so factory defaults and user-edited templates apply before [configure] runs.
     *
     * @param T concrete run configuration class that [factory] produces.
     * @param runManager run manager of the generated project.
     * @param factory factory that creates the configuration.
     * @param name localized display name of the configuration.
     * @param selected whether the configuration becomes the active one in the Run toolbar.
     * @param configure applies project-specific options to the new configuration.
     * @return the registered configuration settings.
     * @throws IllegalStateException if [factory] does not produce a [T].
     */
    internal inline fun <reified T : RunConfiguration> generateRunConfigTemplate(
        runManager: RunManager,
        factory: ConfigurationFactory,
        name: @Nls String,
        selected: Boolean = false,
        configure: T.() -> Unit = {},
    ): RunnerAndConfigurationSettings {
        val settings = runManager.createConfiguration(name, factory)
        val configuration =
            settings.configuration as? T
                ?: throw ErrorTypes.RUN_CONFIGURATION_MISMATCH.createException(
                    factory.id,
                    settings.configuration.javaClass.simpleName,
                    T::class.java.simpleName,
                )
        configuration.configure()
        runManager.addConfiguration(settings)
        if (selected) runManager.selectedConfiguration = settings
        return settings
    }

    companion object {
        const val PROJECT_TYPE_EXTENSION: String = "extension"
        const val PROJECT_TYPE_ADD_ON: String = "add-on"
        const val PROJECT_TYPE_THEME: String = "theme"
    }
}
