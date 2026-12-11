/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

/** Outcome of comparing a project interpreter's Python version with the Python bundled by the target Blender. */
sealed interface BlenderStubPythonVersionComparison {
    /** Both versions are known and share the same major.minor. */
    data object Match : BlenderStubPythonVersionComparison

    /**
     * Both versions are known and their major.minor values differ.
     *
     * @property sdkMajorMinor interpreter Python version in `major.minor` form.
     * @property blenderMajorMinor Blender-bundled Python version in `major.minor` form.
     */
    data class Mismatch(val sdkMajorMinor: String, val blenderMajorMinor: String) : BlenderStubPythonVersionComparison

    /** At least one version is missing or unparsable, so no judgment is made. */
    data object Unknown : BlenderStubPythonVersionComparison
}

/** Compares Python versions by major.minor only, because patch releases do not change the language or stdlib surface. */
object BlenderStubPythonVersionCheck {
    private val majorMinorPattern = Regex("""(\d+)\.(\d+)""")

    /**
     * Compares an SDK version string with the target Blender's Python version.
     *
     * @param sdkVersionString SDK version as reported by the platform, for example `Python 3.11.7`; `null` when unknown.
     * @param blenderPythonVersion Blender-bundled Python version, for example `3.11.7`; `null` when the Blender release has no mapping.
     * @return comparison result; [BlenderStubPythonVersionComparison.Unknown] when either side cannot be parsed.
     */
    fun compare(sdkVersionString: String?, blenderPythonVersion: String?): BlenderStubPythonVersionComparison {
        val sdkMajorMinor = extractMajorMinor(sdkVersionString) ?: return BlenderStubPythonVersionComparison.Unknown
        val blenderMajorMinor = extractMajorMinor(blenderPythonVersion) ?: return BlenderStubPythonVersionComparison.Unknown
        return if (sdkMajorMinor == blenderMajorMinor) {
            BlenderStubPythonVersionComparison.Match
        } else {
            BlenderStubPythonVersionComparison.Mismatch(sdkMajorMinor, blenderMajorMinor)
        }
    }

    /**
     * Extracts the first `major.minor` pair from a version string, normalizing leading zeros.
     *
     * @param version raw version text.
     * @return `major.minor`, or `null` when no such pair exists.
     */
    internal fun extractMajorMinor(version: String?): String? {
        val match = version?.let(majorMinorPattern::find) ?: return null
        val (major, minor) = match.destructured
        return "${major.toInt()}.${minor.toInt()}"
    }
}
