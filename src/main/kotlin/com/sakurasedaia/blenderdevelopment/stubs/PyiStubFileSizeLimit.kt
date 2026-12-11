/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

import com.intellij.openapi.vfs.limits.ExtensionSizeLimitInfo
import com.intellij.openapi.vfs.limits.FileSizeLimit

/**
 * Raises the IntelliSense file size limit for `.pyi` stub files so the platform parses large Blender API stubs.
 *
 * `fake-bpy-module` ships `bpy-stubs/types/__init__.pyi`, which is larger than the platform's default 2500 KB limit. Files over the
 * limit are indexed as plain text, so `bpy.types` and everything typed by it silently loses completion and inspections. The
 * platform only uses this value when it is larger than the user's configured default, so a user-raised limit still wins.
 */
internal class PyiStubFileSizeLimit : FileSizeLimit {
    override val acceptableExtensions: List<String> = listOf(PYI_EXTENSION)

    override fun getLimits(): ExtensionSizeLimitInfo = ExtensionSizeLimitInfo(intellijSense = INTELLISENSE_LIMIT_BYTES)

    internal companion object {
        const val PYI_EXTENSION = "pyi"

        /** Covers the largest stub in `fake-bpy-module` 20261210 (4358 KB) with headroom for future Blender releases. */
        const val INTELLISENSE_LIMIT_KILOBYTES = 11_000

        const val INTELLISENSE_LIMIT_BYTES = INTELLISENSE_LIMIT_KILOBYTES * 1024
    }
}
