package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MasarDatabase
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.repository.ExecutionLogRepository
import com.example.data.repository.FlowRepository
import com.example.data.repository.VariableRepository
import com.example.domain.engine.ActionExecutionResult
import com.example.domain.engine.ConditionEvaluator
import com.example.domain.engine.ExecutionContext
import com.example.domain.engine.FlowExecutor
import com.example.domain.engine.ShizukuManager
import com.example.domain.engine.VariableInterpolator
import com.example.domain.engine.executors.HttpRequestExecutor
import com.example.domain.engine.executors.LaunchAppOrUrlExecutor
import com.example.domain.model.AutomationFlow
import com.example.domain.model.ComparisonOperator
import com.example.domain.model.Condition
import com.example.domain.model.ExecutionStatus
import com.example.domain.model.FlowAction
import com.example.domain.model.HttpMethod
import com.example.domain.model.RequiredPermissionBadge
import com.example.domain.model.Trigger
import com.example.domain.model.VariableType
import com.example.domain.model.requiredBadges
import com.example.domain.templates.MasarTemplates
import com.example.ui.permissions.PermissionHealthSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Batch2FixesTest {

    private lateinit var context: Context
    private lateinit var database: MasarDatabase
    private lateinit var flowRepository: FlowRepository
    private lateinit var variableRepository: VariableRepository
    private lateinit var executionLogRepository: ExecutionLogRepository
    private lateinit var conditionEvaluator: ConditionEvaluator
    private lateinit var shizukuManager: ShizukuManager
    private lateinit var flowExecutor: FlowExecutor

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, MasarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        flowRepository = FlowRepository(database.flowDao())
        variableRepository = VariableRepository(database.variableDao())
        executionLogRepository = ExecutionLogRepository(database.executionLogDao())
        conditionEvaluator = ConditionEvaluator(context)
        shizukuManager = ShizukuManager(context)
        flowExecutor = FlowExecutor(
            context = context,
            flowRepository = flowRepository,
            variableRepository = variableRepository,
            executionLogRepository = executionLogRepository,
            conditionEvaluator = conditionEvaluator,
            shizukuManager = shizukuManager
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `I6 - VariableInterpolator supports Arabic and mixed Unicode variable names safely`() = runBlocking {
        val vars = mapOf(
            "اسم_العميل" to "أحمد",
            "رصيد_1" to "2500",
            "رصيد_user_2" to "OK"
        )

        val rendered = VariableInterpolator.interpolate(
            "مرحباً {اسم_العميل}، رصيدك {رصيد_1} ({رصيد_user_2}) و {غير_موجود}",
            vars
        )
        assertEquals("مرحباً أحمد، رصيدك 2500 (OK) و {غير_موجود}", rendered)

        // Arabic variable name inside shell-safe interpolation must also block command injection.
        val malicious = "hello'; echo INJECTED; \"$(echo PWN)\""
        val shellVars = mapOf("نص_الإشعار" to malicious)
        val templates = listOf(
            "printf '%s' {نص_الإشعار}",
            "printf '%s' '{نص_الإشعار}'",
            "printf '%s' \"Msg: {نص_الإشعار}!\""
        )
        val expectedOutputs = listOf(malicious, malicious, "Msg: $malicious!")

        templates.zip(expectedOutputs).forEach { (tpl, expected) ->
            val safeCmd = VariableInterpolator.interpolateForShell(tpl, shellVars)
            val proc = ProcessBuilder("sh", "-c", safeCmd).start()
            val res = ShizukuManager.runProcessWithTimeout(proc, timeoutSeconds = 3L)
            assertTrue("Command failed for template: $tpl", res.success)
            assertEquals(expected, res.output)
        }
    }

    @Test
    fun `I1 and I2 - IfElseBlock executes then and else branches across condition types and round-trips cleanly`() =
        runBlocking {
            // 1. VariableCheck with Arabic variable name -> true branch
            val varTrueFlow = AutomationFlow(
                name = "اختبار شرط متغير عربي - نعم",
                triggers = listOf(Trigger.Manual()),
                actions = listOf(
                    FlowAction.IfElseBlock(
                        condition = Condition.VariableCheck(
                            variableName = "حالة_الوضع",
                            operator = ComparisonOperator.EQUALS,
                            expectedValue = "ليلي"
                        ),
                        thenActions = listOf(
                            FlowAction.SetVariable(name = "النتيجة", valueTemplate = "فرع_نعم", persistent = true)
                        ),
                        elseActions = listOf(
                            FlowAction.SetVariable(name = "النتيجة", valueTemplate = "فرع_وإلا", persistent = true)
                        )
                    )
                )
            )
            val trueLog = flowExecutor.executeFlow(
                flow = varTrueFlow,
                triggerVariables = mapOf("حالة_الوضع" to "ليلي")
            )
            assertEquals(ExecutionStatus.SUCCESS, trueLog.status)
            assertEquals("فرع_نعم", variableRepository.getVariable("النتيجة")?.value)

            // 2. VariableCheck false -> else branch
            val falseLog = flowExecutor.executeFlow(
                flow = varTrueFlow,
                triggerVariables = mapOf("حالة_الوضع" to "نهاري")
            )
            assertEquals(ExecutionStatus.SUCCESS, falseLog.status)
            assertEquals("فرع_وإلا", variableRepository.getVariable("النتيجة")?.value)

            // 3. Non-VariableCheck (Condition.TimeRange) inside IfElseBlock: matching today -> then; another day -> else
            val todayIso = LocalDateTime.now().dayOfWeek.value
            val nonTodayIso = (todayIso % 7) + 1

            val timePassFlow = AutomationFlow(
                name = "شرط نطاق زمني داخل IfElse",
                triggers = listOf(Trigger.Manual()),
                actions = listOf(
                    FlowAction.IfElseBlock(
                        condition = Condition.TimeRange(
                            startHour = 0,
                            startMinute = 0,
                            endHour = 23,
                            endMinute = 59,
                            daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7)
                        ),
                        thenActions = listOf(
                            FlowAction.SetVariable(name = "نتيجة_الوقت", valueTemplate = "داخل_النطاق", persistent = true)
                        ),
                        elseActions = listOf(
                            FlowAction.SetVariable(name = "نتيجة_الوقت", valueTemplate = "خارج_النطاق", persistent = true)
                        )
                    )
                )
            )
            assertEquals(ExecutionStatus.SUCCESS, flowExecutor.executeFlow(timePassFlow).status)
            assertEquals("داخل_النطاق", variableRepository.getVariable("نتيجة_الوقت")?.value)

            val timeFailFlow = timePassFlow.copy(
                actions = listOf(
                    (timePassFlow.actions.first() as FlowAction.IfElseBlock).copy(
                        condition = Condition.TimeRange(
                            startHour = 0,
                            startMinute = 0,
                            endHour = 23,
                            endMinute = 59,
                            daysOfWeek = setOf(nonTodayIso)
                        )
                    )
                )
            )
            assertEquals(ExecutionStatus.SUCCESS, flowExecutor.executeFlow(timeFailFlow).status)
            assertEquals("خارج_النطاق", variableRepository.getVariable("نتيجة_الوقت")?.value)

            // 4. Full round-trip serialization with new I1/I2 fields
            val richFlow = AutomationFlow(
                name = "تفرّع متكامل",
                triggers = listOf(Trigger.Manual()),
                actions = listOf(
                    FlowAction.IfElseBlock(
                        condition = Condition.BatteryCheck(
                            requireCharging = true,
                            levelOperator = null,
                            thresholdPercent = null
                        ),
                        thenActions = listOf(
                            FlowAction.HttpRequest(
                                method = HttpMethod.POST,
                                url = "https://example.com/hook",
                                headers = mapOf("Authorization" to "Bearer {توكن}"),
                                jsonBody = "{\"ok\":true}"
                            ),
                            FlowAction.SpeakText(text = "يشحن", speechRate = 1.4f)
                        ),
                        elseActions = listOf(
                            FlowAction.WriteLocalFile(
                                fileName = "log.txt",
                                contentTemplate = "note",
                                append = false,
                                includeTimestamp = false,
                                safFileUri = "content://com.android.externalstorage.documents/document/test.txt"
                            )
                        )
                    ),
                    FlowAction.LoopBlock(
                        repeatCount = 2,
                        actions = listOf(
                            FlowAction.IfElseBlock(
                                condition = Condition.TimeRange(
                                    startHour = 21,
                                    startMinute = 45,
                                    endHour = 6,
                                    endMinute = 15
                                ),
                                thenActions = listOf(FlowAction.WaitDelay(delayMillis = 1000L))
                            )
                        )
                    )
                )
            )
            val restored = richFlow.toEntity().toDomain()
            assertEquals(richFlow.actions, restored.actions)
        }

    @Test
    fun `I1 - LoopBlock sets loop_index, supports nested IfElseBlock, and enforces 50-iteration cap`() =
        runBlocking {
            variableRepository.setVariable("العداد", "start", VariableType.STRING)

            val loopFlow = AutomationFlow(
                name = "اختبار التكرار والتفرّع المتداخل",
                triggers = listOf(Trigger.Manual()),
                actions = listOf(
                    FlowAction.LoopBlock(
                        repeatCount = 4,
                        actions = listOf(
                            FlowAction.SetVariable(
                                name = "العداد",
                                valueTemplate = "{العداد}-{loop_index}",
                                persistent = true
                            ),
                            FlowAction.IfElseBlock(
                                condition = Condition.VariableCheck(
                                    variableName = "loop_index",
                                    operator = ComparisonOperator.EQUALS,
                                    expectedValue = "4"
                                ),
                                thenActions = listOf(
                                    FlowAction.SetVariable(
                                        name = "آخر_دورة",
                                        valueTemplate = "وصلنا_{loop_index}",
                                        persistent = true
                                    )
                                )
                            )
                        )
                    )
                )
            )

            val log = flowExecutor.executeFlow(loopFlow)
            assertEquals(ExecutionStatus.SUCCESS, log.status)
            assertEquals("start-1-2-3-4", variableRepository.getVariable("العداد")?.value)
            assertEquals("وصلنا_4", variableRepository.getVariable("آخر_دورة")?.value)

            // Cap at MAX_LOOP_ITERATIONS = 50
            val cappedFlow = AutomationFlow(
                name = "اختبار الحد الأقصى للتكرار",
                triggers = listOf(Trigger.Manual()),
                actions = listOf(
                    FlowAction.LoopBlock(
                        repeatCount = 200,
                        actions = listOf(
                            FlowAction.SetVariable(
                                name = "نهاية_الحد",
                                valueTemplate = "{loop_index}",
                                persistent = true
                            )
                        )
                    )
                )
            )
            val cappedLog = flowExecutor.executeFlow(cappedFlow)
            assertEquals(ExecutionStatus.SUCCESS, cappedLog.status)
            assertEquals("50", variableRepository.getVariable("نهاية_الحد")?.value)
        }

    @Test
    fun `I6 - HttpRequestExecutor permits cleartext HTTP only for local network hosts`() = runBlocking {
        assertTrue(HttpRequestExecutor.isLocalNetworkHost("127.0.0.1") { listOf(InetAddress.getByName("127.0.0.1")) })
        assertTrue(HttpRequestExecutor.isLocalNetworkHost("192.168.1.25") { listOf(InetAddress.getByName("192.168.1.25")) })
        assertTrue(HttpRequestExecutor.isLocalNetworkHost("10.0.2.2") { listOf(InetAddress.getByName("10.0.2.2")) })
        assertTrue(HttpRequestExecutor.isLocalNetworkHost("172.20.0.5") { listOf(InetAddress.getByName("172.20.0.5")) })
        assertTrue(HttpRequestExecutor.isLocalNetworkHost("[::1]") { listOf(InetAddress.getByName("::1")) })
        assertTrue(HttpRequestExecutor.isLocalNetworkHost("[fd12:3456::1]") { listOf(InetAddress.getByName("fd12:3456::1")) })

        assertFalse(HttpRequestExecutor.isLocalNetworkHost("8.8.8.8") { listOf(InetAddress.getByName("8.8.8.8")) })
        assertFalse(HttpRequestExecutor.isLocalNetworkHost("93.184.216.34") { listOf(InetAddress.getByName("93.184.216.34")) })
        assertFalse(HttpRequestExecutor.isLocalNetworkHost("[2001:4860:4860::8888]") {
            listOf(InetAddress.getByName("2001:4860:4860::8888"))
        })
        // Mixed DNS answer containing both private and public address must be rejected.
        assertFalse(HttpRequestExecutor.isLocalNetworkHost("rebind.test") {
            listOf(InetAddress.getByName("192.168.1.10"), InetAddress.getByName("93.184.216.34"))
        })

        val executor = HttpRequestExecutor(variableRepository)
        val result = executor.execute(
            action = FlowAction.HttpRequest(method = HttpMethod.GET, url = "http://93.184.216.34/webhook"),
            execContext = ExecutionContext(flowId = "f1", flowName = "test", triggerSummary = "manual")
        )
        assertTrue("Public http:// must fail immediately", result is ActionExecutionResult.Error)
    }

    @Test
    fun `I4, I5, I6 - bank template matches both keywords, geofence requires background location, and BAL fallback is honest`() {
        // I6: Bank notifications template matches both "خصم" and "حوالة"
        val bankFlow = MasarTemplates.all.first { it.templateId == "tpl_bank_notifications_file" }.buildFlow()
        val notifTriggers = bankFlow.triggers.filterIsInstance<Trigger.NotificationReceived>()
        assertEquals(2, notifTriggers.size)
        assertEquals(setOf("خصم", "حوالة"), notifTriggers.mapNotNull { it.textKeyword }.toSet())

        // I4: Background location is tracked separately and required by Geofence
        val missingBg = PermissionHealthSnapshot(fineLocationGranted = true, backgroundLocationGranted = false)
        assertFalse(missingBg.geofenceReady)
        assertEquals(9, missingBg.totalCount)

        val fullLocation = missingBg.copy(backgroundLocationGranted = true)
        assertTrue(fullLocation.geofenceReady)
        assertTrue(RequiredPermissionBadge.BACKGROUND_LOCATION in Trigger.Geofence().requiredBadges())

        // I5: BAL handling — background without overlay posts urgent notification & logs Warning; foreground succeeds
        val app = context as Application
        val nm = context.getSystemService(NotificationManager::class.java)
        val shadowNm = Shadows.shadowOf(nm)
        val execCtx = ExecutionContext(flowId = "f_bal", flowName = "BAL test", triggerSummary = "manual")

        // Grant POST_NOTIFICATIONS so background fallback posts the actionable launch notification
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val bgExecutor = LaunchAppOrUrlExecutor(context) { false }
        val bgResult = bgExecutor.execute(FlowAction.LaunchAppOrUrl(urlOrDeepLink = "https://example.com"), execCtx)
        assertTrue("Background launch without overlay should return Warning, was $bgResult", bgResult is ActionExecutionResult.Warning)
        assertEquals(1, shadowNm.allNotifications.size)
        val posted = shadowNm.allNotifications.first()
        assertEquals(MasarApplication.CHANNEL_LAUNCH_ID, posted.channelId)
        assertNotNull(posted.contentIntent)

        // Foreground or overlay allowed -> direct startActivity returns Success
        val fgExecutor = LaunchAppOrUrlExecutor(context) { true }
        val fgResult = fgExecutor.execute(FlowAction.LaunchAppOrUrl(urlOrDeepLink = "https://example.com"), execCtx)
        assertTrue("Foreground/overlay launch should return Success, was $fgResult", fgResult is ActionExecutionResult.Success)
        assertNotNull(Shadows.shadowOf(app).nextStartedActivity)
    }
}
