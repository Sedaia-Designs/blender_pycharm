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

package com.sakurasedaia.blenderdevelopment.process

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

class ExternalProcessBuilderTest : BasePlatformTestCase() {
    override fun runInDispatchThread(): Boolean = false

    fun testLaunchAndCaptureOutputReturnsFailureForMissingExecutable() {
        val result = ExternalProcessBuilder(project).launchAndCaptureOutput(command = "/path/that/does/not/exist/blender-runtime")

        assertNull(result.exitCode)
        assertFalse(result.cancelled)
        assertNotNull(result.failure)
        assertTrue(result.output.isEmpty())
        assertTrue(result.firstLine.isEmpty())
    }

    fun testFirstLineReturnsFirstLineFromOutput() {
        val result =
            ExternalProcessBuilder.ProcessExecutionResult(
                command = "blender",
                args = listOf("--version"),
                output = "Blender 4.5.8\nbuild hash: abc123",
                exitCode = 0,
                cancelled = false,
            )

        assertEquals("Blender 4.5.8", result.firstLine)
    }

    fun testLaunchAndCaptureOutputCompletesWithoutTerminationFlags() {
        val command = successfulCommand()

        val result =
            ExternalProcessBuilder(project)
                .launchAndCaptureOutput(
                    command = command.executable,
                    args = command.arguments,
                    timeout = Duration.ofSeconds(5),
                )

        assertEquals(0, result.exitCode)
        assertFalse(result.cancelled)
        assertFalse(result.timedOut)
        assertNull(result.failure)
    }

    fun testLaunchAndCaptureOutputTerminatesProcessAfterTimeout() {
        val command = sleepingCommand()
        val startedAtNanos = System.nanoTime()

        val result =
            ExternalProcessBuilder(project)
                .launchAndCaptureOutput(
                    command = command.executable,
                    args = command.arguments,
                    timeout = Duration.ofMillis(250),
                )

        val elapsed = Duration.ofNanos(System.nanoTime() - startedAtNanos)
        assertTrue("Timed-out process should return promptly", elapsed < Duration.ofSeconds(4))
        assertTrue(result.timedOut)
        assertFalse(result.cancelled)
        assertNull(result.failure)
    }

    fun testLaunchAndCaptureOutputTerminatesProcessAfterCancellation() {
        val command = sleepingCommand()
        val startedAtNanos = System.nanoTime()

        val result =
            ExternalProcessBuilder(project)
                .launchAndCaptureOutput(
                    command = command.executable,
                    args = command.arguments,
                    shouldCancel = { true },
                )

        val elapsed = Duration.ofNanos(System.nanoTime() - startedAtNanos)
        assertTrue("Cancelled process should return promptly", elapsed < Duration.ofSeconds(4))
        assertTrue(result.cancelled)
        assertFalse(result.timedOut)
        assertNull(result.failure)
    }

    fun testLaunchAndCaptureOutputRejectsNegativeTimeout() {
        assertThrows(IllegalArgumentException::class.java) {
            ExternalProcessBuilder(project)
                .launchAndCaptureOutput(
                    command = successfulCommand().executable,
                    timeout = Duration.ofMillis(-1),
                )
        }
    }

    fun testZeroTimeoutDisablesTimeout() {
        val command = successfulCommand()

        val result =
            ExternalProcessBuilder(project)
                .launchAndCaptureOutput(
                    command = command.executable,
                    args = command.arguments,
                    timeout = Duration.ZERO,
                )

        assertEquals(0, result.exitCode)
        assertFalse(result.cancelled)
        assertFalse(result.timedOut)
    }

