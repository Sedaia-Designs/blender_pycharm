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

package com.sakurasedaia.blenderdevelopment.util

import dev.eav.tomlkt.Toml
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Test

class TemplateLiteralsTest {
    @Serializable
    private data class Sample(val value: String, val values: List<String>)

    @Test
    fun `plain text is unchanged`() {
        assertEquals("My Extension 1.0", toTomlBasicStringContent("My Extension 1.0"))
        assertEquals("My Extension 1.0", toPythonDoubleQuotedStringContent("My Extension 1.0"))
    }

    @Test
    fun `quotes and backslashes are escaped for TOML`() {
        assertEquals("say \\\"hi\\\" C:\\\\tmp", toTomlBasicStringContent("say \"hi\" C:\\tmp"))
    }

    @Test
    fun `control characters use TOML escapes`() {
        assertEquals("a\\nb\\rc\\td\\be\\ff\\u0000g\\u007F", toTomlBasicStringContent("a\nb\rc\td\be\u000Cf\u0000g\u007F"))
    }

    @Test
    fun `unicode text is kept as is`() {
        assertEquals("ブレンダー 🎨 é", toTomlBasicStringContent("ブレンダー 🎨 é"))
        assertEquals("ブレンダー 🎨 é", toPythonDoubleQuotedStringContent("ブレンダー 🎨 é"))
    }

    @Test
    fun `empty input yields empty output and an empty array`() {
        assertEquals("", toTomlBasicStringContent(""))
        assertEquals("[]", toTomlStringArray(emptyList()))
    }

    @Test
    fun `array entries are quoted and escaped`() {
        assertEquals("[\"Mesh\", \"UV \\\"Tools\\\"\"]", toTomlStringArray(listOf("Mesh", "UV \"Tools\"")))
    }

    @Test
    fun `escaped TOML round-trips through a parser`() {
        val hostile = "q\"uote \\ back\nline\ttab \u0001 ブ 🎨 \\u0041 '''"
        val tags = listOf("a\"b", "c\\d", "e]f, \"g\"", "ブレンダー")
        val document = "value = \"${toTomlBasicStringContent(hostile)}\"\nvalues = ${toTomlStringArray(tags)}\n"

        val parsed = Toml.decodeFromString<Sample>(document)

        assertEquals(hostile, parsed.value)
        assertEquals(tags, parsed.values)
    }

    @Test
    fun `quotes backslashes and control characters are escaped for Python`() {
        assertEquals(
            "say \\\"hi\\\" C:\\\\tmp\\n\\r\\t\\x00\\x7F 'ok'",
            toPythonDoubleQuotedStringContent("say \"hi\" C:\\tmp\n\r\t\u0000\u007F 'ok'"),
        )
    }

    @Test
    fun `only single quotes are escaped for single-quoted Python`() {
        assertEquals(
            "C:\\\\Users\\\\O\\'Brien \"x\"\\n\\x01",
            toPythonSingleQuotedStringContent("C:\\Users\\O'Brien \"x\"\n\u0001"),
        )
    }
}
