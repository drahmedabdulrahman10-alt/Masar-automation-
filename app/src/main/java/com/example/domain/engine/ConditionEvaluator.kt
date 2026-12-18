package com.example.domain.engine

import android.Manifest
import android.app.KeyguardManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.example.domain.model.ComparisonOperator
import com.example.domain.model.Condition
import com.example.domain.model.NetworkConditionType
import com.example.domain.model.ScreenStateOption
import java.time.LocalDateTime

data class ConditionEvaluationResult(
    val passed: Boolean,
    val detail: String
)

/**
 * Evaluates all 5 Masar Condition types against live device telemetry and execution variables.
 */
class ConditionEvaluator(private val context: Context) {

    fun evaluate(condition: Condition, execContext: ExecutionContext): ConditionEvaluationResult {
        return when (condition) {
            is Condition.TimeRange -> evaluateTimeRange(condition)
            is Condition.BatteryCheck -> evaluateBatteryCheck(condition)
            is Condition.NetworkBluetooth -> evaluateNetworkBluetooth(condition)
            is Condition.ScreenState -> evaluateScreenState(condition)
            is Condition.VariableCheck -> evaluateVariableCheck(condition, execContext)
        }
    }

    private fun evaluateTimeRange(condition: Condition.TimeRange): ConditionEvaluationResult {
        val now = LocalDateTime.now()
        val isoDay = now.dayOfWeek.value // 1 = Monday .. 7 = Sunday
        if (condition.daysOfWeek.isNotEmpty() && isoDay !in condition.daysOfWeek) {
            return ConditionEvaluationResult(
                passed = false,
                detail = "اليوم الحالي غير مشمول ضمن الأيام المحددة."
            )
        }

        val currentMinutes = now.hour * 60 + now.minute
        val startMinutes = condition.startHour * 60 + condition.startMinute
        val endMinutes = condition.endHour * 60 + condition.endMinute

        val inRange = if (startMinutes <= endMinutes) {
            currentMinutes in startMinutes..endMinutes
        } else {
            // Overnight window (e.g., 22:00 to 07:00)
            currentMinutes >= startMinutes || currentMinutes <= endMinutes
        }

        val nowText = "%02d:%02d".format(now.hour, now.minute)
        return ConditionEvaluationResult(
            passed = inRange,
            detail = if (inRange) {
                "الوقت الحالي ($nowText) ضمن النطاق المحدد."
            } else {
                "الوقت الحالي ($nowText) خارج النطاق المحدد."
            }
        )
    }

    private fun evaluateBatteryCheck(condition: Condition.BatteryCheck): ConditionEvaluationResult {
        val (level, isCharging) = ExecutionContext.readBatterySnapshot(context)
        if (level < 0) {
            return ConditionEvaluationResult(false, "تعذر قراءة مستوى البطارية الحالي.")
        }

        if (condition.requireCharging != null && condition.requireCharging != isCharging) {
            val actualState = if (isCharging) "قيد الشحن" else "غير متصل بالشاحن"
            return ConditionEvaluationResult(
                passed = false,
                detail = "حالة الشحن الحالية ($actualState) لا تطابق الشرط."
            )
        }

        val op = condition.levelOperator
        val threshold = condition.thresholdPercent
        if (op != null && threshold != null) {
            val matches = compareNumbers(level.toDouble(), threshold.toDouble(), op)
            return ConditionEvaluationResult(
                passed = matches,
                detail = "البطارية الحالية $level% ${if (matches) "تطابق" else "لا تطابق"} (${op.symbol} $threshold%)."
            )
        }

        return ConditionEvaluationResult(
            passed = true,
            detail = "تحقق شرط البطارية ($level%، ${if (isCharging) "قيد الشحن" else "بطارية"})."
        )
    }