    fun testLaunchAndCaptureOutputReturnsPartialOutputWhenGrandchildHoldsOutputOpen() {
        val helperDirectory = Files.createTempDirectory("inherited-output-helper")
        val helperSource = helperDirectory.resolve("InheritedOutputHelper.java")
        Files.writeString(helperSource, INHERITED_OUTPUT_HELPER_SOURCE)
        var grandchildPid: Long? = null

        try {
            val startedAtNanos = System.nanoTime()
            val result =
                ExternalProcessBuilder(project)
                    .launchAndCaptureOutput(
                        command = javaExecutable().toString(),
                        args = listOf(helperSource.toString(), "parent", helperSource.toString()),
                        timeout = Duration.ofSeconds(30),
                    )
            val elapsed = Duration.ofNanos(System.nanoTime() - startedAtNanos)
            grandchildPid = GRANDCHILD_PID_PATTERN.find(result.output)?.groupValues?.get(1)?.toLong()

            assertNotNull("Helper should report its grandchild before exiting: ${result.output}", grandchildPid)
            assertTrue(
                "Grandchild must still hold the pipe when output collection gives up",
                ProcessHandle.of(grandchildPid!!).map { it.isAlive }.orElse(false),
            )
            assertTrue("Output collection should be bounded, took $elapsed", elapsed < Duration.ofSeconds(25))
            assertTrue(result.output.contains("parent-output"))
            assertEquals(0, result.exitCode)
            assertFalse(result.timedOut)
            assertFalse(result.cancelled)
            assertNull(result.failure)
        } finally {
            grandchildPid?.let { pid -> ProcessHandle.of(pid).ifPresent { it.destroyForcibly() } }
            Files.deleteIfExists(helperSource)
            Files.deleteIfExists(helperDirectory)
        }
    }

    fun testBuildCommandStringRedactsSeparatedSecretValue() {
        val commandString =
            ExternalProcessBuilder.buildCommandString(
                "blender",
                listOf("--command", "extension", "repo-add", "--access-token", "s3cr3t", "--url", "https://example.org", "my_repo"),
            )

        assertEquals(
            "blender --command extension repo-add --access-token *** --url https://example.org my_repo",
            commandString,
        )
        assertFalse(commandString.contains("s3cr3t"))
    }

    fun testBuildCommandStringRedactsInlineSecretValue() {
        val commandString = ExternalProcessBuilder.buildCommandString("blender", listOf("--access-token=s3cr3t", "my_repo"))

        assertEquals("blender --access-token=*** my_repo", commandString)
    }

    fun testBuildCommandStringKeepsTrailingSecretFlagWithoutValue() {
        assertEquals("blender --access-token", ExternalProcessBuilder.buildCommandString("blender", listOf("--access-token")))
    }

    fun testBuildCommandStringLeavesNonSecretArgumentsUnchanged() {
        val args = listOf("--background", "--python", "script.py", "--access-tokens=not-a-secret-flag")

        assertEquals("blender ${args.joinToString(" ")}", ExternalProcessBuilder.buildCommandString("blender", args))
    }

    private fun successfulCommand(): TestCommand {
        return if (isWindows()) {
            TestCommand("cmd.exe", listOf("/c", "exit", "0"))
        } else {
            TestCommand("/bin/sh", listOf("-c", "exit 0"))
        }
    }

    private fun sleepingCommand(): TestCommand {
        return if (isWindows()) {
            TestCommand("cmd.exe", listOf("/c", "ping", "-n", "6", "127.0.0.1"))
        } else {
            TestCommand("/bin/sh", listOf("-c", "sleep 5"))
        }
    }

    private fun javaExecutable(): Path {
        val binary = if (isWindows()) "java.exe" else "java"
        return Path.of(System.getProperty("java.home"), "bin", binary)
    }

    private fun isWindows(): Boolean = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

    private data class TestCommand(
        val executable: String,
        val arguments: List<String>,
    )

    private companion object {
        val GRANDCHILD_PID_PATTERN = Regex("""grandchild-pid=(\d+)""")

        /**
         * Single-file Java program run as `java InheritedOutputHelper.java parent <source path>`. The parent prints a marker, starts the
         * same source in `grandchild` mode with stdout inherited, reports the grandchild PID, and exits immediately. The grandchild sleeps,
         * keeping the inherited output pipe open after the parent has ended.
         */
        val INHERITED_OUTPUT_HELPER_SOURCE =
            """
            import java.nio.file.Path;

            public class InheritedOutputHelper {
                public static void main(String[] args) throws Exception {
                    if (args[0].equals("grandchild")) {
                        Thread.sleep(60_000);
                        return;
                    }
                    System.out.println("parent-output");
                    String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
                    Process grandchild = new ProcessBuilder(java, args[1], "grandchild")
                        .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                        .redirectError(ProcessBuilder.Redirect.INHERIT)
                        .start();
                    System.out.println("grandchild-pid=" + grandchild.pid());
                    System.out.flush();
                }
            }
            """
                .trimIndent()
    }
}
