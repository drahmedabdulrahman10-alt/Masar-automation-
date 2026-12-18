package com.example.domain.engine

import android.content.Context
import com.example.data.repository.ExecutionLogRepository
import com.example.data.repository.FlowRepository
import com.example.data.repository.VariableRepository
import com.example.domain.engine.executors.ClipboardExecutor
import com.example.domain.engine.executors.DndExecutor
import com.example.domain.engine.executors.HttpRequestExecutor
import com.example.domain.engine.executors.KeepScreenOnExecutor
import com.example.domain.engine.executors.LaunchAppOrUrlExecutor
import com.example.domain.engine.executors.SendNotificationExecutor
import com.example.domain.engine.executors.ShizukuToggleExecutor
import com.example.domain.engine.executors.TakeScreenshotExecutor
import com.example.domain.engine.executors.TextToSpeechExecutor
import com.example.domain.engine.executors.UiInteractionExecutor
import com.example.domain.engine.executors.VolumeRingerExecutor
import com.example.domain.engine.executors.WriteLocalFileExecutor
import com.example.domain.model.AutomationFlow
import com.example.domain.model.ExecutionLog
import com.example.domain.model.ExecutionStatus
import com.example.domain.model.ExecutionStepLog
import com.example.domain.model.FlowAction
import com.example.domain.model.VariableOperation
import com.example.domain.model.VariableType
import com.example.domain.model.arabicSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Core coroutine-based Automation Engine for Masar.
 * Evaluates conditions, interpolates system/trigger/persistent variables,
 * executes actions sequentially with If/Else branching, Loops, and non-blocking delays,
 * and persists full step-by-step traces to Room.
 */
