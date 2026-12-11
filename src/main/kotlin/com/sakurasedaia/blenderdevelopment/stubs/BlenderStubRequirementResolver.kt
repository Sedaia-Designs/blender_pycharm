/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

import com.sakurasedaia.blenderdevelopment.lib.BlenderVersions

/** Resolves Blender releases to the linting package declared by the version registry. */
object BlenderStubRequirementResolver {
    /**
     * Resolves a Blender major/minor or full version to the package requirement in the version registry, honoring its `fakeBpy`
     * override.
     *
     * @param blenderVersion selected Blender version.
     * @return exact package requirement, or `null` when the release has no configured mapping.
     */
    fun resolve(blenderVersion: String): String? = BlenderVersions.getFakeBpyPackageName(blenderVersion)
}
