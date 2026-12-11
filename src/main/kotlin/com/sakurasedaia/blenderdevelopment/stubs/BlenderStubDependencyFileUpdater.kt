/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil

internal object BlenderStubDependencyFileUpdater {
    private val dependencyGroupHeaderPattern = Regex("(?m)^\\[dependency-groups][ \\t]*$")
    private val tableHeaderPattern = Regex("(?m)^\\[[^\\r\\n]+][ \\t]*$")
    private val devGroupPattern = Regex("(?ms)^dev[ \\t]*=[ \\t]*\\[(.*?)](?=[ \\t]*(?:\\r?$|\\z))")
    private val quotedRequirementPattern = Regex("[\"']([^\"']+)[\"']")

    fun update(project: Project, targetRequirement: String) {
        val projectDirectory = project.basePath?.let(LocalFileSystem.getInstance()::findFileByPath) ?: return
        val pyprojectFile = projectDirectory.findChild("pyproject.toml") ?: return
        VfsUtil.saveText(pyprojectFile, updateContent(VfsUtil.loadText(pyprojectFile), targetRequirement))
    }

    /**
     * Returns every requirement listed in `[dependency-groups] dev`, merging duplicate `dev` entries.
     *
     * @param content `pyproject.toml` text.
     * @return requirements in declaration order, without duplicates; empty when the group is absent.
     */
    fun devGroupRequirements(content: String): List<String> {
        val dependencyGroupHeader = dependencyGroupHeaderPattern.find(content) ?: return emptyList()
        val sectionStart = dependencyGroupHeader.range.last + 1
        val sectionEnd = tableHeaderPattern.find(content, sectionStart)?.range?.first ?: content.length
        return requirementsIn(devGroupPattern.findAll(content.substring(sectionStart, sectionEnd)).toList())
    }

    private fun requirementsIn(devGroups: List<MatchResult>): List<String> =
        devGroups
            .asSequence()
            .flatMap { match -> quotedRequirementPattern.findAll(match.groupValues[1]) }
            .map { it.groupValues[1] }
            .distinct()
            .toList()

    fun updateContent(content: String, targetRequirement: String): String {
        val dependencyGroupHeader = dependencyGroupHeaderPattern.find(content)
        if (dependencyGroupHeader != null) {
            val sectionStart = dependencyGroupHeader.range.last + 1
            val sectionEnd = tableHeaderPattern.find(content, sectionStart)?.range?.first ?: content.length
            val section = content.substring(sectionStart, sectionEnd)
            val existingDevGroups = devGroupPattern.findAll(section).toList()
            if (existingDevGroups.isNotEmpty()) {
                val retainedRequirements = requirementsIn(existingDevGroups).filterNot(FakeBpyPackageNames::isStubPackage)
                val requirements =
                    (listOf(targetRequirement) + retainedRequirements).joinToString(", ") { requirement -> "\"$requirement\"" }
                val updatedSection = StringBuilder(section)
                existingDevGroups.asReversed().forEachIndexed { reversedIndex, match ->
                    val replacement = if (reversedIndex == existingDevGroups.lastIndex) "dev = [$requirements]" else ""
                    updatedSection.replace(match.range.first, match.range.last + 1, replacement)
                }
                return content.replaceRange(sectionStart, sectionEnd, updatedSection.toString())
            }

            return content.substring(0, sectionStart) + "\ndev = [\"$targetRequirement\"]" + content.substring(sectionStart)
        }

        return content.trimEnd() + "\n\n[dependency-groups]\ndev = [\"$targetRequirement\"]\n"
    }
}