class FlowExecutor(
    private val context: Context,
    private val flowRepository: FlowRepository,
    private val variableRepository: VariableRepository,
    private val executionLogRepository: ExecutionLogRepository,
    private val conditionEvaluator: ConditionEvaluator,
    shizukuManager: ShizukuManager
) {
    companion object {
        private const val MAX_NESTING_DEPTH = 6
        private const val MAX_LOOP_ITERATIONS = 50
        private const val MAX_DELAY_MILLIS = 600_000L // 10 minutes cap per Wait block
    }

    private val volumeRingerExecutor = VolumeRingerExecutor(context)
    private val dndExecutor = DndExecutor(context)
    private val keepScreenOnExecutor = KeepScreenOnExecutor(context)
    private val ttsExecutor = TextToSpeechExecutor(context)
    private val launchAppOrUrlExecutor = LaunchAppOrUrlExecutor(context)
    private val uiInteractionExecutor = UiInteractionExecutor()
    private val takeScreenshotExecutor = TakeScreenshotExecutor()
    private val clipboardExecutor = ClipboardExecutor(context)
    private val httpRequestExecutor = HttpRequestExecutor(variableRepository)
    private val writeLocalFileExecutor = WriteLocalFileExecutor(context)
    private val shizukuToggleExecutor = ShizukuToggleExecutor(shizukuManager)
    private val sendNotificationExecutor = SendNotificationExecutor(context)

    suspend fun executeFlowById(
        flowId: String,
        triggerSummary: String = "تشغيل يدوي",
        triggerVariables: Map<String, String> = emptyMap(),
        bypassEnabledCheck: Boolean = false
    ): ExecutionLog? {
        val flow = flowRepository.getFlowById(flowId) ?: return null
        if (!bypassEnabledCheck && !flow.isEnabled) return null
        return executeFlow(
            flow = flow,
            triggerSummary = triggerSummary,
            triggerVariables = triggerVariables,
            bypassConditions = false
        )
    }

    suspend fun executeFlow(
        flow: AutomationFlow,
        triggerSummary: String = "تشغيل يدوي",
        triggerVariables: Map<String, String> = emptyMap(),
        bypassConditions: Boolean = false
    ): ExecutionLog = withContext(Dispatchers.Default) {
        val startedAt = System.currentTimeMillis()
        val steps = mutableListOf<ExecutionStepLog>()

        // 1. Build runtime variable table: System vars < Persistent DB vars < Trigger payload vars
        val initialVars = buildMap {
            putAll(ExecutionContext.buildSystemVariables(context, flow.name, triggerSummary))
            putAll(variableRepository.getVariablesSnapshot())
            putAll(triggerVariables)
        }
        val execContext = ExecutionContext(
            flowId = flow.id,
            flowName = flow.name,
            triggerSummary = triggerSummary,
            initialVariables = initialVars
        )

        // 2. Evaluate top-level Conditions unless explicitly bypassed
        if (bypassConditions && flow.conditions.isNotEmpty()) {
            steps += ExecutionStepLog(
                stepIndex = steps.size + 1,
                blockTitle = "تخطي الشروط (وضع التجربة)",
                status = ExecutionStatus.SUCCESS,
                detail = "تم تخطي فحص ${flow.conditions.size} شرط بناءً على طلب التشغيل التجريبي."
            )
        } else if (!bypassConditions && flow.conditions.isNotEmpty()) {
            val conditionResults = flow.conditions.map { condition ->
                val res = conditionEvaluator.evaluate(condition, execContext)
                steps += ExecutionStepLog(
                    stepIndex = steps.size + 1,
                    blockTitle = "شرط: ${condition.arabicSummary()}",
                    status = if (res.passed) ExecutionStatus.SUCCESS else ExecutionStatus.SKIPPED,
                    detail = res.detail
                )
                res.passed
            }

            val allPassed = if (flow.matchAllConditions) {
                conditionResults.all { it }
            } else {
                conditionResults.any { it }
            }

            if (!allPassed) {
                val duration = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
                val skippedLog = ExecutionLog(
                    flowId = flow.id,
                    flowName = flow.name,
                    triggerSummary = triggerSummary,
                    status = ExecutionStatus.SKIPPED,
                    summaryMessage = "تم تخطي التنفيذ لأن شروط المهمة لم تتحقق.",
                    steps = steps,
                    startedAt = startedAt,
                    durationMillis = duration
                )
                val insertedId = executionLogRepository.recordLog(skippedLog)
                flowRepository.recordFlowRun(flow.id, ExecutionStatus.SKIPPED, startedAt)
                return@withContext skippedLog.copy(id = insertedId)
            }
        }

        // 3. Execute Actions list
        if (flow.actions.isEmpty()) {
            val duration = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
            val emptyLog = ExecutionLog(
                flowId = flow.id,
                flowName = flow.name,
                triggerSummary = triggerSummary,
                status = ExecutionStatus.WARNING,
                summaryMessage = "لا توجد إجراءات مضافة داخل هذه المهمة.",
                steps = steps,
                startedAt = startedAt,
                durationMillis = duration
            )
            val insertedId = executionLogRepository.recordLog(emptyLog)
            flowRepository.recordFlowRun(flow.id, ExecutionStatus.WARNING, startedAt)
            return@withContext emptyLog.copy(id = insertedId)
        }

        var errorCount = 0
        var warningCount = 0

        try {
            val outcome = executeActionList(
                actions = flow.actions,
                execContext = execContext,
                steps = steps,
                depth = 0
            )
            errorCount = outcome.errors
            warningCount = outcome.warnings
        } catch (ce: CancellationException) {
            throw ce
        } catch (unexpected: Throwable) {
            errorCount++
            steps += ExecutionStepLog(
                stepIndex = steps.size + 1,
                blockTitle = "خطأ غير متوقع في المحرك",
                status = ExecutionStatus.ERROR,
                detail = unexpected.localizedMessage ?: "حدث خطأ أثناء تنفيذ المهمة."
            )
        }

        val finalStatus = when {
            errorCount > 0 -> ExecutionStatus.ERROR
            warningCount > 0 -> ExecutionStatus.WARNING
            else -> ExecutionStatus.SUCCESS
        }

        val summaryMessage = when (finalStatus) {
            ExecutionStatus.SUCCESS -> "تم تنفيذ جميع خطوات المهمة بنجاح (${steps.size} خطوة)."
            ExecutionStatus.WARNING -> "اكتملت المهمة مع $warningCount تحذير."
            ExecutionStatus.ERROR -> "فشل تنفيذ $errorCount إجراء. راجع التفاصيل أدناه."
            ExecutionStatus.SKIPPED -> "تم تخطي المهمة."
        }

        val duration = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
        val log = ExecutionLog(
            flowId = flow.id,
            flowName = flow.name,
            triggerSummary = triggerSummary,
            status = finalStatus,
            summaryMessage = summaryMessage,
            steps = steps,
            startedAt = startedAt,
            durationMillis = duration
        )

        val insertedId = executionLogRepository.recordLog(log)
        flowRepository.recordFlowRun(flow.id, finalStatus, startedAt)
        log.copy(id = insertedId)
    }

    private data class BlockOutcome(val errors: Int, val warnings: Int)

    private suspend fun executeActionList(
        actions: List<FlowAction>,
        execContext: ExecutionContext,
        steps: MutableList<ExecutionStepLog>,
        depth: Int
    ): BlockOutcome {
        if (depth > MAX_NESTING_DEPTH) {
            steps += ExecutionStepLog(
                stepIndex = steps.size + 1,
                blockTitle = "حماية التداخل",
                status = ExecutionStatus.ERROR,
                detail = "تم تجاوز الحد الأقصى لتداخل الكتل المنطقية ($MAX_NESTING_DEPTH)."
            )
            return BlockOutcome(errors = 1, warnings = 0)
        }

        var errors = 0
        var warnings = 0

        for (action in actions) {
            when (action) {
                is FlowAction.WaitDelay -> {
                    val safeDelay = action.delayMillis.coerceIn(0L, MAX_DELAY_MILLIS)
                    delay(safeDelay)
                    steps += ExecutionStepLog(
                        stepIndex = steps.size + 1,
                        blockTitle = action.arabicSummary(),
                        status = ExecutionStatus.SUCCESS,
                        detail = "انتظر المحرك $safeDelay مللي ثانية بنجاح."
                    )
                }

                is FlowAction.SetVariable -> {
                    val varName = action.name.trim()
                    if (varName.isEmpty()) {
                        warnings++
                        steps += ExecutionStepLog(
                            stepIndex = steps.size + 1,
                            blockTitle = action.arabicSummary(),
                            status = ExecutionStatus.WARNING,
                            detail = "اسم المتغير فارغ، تم التخطي."
                        )
                    } else {
                        val rawOperand = execContext.interpolate(action.valueTemplate)
                        val currentRaw = execContext.getVariable(varName).orEmpty()
                        val (normalizedValue, persistType) = when (action.operation) {
                            VariableOperation.SET ->
                                normalizeVariableValue(rawOperand, action.type) to action.type

                            VariableOperation.INCREMENT, VariableOperation.DECREMENT -> {
                                val currentNum = currentRaw.trim().toDoubleOrNull() ?: 0.0
                                val delta = rawOperand.trim().ifEmpty { "1" }.toDoubleOrNull() ?: 1.0
                                val res = if (action.operation == VariableOperation.INCREMENT) {
                                    currentNum + delta
                                } else {
                                    currentNum - delta
                                }
                                val isWhole = action.type == VariableType.INT ||
                                    (res % 1.0 == 0.0 && !currentRaw.contains('.') && !rawOperand.contains('.'))
                                val formatted = if (isWhole) res.toLong().toString() else res.toString()
                                val targetType = if (action.type == VariableType.INT) {
                                    VariableType.INT
                                } else {
                                    VariableType.STRING
                                }
                                formatted to targetType
                            }

                            VariableOperation.APPEND ->
                                (currentRaw + rawOperand)
                                    .take(HttpRequestExecutor.MAX_STORED_RESPONSE_CHARS) to VariableType.STRING
                        }
                        execContext.setVariable(varName, normalizedValue)
                        if (action.persistent) {
                            variableRepository.setVariable(varName, normalizedValue, persistType)
                        }
                        steps += ExecutionStepLog(
                            stepIndex = steps.size + 1,
                            blockTitle = action.arabicSummary(),
                            status = ExecutionStatus.SUCCESS,
                            detail = "أصبحت قيمة {$varName} = «${normalizedValue.take(80)}» (${if (action.persistent) "محفوظ في قاعدة البيانات" else "محلي"})."
                        )
                    }
                }

                is FlowAction.IfElseBlock -> {
                    val eval = conditionEvaluator.evaluate(action.condition, execContext)
                    val branchName = if (eval.passed) "فرع (نعم / If)" else "فرع (وإلا / Else)"
                    steps += ExecutionStepLog(
                        stepIndex = steps.size + 1,
                        blockTitle = "تفرّع شرطي: ${action.condition.arabicSummary()}",
                        status = ExecutionStatus.SUCCESS,
                        detail = "${eval.detail} ← الدخول إلى $branchName."
                    )
                    val branchActions = if (eval.passed) action.thenActions else action.elseActions
                    val sub = executeActionList(branchActions, execContext, steps, depth + 1)
                    errors += sub.errors
                    warnings += sub.warnings
                }

                is FlowAction.LoopBlock -> {
                    val count = action.repeatCount.coerceIn(1, MAX_LOOP_ITERATIONS)
                    steps += ExecutionStepLog(
                        stepIndex = steps.size + 1,
                        blockTitle = action.arabicSummary(),
                        status = ExecutionStatus.SUCCESS,
                        detail = "بدء حلقة تكرار لمدة $count دورة."
                    )
                    for (index in 1..count) {
                        execContext.setVariable("loop_index", index.toString())
                        val sub = executeActionList(action.actions, execContext, steps, depth + 1)
                        errors += sub.errors
                        warnings += sub.warnings
                    }
                }

                else -> {
                    val result = runPrimitiveAction(action, execContext)
                    val stepStatus = when (result) {
                        is ActionExecutionResult.Success -> ExecutionStatus.SUCCESS
                        is ActionExecutionResult.Warning -> {
                            warnings++
                            ExecutionStatus.WARNING
                        }
                        is ActionExecutionResult.Error -> {
                            errors++
                            ExecutionStatus.ERROR
                        }
                    }
                    steps += ExecutionStepLog(
                        stepIndex = steps.size + 1,
                        blockTitle = action.arabicSummary(),
                        status = stepStatus,
                        detail = result.detail
                    )
                }
            }
        }

        return BlockOutcome(errors = errors, warnings = warnings)
    }

    private suspend fun runPrimitiveAction(
        action: FlowAction,
        execContext: ExecutionContext
    ): ActionExecutionResult = when (action) {
        is FlowAction.SetVolumeOrRinger -> volumeRingerExecutor.execute(action)
        is FlowAction.SetDoNotDisturb -> dndExecutor.execute(action)
        is FlowAction.KeepScreenOn -> keepScreenOnExecutor.execute(action)
        is FlowAction.SpeakText -> ttsExecutor.execute(action, execContext)
        is FlowAction.LaunchAppOrUrl -> launchAppOrUrlExecutor.execute(action, execContext)
        is FlowAction.UiInteraction -> uiInteractionExecutor.execute(action, execContext)
        is FlowAction.TakeScreenshot -> takeScreenshotExecutor.execute()
        is FlowAction.ClipboardControl -> clipboardExecutor.execute(action, execContext)
        is FlowAction.HttpRequest -> httpRequestExecutor.execute(action, execContext)
        is FlowAction.WriteLocalFile -> writeLocalFileExecutor.execute(action, execContext)
        is FlowAction.ShizukuSystemToggle -> shizukuToggleExecutor.execute(action, execContext)
        is FlowAction.SendNotification -> sendNotificationExecutor.execute(action, execContext)
        is FlowAction.WaitDelay,
        is FlowAction.SetVariable,
        is FlowAction.IfElseBlock,
        is FlowAction.LoopBlock -> ActionExecutionResult.Success("تم التنفيذ.")
    }

    private fun normalizeVariableValue(raw: String, type: VariableType): String = when (type) {
        VariableType.STRING -> raw
        VariableType.INT -> raw.trim().toLongOrNull()?.toString()
            ?: raw.trim().toDoubleOrNull()?.toLong()?.toString()
            ?: "0"
        VariableType.BOOLEAN -> when (raw.trim().lowercase()) {
            "true", "1", "yes", "نعم", "صح" -> "true"
            else -> "false"
        }
    }
}
