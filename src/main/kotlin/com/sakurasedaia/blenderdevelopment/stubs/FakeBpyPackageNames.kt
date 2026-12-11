/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

/**
 * Recognizes `fake-bpy-module` distributions regardless of spelling.
 *
 * Python package names compare after PEP 503 normalization: lowercase, with runs of `-`, `_` and `.` collapsed to `-`. Tools report the
 * same distribution differently (`fake-bpy-module-4.2` in METADATA, `fake-bpy-module-4-2` from `uv pip list` and `uv add`), so every
 * comparison goes through [normalize].
 */
internal object FakeBpyPackageNames {
    private const val BASE_NAME = "fake-bpy-module"
    private val separatorRun = Regex("[-_.]+")
    private val nameTerminator = Regex("[\\s\\[<>=!~;@(]")

    /**
     * Normalizes a distribution name per PEP 503.
     *
     * @param name raw distribution name.
     * @return normalized name.
     */
    fun normalize(name: String): String = name.trim().lowercase().replace(separatorRun, "-")

    /**
     * Extracts the distribution name from a requirement such as `fake-bpy-module-4-5>=20260730`.
     *
     * @param requirement PEP 508 requirement text.
     * @return the name part, without extras, version specifiers or markers.
     */
    fun requirementName(requirement: String): String = requirement.trim().split(nameTerminator, limit = 2).first()

    /**
     * Returns whether a requirement or distribution name refers to any `fake-bpy-module` package, including the bare rolling one.
     *
     * @param requirement requirement text or distribution name.
     * @return `true` for `fake-bpy-module` and `fake-bpy-module-*` in any spelling.
     */
    fun isStubPackage(requirement: String): Boolean {
        val name = normalize(requirementName(requirement))
        return name == BASE_NAME || name.startsWith("$BASE_NAME-")
    }

    /**
     * Returns whether two requirements or names refer to the same distribution.
     *
     * @param first requirement text or distribution name.
     * @param second requirement text or distribution name.
     * @return `true` when the normalized names are equal.
     */
    fun isSamePackage(first: String, second: String): Boolean =
        normalize(requirementName(first)) == normalize(requirementName(second))
}
