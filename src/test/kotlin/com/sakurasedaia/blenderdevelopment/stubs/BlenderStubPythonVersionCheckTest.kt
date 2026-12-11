/*
 * Copyright (C) 2026 Sakura Sedaia
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.sakurasedaia.blenderdevelopment.stubs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tests major.minor comparison between an SDK and the target Blender's Python. */
class BlenderStubPythonVersionCheckTest {
    /** Verifies that differing patch releases still count as a match. */
    @Test
    fun matchingMajorMinorIgnoresPatch() {
        assertEquals(
            BlenderStubPythonVersionComparison.Match,
            BlenderStubPythonVersionCheck.compare("Python 3.11.9", "3.11.7"),
        )
    }

    /** Verifies that a different minor version is reported with both values. */
    @Test
    fun differentMinorIsMismatch() {
        assertEquals(
            BlenderStubPythonVersionComparison.Mismatch(sdkMajorMinor = "3.14", blenderMajorMinor = "3.11"),
            BlenderStubPythonVersionCheck.compare("Python 3.14.0", "3.11.7"),
        )
    }

    /** Verifies that a minor of 1 is not confused with 10+ by string prefix comparison. */
    @Test
    fun singleAndDoubleDigitMinorsAreDistinct() {
        assertEquals(
            BlenderStubPythonVersionComparison.Mismatch(sdkMajorMinor = "3.1", blenderMajorMinor = "3.11"),
            BlenderStubPythonVersionCheck.compare("Python 3.1.4", "3.11.7"),
        )
    }

    /** Verifies that an unmapped Blender release produces no judgment. */
    @Test
    fun unknownBlenderPythonIsUnknown() {
        assertEquals(BlenderStubPythonVersionComparison.Unknown, BlenderStubPythonVersionCheck.compare("Python 3.11.7", null))
        assertEquals(BlenderStubPythonVersionComparison.Unknown, BlenderStubPythonVersionCheck.compare("Python 3.11.7", ""))
    }

    /** Verifies that a missing or unparsable SDK version produces no judgment. */
    @Test
    fun unparsableSdkVersionIsUnknown() {
        assertEquals(BlenderStubPythonVersionComparison.Unknown, BlenderStubPythonVersionCheck.compare(null, "3.11.7"))
        assertEquals(BlenderStubPythonVersionComparison.Unknown, BlenderStubPythonVersionCheck.compare("", "3.11.7"))
        assertEquals(BlenderStubPythonVersionComparison.Unknown, BlenderStubPythonVersionCheck.compare("Python", "3.11.7"))
        assertEquals(BlenderStubPythonVersionComparison.Unknown, BlenderStubPythonVersionCheck.compare("Python 3", "3.11.7"))
    }

    /** Verifies extraction from pre-release and decorated version strings. */
    @Test
    fun extractsMajorMinorFromDecoratedVersions() {
        assertEquals("3.14", BlenderStubPythonVersionCheck.extractMajorMinor("Python 3.14.0rc1"))
        assertEquals("3.13", BlenderStubPythonVersionCheck.extractMajorMinor("3.13"))
        assertEquals("3.9", BlenderStubPythonVersionCheck.extractMajorMinor("Python 3.09.1"))
        assertNull(BlenderStubPythonVersionCheck.extractMajorMinor("not a version"))
    }
}
