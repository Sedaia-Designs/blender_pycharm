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

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.OSProcessHandler
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import com.sakurasedaia.blenderdevelopment.lib.ErrorTypes
import com.sakurasedaia.blenderdevelopment.logging.PluginLogger
import com.sakurasedaia.blenderdevelopment.util.SystemInfo
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class ExternalProcessBuilder(val project: Project) {
    private val logger = PluginLogger.getInstance(project)

    private enum class ProcessResult {
        COMPLETED,
        CANCELLED,
        TIMED_OUT,
    }

    data class ProcessExecutionResult(
        val command: String,
        val args: List<String>,
        val output: String,
        val exitCode: Int?,
        val cancelled: Boolean = false,
        val failure: Throwable? = null,
        val timedOut: Boolean = false,
    ) {
        val firstLine: String
            get() = output.lineSequence().firstOrNull().orEmpty()
    }

    /**
     * Launches a process synchronously and captures combined standard output and standard error.
     *
     * @param command executable path or command name to run.
     * @param args command arguments.
     * @param shouldCancel optional callback polled during execution; when it returns `true`, the process is terminated and the result is
     *   marked as cancelled.
     * @param internalBinary optional macOS app bundle binary name used when [command] points to an app bundle.
     * @param timeout optional maximum process runtime; `null` or [Duration.ZERO] disables the timeout.
     * @return captured process execution details including output, exit code, and cancellation state.
     */
    fun launchAndCaptureOutput(
        command: String,
        vararg args: String,
        shouldCancel: (() -> Boolean)? = null,
        internalBinary: String? = null,
        timeout: Duration? = null,
    ): ProcessExecutionResult {
        require(timeout == null || !timeout.isNegative) {
            "Timeout must be zero or greater"
        }

        // Normalize zero to the disabled-timeout representation.
        val actualTimeout = if (timeout == Duration.ZERO) null else timeout

        val argumentList = args.toMutableList()
        val processedCommand = prepareCommandForLaunch(command, argumentList, internalBinary)

        val result: ProcessExecutionResult =
            try {
                val process = ProcessBuilder(processedCommand, *argumentList.toTypedArray()).redirectErrorStream(true).start()
                // Bytes land in a shared buffer as they arrive so partial output survives an abandoned read.
                val outputBuffer = ByteArrayOutputStream()
                val outputFuture =
                    AppExecutorUtil.getAppExecutorService().submit {
                        process.inputStream.use { it.copyTo(outputBuffer) }
                    }

                try {
                    val processResult = waitForTermination(process, shouldCancel, actualTimeout)

                    if (processResult != ProcessResult.COMPLETED) {
                        killProcess(process)
                    }

                    val output = awaitOutput(process, outputFuture, outputBuffer, command, argumentList)
                    val exitCode = runCatching { process.exitValue() }.getOrNull()

                    logger.debug("Process `${buildCommandString(command, argumentList)}` finished with exit code $exitCode")

                    ProcessExecutionResult(
                        command = command,
                        args = argumentList,
                        exitCode = exitCode,
                        output = output,
                        cancelled = processResult == ProcessResult.CANCELLED,
                        timedOut = processResult == ProcessResult.TIMED_OUT,
                    )
                } catch (exception: InterruptedException) {
                    killProcess(process)
                    throw exception
                }
            } catch (exception: IOException) {
                logger.warn(ErrorTypes.PROCESS_EXECUTION_FAILED.format(buildCommandString(command, argumentList)), exception)
                ProcessExecutionResult(
                    command = command,
                    args = argumentList,
                    output = "",
                    exitCode = null,
                    failure = exception,
                )
            } catch (exception: InterruptedException) {
                logger.warn(ErrorTypes.PROCESS_EXECUTION_INTERRUPTED.format(buildCommandString(command, argumentList)), exception)
                Thread.currentThread().interrupt()
                ProcessExecutionResult(
                    command = command,
                    args = argumentList,
                    output = "",
                    exitCode = null,
                    cancelled = true,
                    failure = exception,
                )
            } catch (exception: ExecutionException) {
                logger.warn(ErrorTypes.PROCESS_EXECUTION_FAILED.format(buildCommandString(command, argumentList)), exception)
                ProcessExecutionResult(
                    command = command,
                    args = argumentList,
                    output = "",
                    exitCode = null,
                    failure = exception,
                )
            }
        return result
    }

    /**
     * Convenience overload of [launchAndCaptureOutput] that accepts a list of arguments.
     *
     * @param command executable path or command name to run.
     * @param args command arguments.
     * @param shouldCancel optional callback polled during execution to request cancellation.
     * @param internalBinary optional macOS app bundle binary name used when [command] points to an app bundle.
     * @param timeout optional maximum process runtime; `null` or [Duration.ZERO] disables the timeout.
     * @return captured process execution details including output, exit code, and cancellation state.
     */
    fun launchAndCaptureOutput(
        command: String,
        args: List<String>,
        shouldCancel: (() -> Boolean)? = null,
        internalBinary: String? = null,
        timeout: Duration? = null,
    ): ProcessExecutionResult {
        return launchAndCaptureOutput(
            command,
            *args.toTypedArray(),
            shouldCancel = shouldCancel,
            internalBinary = internalBinary,
            timeout = timeout,
        )
    }

    /**
     * Builds and starts an IDE-managed process handler for run/debug flows.
     *
     * @param command executable path or command name to run.
     * @param args command arguments.
     * @param workDirectory optional working directory for process execution.
     * @param internalBinary optional macOS app bundle binary name used when [command] points to an app bundle.
     * @return started [OSProcessHandler].
     */
    fun startProcessHandler(
        command: String,
        args: List<String> = emptyList(),
        workDirectory: String? = null,
        environment: Map<String, String> = emptyMap(),
        internalBinary: String? = null,
    ): OSProcessHandler {
        val argumentList = args.toMutableList()
        val processedCommand = prepareCommandForLaunch(command, argumentList, internalBinary)
        val commandLine = GeneralCommandLine(processedCommand).withWorkDirectory(workDirectory)
        commandLine.environment.putAll(environment)
        if (argumentList.isNotEmpty()) {
            commandLine.addParameters(argumentList)
        }
        return OSProcessHandler(commandLine)
    }

    /**
     * Waits for the termination of a specified process, with optional cancellation and timeout checks.
     *
     * @param process the process to monitor for termination.
     * @param shouldCancel an optional callback that determines whether the process should be cancelled. If the callback returns `true`, the
     *   process is terminated.
     * @param timeout an optional duration to wait for the process to complete.
     * @return the mode of termination, indicating whether the process completed normally, was cancelled, or timed out.
     */
    private fun waitForTermination(
        process: Process,
        shouldCancel: (() -> Boolean)?,
        timeout: Duration? = null,
    ): ProcessResult {
        val startedAtNanos = System.nanoTime()

        while (true) {
            if (process.waitFor(PROCESS_WAIT_INTERVAL_MS, TimeUnit.MILLISECONDS)) {
                return ProcessResult.COMPLETED
            }

            if (shouldCancel?.invoke() == true) {
                return ProcessResult.CANCELLED
            }

            val elapsed = Duration.ofNanos(System.nanoTime() - startedAtNanos)
            if (timeout != null && elapsed >= timeout) {
                return ProcessResult.TIMED_OUT
            }
        }
    }

    /**
     * Waits a bounded time for the output reader to reach end-of-stream after [process] has terminated.
     *
     * A grandchild that inherited the output pipe (for example, an app started through macOS `open`) keeps it open after [process] exits,
     * so an unbounded wait could block the calling worker forever. On timeout the stream is closed, the reader is cancelled, and whatever
     * was captured so far is returned.
     *
     * Limitation: this frees the calling thread, not the reader. Closing the stream does not reliably wake a thread already blocked in a
     * native `read()` (notably on macOS and Linux), and cancellation only interrupts, which blocking stream I/O ignores. The reader
     * therefore stays parked on an `AppExecutorUtil` pool thread until every holder of the pipe's write end exits, then ends on
     * end-of-stream or a closed-stream error. Because that pool grows on demand, this idles one thread per abandoned read rather than
     * starving other work. Removing it entirely would need non-blocking reads.
     *
     * @throws ExecutionException if the reader failed before the grace period elapsed.
     */
    private fun awaitOutput(
        process: Process,
        outputFuture: Future<*>,
        outputBuffer: ByteArrayOutputStream,
        command: String,
        argumentList: List<String>,
    ): String {
        try {
            outputFuture.get(OUTPUT_DRAIN_GRACE_PERIOD_MS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            logger.warn(ErrorTypes.PROCESS_OUTPUT_DRAIN_TIMED_OUT.format(buildCommandString(command, argumentList)))
            runCatching { process.inputStream.close() }
            outputFuture.cancel(true)
        }
        return outputBuffer.toString(Charsets.UTF_8)
    }

    private fun killProcess(process: Process) {
        val descendants = process.descendants().use { stream -> stream.toList().asReversed() }

        descendants.forEach { it.destroy() }
        process.destroy()
        if (!process.waitFor(PROCESS_DESTROY_GRACE_PERIOD_MS, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            process.waitFor()
        }
        descendants.filter { it.isAlive }.forEach { it.destroyForcibly() }
    }

    private fun prepareCommandForLaunch(
        command: String,
        argumentList: MutableList<String>,
        internalBinary: String? = null,
    ): String {
        var processedCommand = command
        if (SystemInfo.getSysInfo.osName == "macos") {
            if (internalBinary != null) {
                processedCommand = java.nio.file.Path.of(command, "Contents", "MacOS", internalBinary).toString()
            } else if (command.removeSuffix("/").endsWith(".app", ignoreCase = true)) {
                processedCommand = "open"
                argumentList.add(0, command)
                argumentList.add(1, "--args")
            }
        }
        return processedCommand
    }

    companion object {
        private const val PROCESS_WAIT_INTERVAL_MS = 200L
        private const val PROCESS_DESTROY_GRACE_PERIOD_MS = 2_000L
        private const val OUTPUT_DRAIN_GRACE_PERIOD_MS = 2_000L
        private const val REDACTED_VALUE = "***"

        /** Flags whose value is a credential and must never reach diagnostics such as `idea.log`. */
        private val SECRET_FLAGS = setOf("--access-token")

        /**
         * Joins [command] and [args] into a single diagnostic string, masking the value of every flag in [SECRET_FLAGS].
         *
         * Both the separated form (`--access-token VALUE`) and the inline form (`--access-token=VALUE`) are redacted.
         *
         * @param command executable path or command name.
         * @param args command arguments.
         * @return a space-separated command line that is safe to log.
         */
        internal fun buildCommandString(command: String, args: List<String>): String {
            val redactedArgs = args.toMutableList()
            for ((index, argument) in redactedArgs.withIndex()) {
                val flag = argument.substringBefore('=')
                if (flag !in SECRET_FLAGS) continue

                if (argument.contains('=')) {
                    redactedArgs[index] = "$flag=$REDACTED_VALUE"
                } else if (index + 1 < redactedArgs.size) {
                    redactedArgs[index + 1] = REDACTED_VALUE
                }
            }
            return listOf(command).plus(redactedArgs).joinToString(" ")
        }
    }
}
