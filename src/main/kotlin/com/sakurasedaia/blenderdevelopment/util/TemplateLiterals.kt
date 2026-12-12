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

/**
 * Escapes [value] for use between the double quotes of a TOML basic string, such as `name = "$name"` in a file template.
 *
 * Backslashes, double quotes, and control characters are escaped as the TOML 1.0 specification requires; every other character,
 * including non-ASCII text, is kept as is. The surrounding quotes are not added, because the template supplies them.
 *
 * @param value raw user-entered text.
 * @return the escaped string content, without surrounding quotes.
 */
fun toTomlBasicStringContent(value: String): String =
    escapeQuotedString(value, quote = '"') { character ->
        when (character) {
            '\b' -> "\\b"
            '\u000C' -> "\\f"
            else -> "\\u%04X".format(character.code)
        }
    }

/**
 * Serializes [values] as a single-line TOML array of basic strings, such as `["Mesh", "UV \"Tools\""]`.
 *
 * @param values raw user-entered entries.
 * @return a complete TOML array literal, including brackets and quotes.
 */
fun toTomlStringArray(values: List<String>): String =
    values.joinToString(prefix = "[", postfix = "]", separator = ", ") { "\"${toTomlBasicStringContent(it)}\"" }

/**
 * Escapes [value] for use between the double quotes of a Python string literal, such as `"name": "$name"` in a file template.
 *
 * @param value raw user-entered text.
 * @return the escaped string content, without surrounding quotes.
 */
fun toPythonDoubleQuotedStringContent(value: String): String =
    escapeQuotedString(value, quote = '"', escapeControl = ::toPythonHexEscape)

/**
 * Escapes [value] for use between the single quotes of a Python string literal, such as `Path('$includeDirLiteral')` in a file
 * template.
 *
 * @param value raw text, such as a file system path.
 * @return the escaped string content, without surrounding quotes.
 */
fun toPythonSingleQuotedStringContent(value: String): String =
    escapeQuotedString(value, quote = '\'', escapeControl = ::toPythonHexEscape)

/** Formats a control character as a Python `\xNN` escape. */
private fun toPythonHexEscape(character: Char): String = "\\x%02X".format(character.code)

/**
 * Escapes the characters that TOML basic strings and Python string literals treat the same way: backslashes, the enclosing [quote],
 * and newline, carriage return, and tab. The remaining control characters are delegated to [escapeControl].
 *
 * @param value raw text.
 * @param quote quote character that encloses the literal in the template.
 * @param escapeControl formats a control character that has no shared short escape.
 * @return the escaped text.
 */
private inline fun escapeQuotedString(value: String, quote: Char, escapeControl: (Char) -> String): String {
    val builder = StringBuilder(value.length + 8)
    value.forEach { character ->
        when {
            character == '\\' -> builder.append("\\\\")
            character == quote -> builder.append('\\').append(quote)
            character == '\n' -> builder.append("\\n")
            character == '\r' -> builder.append("\\r")
            character == '\t' -> builder.append("\\t")
            character.isControlCharacter() -> builder.append(escapeControl(character))
            else -> builder.append(character)
        }
    }
    return builder.toString()
}

/** Returns whether this character is in the C0 control range or is DEL, which neither TOML nor Python accept raw in a string. */
private fun Char.isControlCharacter(): Boolean = this < ' ' || this == '\u007F'
