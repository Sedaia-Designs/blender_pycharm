/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

import com.intellij.openapi.vfs.limits.FileSizeLimit
import com.intellij.psi.SingleRootFileViewProvider
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/** Tests that the registered `.pyi` file size limit lets the platform parse large Blender API stubs. */
class PyiStubFileSizeLimitTest : BasePlatformTestCase() {
    private val largestKnownBpyStubBytes = 4_462_127L

    /** Verifies that the extension raises the `.pyi` limit to at least the configured value. */
    fun testPyiIntellisenseLimitIsRaised() {
        assertTrue(FileSizeLimit.getIntellisenseLimit("pyi") >= PyiStubFileSizeLimit.INTELLISENSE_LIMIT_BYTES)
    }

    /** Verifies that other extensions keep the platform default limit. */
    fun testOtherExtensionsKeepDefaultLimit() {
        assertEquals(FileSizeLimit.getDefaultIntellisenseLimit(), FileSizeLimit.getIntellisenseLimit("py"))
        assertEquals(FileSizeLimit.getDefaultIntellisenseLimit(), FileSizeLimit.getIntellisenseLimit(null))
    }

    /** Verifies that matching is exact, so an upper-case extension is not raised. */
    fun testExtensionMatchingIsCaseSensitive() {
        assertEquals(FileSizeLimit.getDefaultIntellisenseLimit(), FileSizeLimit.getIntellisenseLimit("PYI"))
    }

    /** Verifies that the largest known bpy stub is parsed instead of being treated as plain text. */
    fun testLargestKnownBpyStubIsNotTooLargeForIntelligence() {
        assertTrue(largestKnownBpyStubBytes > FileSizeLimit.getDefaultIntellisenseLimit())
        assertFalse(SingleRootFileViewProvider.isTooLargeForIntelligence(LightVirtualFile("__init__.pyi"), largestKnownBpyStubBytes))
    }

    /** Verifies that `.py` files of the same size are still subject to the default limit. */
    fun testLargePythonSourceStaysTooLargeForIntelligence() {
        assertTrue(SingleRootFileViewProvider.isTooLargeForIntelligence(LightVirtualFile("module.py"), largestKnownBpyStubBytes))
    }

    /** Verifies the upper boundary: a stub over the configured limit is still too large. */
    fun testStubAboveConfiguredLimitIsTooLargeForIntelligence() {
        val overLimit = PyiStubFileSizeLimit.INTELLISENSE_LIMIT_BYTES.toLong() + 1
        assertTrue(SingleRootFileViewProvider.isTooLargeForIntelligence(LightVirtualFile("__init__.pyi"), overLimit))
    }
}