    private fun evaluateNetworkBluetooth(condition: Condition.NetworkBluetooth): ConditionEvaluationResult {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val activeNetwork = cm?.activeNetwork
        val capabilities = activeNetwork?.let { cm.getNetworkCapabilities(it) }

        return when (condition.type) {
            NetworkConditionType.WIFI_CONNECTED -> {
                val isWifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                if (!isWifi) {
                    return ConditionEvaluationResult(false, "الواي فاي غير متصل حالياً.")
                }
                val expectedSsid = condition.expectedSsid?.trim().orEmpty()
                if (expectedSsid.isNotEmpty()) {
                    val currentSsid = readCurrentWifiSsid()
                    val matched = currentSsid.equals(expectedSsid, ignoreCase = true)
                    ConditionEvaluationResult(
                        passed = matched,
                        detail = if (matched) {
                            "متصل بشبكة الواي فاي المطلوبة «$currentSsid»."
                        } else {
                            "شبكة الواي فاي الحالية («${currentSsid.ifBlank { "غير معروفة" }}») لا تطابق «$expectedSsid»."
                        }
                    )
                } else {
                    ConditionEvaluationResult(true, "الواي فاي متصل.")
                }
            }

            NetworkConditionType.WIFI_DISCONNECTED -> {
                val isWifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                ConditionEvaluationResult(
                    passed = !isWifi,
                    detail = if (!isWifi) "الواي فاي غير متصل (تحقق الشرط)." else "الواي فاي متصل حالياً."
                )
            }

            NetworkConditionType.MOBILE_DATA_ACTIVE -> {
                val isCellular = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
                ConditionEvaluationResult(
                    passed = isCellular,
                    detail = if (isCellular) "بيانات الجوال نشطة." else "بيانات الجوال ليست الشبكة النشطة."
                )
            }

            NetworkConditionType.ANY_INTERNET -> {
                val hasInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                ConditionEvaluationResult(
                    passed = hasInternet,
                    detail = if (hasInternet) "الاتصال بالإنترنت متاح." else "لا يوجد اتصال بالإنترنت."
                )
            }

            NetworkConditionType.BLUETOOTH_ENABLED,
            NetworkConditionType.BLUETOOTH_DISABLED -> {
                val btAdapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                val enabled = runCatching { btAdapter?.isEnabled == true }.getOrDefault(false)
                val expectEnabled = condition.type == NetworkConditionType.BLUETOOTH_ENABLED
                val passed = enabled == expectEnabled
                ConditionEvaluationResult(
                    passed = passed,
                    detail = if (enabled) "البلوتوث مفعّل حالياً." else "البلوتوث متوقف حالياً."
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun readCurrentWifiSsid(): String {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) return ""
        val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)
        val raw = runCatching { wifiManager?.connectionInfo?.ssid }.getOrNull().orEmpty()
        val cleaned = raw.removePrefix("\"").removeSuffix("\"")
        return if (cleaned.equals("<unknown ssid>", ignoreCase = true)) "" else cleaned
    }

    private fun evaluateScreenState(condition: Condition.ScreenState): ConditionEvaluationResult {
        val powerManager = context.getSystemService(PowerManager::class.java)
        val keyguardManager = context.getSystemService(KeyguardManager::class.java)
        val isInteractive = powerManager?.isInteractive == true
        val isLocked = keyguardManager?.isKeyguardLocked == true

        val passed = when (condition.state) {
            ScreenStateOption.ON -> isInteractive
            ScreenStateOption.OFF -> !isInteractive
            ScreenStateOption.LOCKED -> isLocked
            ScreenStateOption.UNLOCKED -> !isLocked
        }
        return ConditionEvaluationResult(
            passed = passed,
            detail = "حالة الشاشة: ${if (isInteractive) "مضيئة" else "مطفأة"} / ${if (isLocked) "مقفلة" else "مفتوحة"}."
        )
    }

    private fun evaluateVariableCheck(
        condition: Condition.VariableCheck,
        execContext: ExecutionContext
    ): ConditionEvaluationResult {
        val actualRaw = execContext.getVariable(condition.variableName.trim()).orEmpty()
        val expectedRaw = execContext.interpolate(condition.expectedValue)

        val actualNum = actualRaw.toDoubleOrNull()
        val expectedNum = expectedRaw.toDoubleOrNull()
        val isStringOnlyOp = condition.operator == ComparisonOperator.CONTAINS ||
            condition.operator == ComparisonOperator.MATCHES_REGEX

        var regexErrorDetail: String? = null
        val passed = if (actualNum != null && expectedNum != null && !isStringOnlyOp) {
            compareNumbers(actualNum, expectedNum, condition.operator)
        } else {
            when (condition.operator) {
                ComparisonOperator.EQUALS -> actualRaw.equals(expectedRaw, ignoreCase = true)
                ComparisonOperator.NOT_EQUALS -> !actualRaw.equals(expectedRaw, ignoreCase = true)
                ComparisonOperator.CONTAINS -> actualRaw.contains(expectedRaw, ignoreCase = true)
                ComparisonOperator.MATCHES_REGEX -> {
                    if (expectedRaw.isEmpty()) {
                        false
                    } else {
                        runCatching { Regex(expectedRaw) }.fold(
                            onSuccess = { it.containsMatchIn(actualRaw) },
                            onFailure = { err ->
                                regexErrorDetail =
                                    "نمط Regex غير صالح «$expectedRaw»: ${err.localizedMessage ?: "خطأ في النمط"}"
                                false
                            }
                        )
                    }
                }
                ComparisonOperator.GREATER_THAN -> actualRaw > expectedRaw
                ComparisonOperator.LESS_THAN -> actualRaw < expectedRaw
                ComparisonOperator.GREATER_OR_EQUAL -> actualRaw >= expectedRaw
                ComparisonOperator.LESS_OR_EQUAL -> actualRaw <= expectedRaw
            }
        }

        return ConditionEvaluationResult(
            passed = passed,
            detail = regexErrorDetail
                ?: "المتغير {${condition.variableName}} = «$actualRaw» (${condition.operator.symbol} «$expectedRaw»)."
        )
    }

    private fun compareNumbers(a: Double, b: Double, operator: ComparisonOperator): Boolean = when (operator) {
        ComparisonOperator.EQUALS -> a == b
        ComparisonOperator.NOT_EQUALS -> a != b
        ComparisonOperator.GREATER_THAN -> a > b
        ComparisonOperator.LESS_THAN -> a < b
        ComparisonOperator.GREATER_OR_EQUAL -> a >= b
        ComparisonOperator.LESS_OR_EQUAL -> a <= b
        ComparisonOperator.CONTAINS -> a.toString().contains(b.toString())
        ComparisonOperator.MATCHES_REGEX ->
            runCatching { Regex(b.toString()).containsMatchIn(a.toString()) }.getOrDefault(false)
    }
}
