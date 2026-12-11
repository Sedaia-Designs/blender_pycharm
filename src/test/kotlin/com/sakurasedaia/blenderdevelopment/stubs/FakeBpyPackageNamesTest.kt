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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests spelling-independent recognition of `fake-bpy-module` distributions. */
class FakeBpyPackageNamesTest {
    /** Verifies PEP 503 normalization of case and separator runs. */
    @Test
    fun normalizesCaseAndSeparators() {
        assertEquals("fake-bpy-module-4-2", FakeBpyPackageNames.normalize("Fake_BPY.Module-4.2"))
        assertEquals("fake-bpy-module-4-2", FakeBpyPackageNames.normalize("fake--bpy__module..4.2"))
    }

    /** Verifies that extras, specifiers and markers are stripped from requirements. */
    @Test
    fun extractsRequirementName() {
        assertEquals("fake-bpy-module-4-5", FakeBpyPackageNames.requirementName("fake-bpy-module-4-5>=20260730"))
        assertEquals("black", FakeBpyPackageNames.requirementName("black[d]>=26.5.1"))
        assertEquals("pkg", FakeBpyPackageNames.requirementName("pkg ; python_version < '3.12'"))
        assertEquals("fake-bpy-module", FakeBpyPackageNames.requirementName("fake-bpy-module==20260730"))
    }

    /** Verifies recognition of the bare, versioned and override packages in any spelling. */
    @Test
    fun recognizesStubPackages() {
        assertTrue(FakeBpyPackageNames.isStubPackage("fake-bpy-module"))
        assertTrue(FakeBpyPackageNames.isStubPackage("fake-bpy-module-4.2"))
        assertTrue(FakeBpyPackageNames.isStubPackage("fake_bpy_module_4_5"))
        assertTrue(FakeBpyPackageNames.isStubPackage("fake-bpy-module-latest==20261210"))
    }

    /** Verifies that unrelated and prefix-sharing names are not treated as stub packages. */
    @Test
    fun rejectsOtherPackages() {
        assertFalse(FakeBpyPackageNames.isStubPackage("fake-bpy-modules"))
        assertFalse(FakeBpyPackageNames.isStubPackage("fake-bpy"))
        assertFalse(FakeBpyPackageNames.isStubPackage("bpy"))
        assertFalse(FakeBpyPackageNames.isStubPackage(""))
    }

    /** Verifies same-distribution comparison across tool spellings. */
    @Test
    fun comparesAcrossSpellings() {
        assertTrue(FakeBpyPackageNames.isSamePackage("fake-bpy-module-4.2", "fake-bpy-module-4-2"))
        assertTrue(FakeBpyPackageNames.isSamePackage("fake-bpy-module-4.5", "fake_bpy_module_4_5>=20260730"))
        assertFalse(FakeBpyPackageNames.isSamePackage("fake-bpy-module-4.2", "fake-bpy-module-4.5"))
    }
}
