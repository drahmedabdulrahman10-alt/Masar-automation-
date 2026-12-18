package com.example.domain.engine

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Result of executing a single action step inside a flow.
 */
sealed interface ActionExecutionResult {
    val detail: String

    data class Success(override val detail: String) : ActionExecutionResult
    data class Warning(override val detail: String) : ActionExecutionResult
    data class Error(override val detail: String) : ActionExecutionResult
}

/**
 * Runtime execution context carrying trigger metadata, system variables,
 * and mutable local/persistent variables during a single flow execution.
 */
class ExecutionContext(
    val flowId: String,
    val flowName: String,
    val triggerSummary: String,
    initialVariables: Map<String, String> = emptyMap()
) {
    private val variables: MutableMap<String, String> = initialVariables.toMutableMap()

    fun getVariable(name: String): String? = variables[name]

    fun setVariable(name: String, value: String) {
        if (name.isNotBlank()) {
            variables[name.trim()] = value
        }
    }

    fun snapshot(): Map<String, String> = variables.toMap()

    fun interpolate(template: String): String = VariableInterpolator.interpolate(template, variables)

    fun interpolateForShell(template: String): String =
        VariableInterpolator.interpolateForShell(template, variables)

    companion object {
        private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
        private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

        fun buildSystemVariables(
            context: Context,
            flowName: String,
            triggerSummary: String
        ): Map<String, String> {
            val now = LocalDateTime.now()
            val batteryInfo = readBatterySnapshot(context)
            return mapOf(
                "flow_name" to flowName,
                "trigger_summary" to triggerSummary,
                "date" to now.format(dateFormatter),
                "time" to now.format(timeFormatter),
                "timestamp" to System.currentTimeMillis().toString(),
                "battery_level" to batteryInfo.first.toString(),
                "is_charging" to batteryInfo.second.toString()
            )
        }

        fun readBatterySnapshot(context: Context): Pair<Int, Boolean> {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val percent = if (level >= 0 && scale > 0) {
                ((level * 100f) / scale).toInt().coerceIn(0, 100)
            } else {
                val bm = context.getSystemService(BatteryManager::class.java)
                bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: -1
            }
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            return percent to charging
        }
    }
}

/**
 * Replaces `{variable_name}` placeholders in text templates with live values.
 */
object VariableInterpolator {
    private val placeholderRegex = Regex("\\{([\\p{L}\\p{N}_]+)\\}")

    private enum class ShellQuoteState {
        UNQUOTED,
        SINGLE_QUOTED,
        DOUBLE_QUOTED
    }

    fun interpolate(template: String, variables: Map<String, String>): String {
        if (!template.contains('{')) return template
        return placeholderRegex.replace(template) { match ->
            val key = match.groupValues[1]
            variables[key] ?: match.value
        }
    }

    /**
     * Context-aware POSIX `sh` safe interpolation: guarantees every substituted `{var}` value
     * is treated strictly as literal data (never evaluated as shell syntax, command substitution,
     * or extra arguments), regardless of whether `{var}` appears unquoted, single-quoted, or double-quoted.
     */
    fun interpolateForShell(template: String, variables: Map<String, String>): String {
        if (!template.contains('{')) return template

        val out = StringBuilder(template.length + 32)
        var state = ShellQuoteState.UNQUOTED
        var index = 0

        while (index < template.length) {
            val ch = template[index]

            if (ch == '\\' && state != ShellQuoteState.SINGLE_QUOTED) {
                out.append(ch)
                if (index + 1 < template.length) {
                    out.append(template[index + 1])
                    index += 2
                } else {
                    index++
                }
                continue
            }

            when (state) {
                ShellQuoteState.UNQUOTED -> when (ch) {
                    '\'' -> {
                        state = ShellQuoteState.SINGLE_QUOTED
                        out.append(ch)
                        index++
                    }
                    '"' -> {
                        state = ShellQuoteState.DOUBLE_QUOTED
                        out.append(ch)
                        index++
                    }
                    '{' -> {
                        val match = placeholderRegex.matchAt(template, index)
                        if (match != null) {
                            val key = match.groupValues[1]
                            val value = variables[key]
                            if (value != null) {
                                out.append('\'').append(escapeSingleQuoted(value)).append('\'')
                            } else {
                                out.append(match.value)
                            }
                            index = match.range.last + 1
                        } else {
                            out.append(ch)
                            index++
                        }
                    }
                    else -> {
                        out.append(ch)
                        index++
                    }
                }

                ShellQuoteState.SINGLE_QUOTED -> when (ch) {
                    '\'' -> {
                        state = ShellQuoteState.UNQUOTED
                        out.append(ch)
                        index++
                    }
                    '{' -> {
                        val match = placeholderRegex.matchAt(template, index)
                        if (match != null) {
                            val key = match.groupValues[1]
                            val value = variables[key]
                            if (value != null) {
                                out.append(escapeSingleQuoted(value))
                            } else {
                                out.append(match.value)
                            }
                            index = match.range.last + 1
                        } else {
                            out.append(ch)
                            index++
                        }
                    }
                    else -> {
                        out.append(ch)
                        index++
                    }
                }

                ShellQuoteState.DOUBLE_QUOTED -> when (ch) {
                    '"' -> {
                        state = ShellQuoteState.UNQUOTED
                        out.append(ch)
                        index++
                    }
                    '{' -> {
                        val match = placeholderRegex.matchAt(template, index)
                        if (match != null) {
                            val key = match.groupValues[1]
                            val value = variables[key]
                            if (value != null) {
                                // Break out of "...", append POSIX single-quoted literal, then resume "..."
                                out.append("\"'").append(escapeSingleQuoted(value)).append("'\"")
                            } else {
                                out.append(match.value)
                            }
                            index = match.range.last + 1
                        } else {
                            out.append(ch)
                            index++
                        }
                    }
                    else -> {
                        out.append(ch)
                        index++
                    }
                }
            }
        }

        return out.toString()
    }

    fun escapeSingleQuoted(raw: String): String =
        raw.replace("\u0000", "").replace("'", "'\\''")
}
