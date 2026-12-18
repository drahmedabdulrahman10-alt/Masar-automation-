package com.example

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.BackupOperationResult
import com.example.data.backup.JsonBackupManager
import com.example.data.backup.RestoreMode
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
import com.example.domain.engine.executors.HttpRequestExecutor
import com.example.domain.model.AutomationFlow
import com.example.domain.model.ComparisonOperator
import com.example.domain.model.Condition
import com.example.domain.model.ExecutionStatus
import com.example.domain.model.FlowAction
import com.example.domain.model.HttpMethod
import com.example.domain.model.MasarJson
import com.example.domain.model.RequiredPermissionBadge
import com.example.domain.model.ScreenStateOption
import com.example.domain.model.Trigger
import com.example.domain.model.VariableOperation
import com.example.domain.model.VariableType
import com.example.domain.model.requiredBadges
import com.example.domain.templates.MasarTemplates
import com.example.ui.components.isGrantedIn
import com.example.ui.permissions.PermissionHealthSnapshot
import com.example.ui.screens.formatArabicRunCount
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Batch4SuggestionsTest {

    private lateinit var context: Context
    private lateinit var database: MasarDatabase
    private lateinit var flowRepository: FlowRepository
    private lateinit var variableRepository: VariableRepository
    private lateinit var executionLogRepository: ExecutionLogRepository
    private lateinit var conditionEvaluator: ConditionEvaluator
    private lateinit var shizukuManager: ShizukuManager
    private lateinit var flowExecutor: FlowExecutor
    private lateinit var backupManager: JsonBackupManager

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
        backupManager = JsonBackupManager(
            context = context,
            flowRepository = flowRepository,
            variableRepository = variableRepository,
            database = database
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `S1 - SendNotification posts interpolated notification to selected channel and round-trips`() =
        runBlocking {
            val app = context as Application
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            val nm = context.getSystemService(NotificationManager::class.java)
            val shadowNm = Shadows.shadowOf(nm)

            val flow = AutomationFlow(
                id = "flow_s1",
                name = "مهمة التنبيه الذكي",
                triggers = listOf(Trigger.Manual()),
                actions = listOf(
                    FlowAction.SendNotification(
                        title = "تنبيه: {flow_name}",
                        message = "المبلغ {amount} ريال",
                        highPriority = false
                    ),
                    FlowAction.SendNotification(
                        title = "طوارئ",
                        message = "بطارية منخفضة {battery_level}%",
                        highPriority = true
                    )
                )
            )

            assertTrue(RequiredPermissionBadge.POST_NOTIFICATIONS in flow.requiredBadges())
            assertFalse(RequiredPermissionBadge.POST_NOTIFICATIONS.isGrantedIn(PermissionHealthSnapshot(postNotificationsGranted = false)))
            assertTrue(RequiredPermissionBadge.POST_NOTIFICATIONS.isGrantedIn(PermissionHealthSnapshot(postNotificationsGranted = true)))

            val log = flowExecutor.executeFlow(
                flow = flow,
                triggerVariables = mapOf("amount" to "350")
            )
            assertEquals(ExecutionStatus.SUCCESS, log.status)

            val posted = shadowNm.allNotifications
            assertEquals(2, posted.size)

            val defaultNotif = posted.first { it.channelId == MasarApplication.CHANNEL_ALERTS_ID }
            assertEquals("تنبيه: مهمة التنبيه الذكي", defaultNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
            assertEquals("المبلغ 350 ريال", defaultNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
            assertNotNull(defaultNotif.contentIntent)

            val highNotif = posted.first { it.channelId == MasarApplication.CHANNEL_LAUNCH_ID }
            assertEquals("طوارئ", highNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())

            // Round-trip Room & JSON serialization
            val restored = flow.toEntity().toDomain()
            assertEquals(flow.actions, restored.actions)
        }

    @Test
    fun `S2 - Single-flow JSON export strips runtime stats, builds share chooser, and merges on import`() =
        runBlocking {
            val existing = MasarTemplates.all.first().buildFlow()
            flowRepository.saveFlow(existing)

            val sharedFlow = AutomationFlow(
                id = "shared_flow_s2",
                name = "مهمة القهوة الصباحية",
                runCount = 12,
                lastRunAt = 1_700_000_000_000L,
                lastRunStatus = ExecutionStatus.SUCCESS,
                triggers = listOf(Trigger.Manual()),
                actions = listOf(FlowAction.SendNotification(title = "صباح الخير", message = "جاهز"))
            )

            val singleJson = backupManager.encodeSingleFlowJson(sharedFlow)
            val chooser = backupManager.createShareFlowIntent(sharedFlow)
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)

            // MERGE import preserves existing flows while importing the single shared flow cleanly
            val result = backupManager.importFromJsonString(singleJson, RestoreMode.MERGE)
            assertTrue(result is BackupOperationResult.ImportSuccess)
            val importSuccess = result as BackupOperationResult.ImportSuccess
            assertEquals(1, importSuccess.flowsCount)
            assertEquals(0, importSuccess.variablesCount)

            val allFlows = flowRepository.getAllFlowsOnce()
            assertEquals(2, allFlows.size)
            val imported = allFlows.first { it.id == "shared_flow_s2" }
            assertEquals("مهمة القهوة الصباحية", imported.name)
            assertEquals(0, imported.runCount)
            assertNull(imported.lastRunAt)
            assertNull(imported.lastRunStatus)
        }

    @Test
    fun `S3 - FlowExecutor executes actions past failing conditions when bypassConditions is true`() =
        runBlocking {
            val gatedFlow = AutomationFlow(
                id = "flow_s3",
                name = "مهمة مشروطة",
                triggers = listOf(Trigger.Manual()),
                conditions = listOf(
                    Condition.VariableCheck(
                        variableName = "mode_flag",
                        operator = ComparisonOperator.EQUALS,
                        expectedValue = "enabled"
                    ),
                    Condition.ScreenState(state = ScreenStateOption.LOCKED)
                ),
                actions = listOf(
                    FlowAction.SetVariable(
                        name = "ran_override",
                        valueTemplate = "yes",
                        persistent = true
                    )
                )
            )

            // Normal test respects conditions and skips
            val normalLog = flowExecutor.executeFlow(
                flow = gatedFlow,
                triggerVariables = mapOf("mode_flag" to "disabled"),
                bypassConditions = false
            )
            assertEquals(ExecutionStatus.SKIPPED, normalLog.status)
            assertNull(variableRepository.getVariable("ran_override"))

            // Bypass test runs actions and logs explicit bypass trace step
            val bypassLog = flowExecutor.executeFlow(
                flow = gatedFlow,
                triggerSummary = "تشغيل تجريبي (مع تخطي الشروط)",
                triggerVariables = mapOf("mode_flag" to "disabled"),
                bypassConditions = true
            )
            assertEquals(ExecutionStatus.SUCCESS, bypassLog.status)
            assertEquals("تخطي الشروط (وضع التجربة)", bypassLog.steps.first().blockTitle)
            assertEquals("yes", variableRepository.getVariable("ran_override")?.value)
        }

    @Test
    fun `S4 - SetVariable supports INCREMENT, DECREMENT, APPEND and preserves legacy SET JSON`() =
        runBlocking {
            variableRepository.setVariable("الرصيد", "10", VariableType.INT)
            variableRepository.setVariable("السجل", "بداية", VariableType.STRING)

            val opsFlow = AutomationFlow(
                name = "اختبار عمليات المتغيرات",
                triggers = listOf(Trigger.Manual()),
                actions = listOf(
                    FlowAction.LoopBlock(
                        repeatCount = 3,
                        actions = listOf(
                            FlowAction.SetVariable(
                                name = "الرصيد",
                                valueTemplate = "2",
                                type = VariableType.INT,
                                persistent = true,
                                operation = VariableOperation.INCREMENT
                            ),
                            FlowAction.SetVariable(
                                name = "السجل",
                                valueTemplate = "-{loop_index}",
                                persistent = true,
                                operation = VariableOperation.APPEND
                            )
                        )
                    ),
                    FlowAction.SetVariable(
                        name = "الرصيد",
                        valueTemplate = "1",
                        type = VariableType.INT,
                        persistent = true,
                        operation = VariableOperation.DECREMENT
                    )
                )
            )

            val log = flowExecutor.executeFlow(opsFlow)
            assertEquals(ExecutionStatus.SUCCESS, log.status)
            assertEquals("15", variableRepository.getVariable("الرصيد")?.value)
            assertEquals("بداية-1-2-3", variableRepository.getVariable("السجل")?.value)

            // Backward compatibility: legacy JSON without "operation" field decodes to VariableOperation.SET
            val legacyJson = """
                {
                  "block_type": "set_variable",
                  "id": "legacy_1",
                  "name": "legacy_var",
                  "valueTemplate": "42",
                  "type": "int",
                  "persistent": true
                }
            """.trimIndent()
            val decoded = MasarJson.instance.decodeFromString(FlowAction.serializer(), legacyJson)
                as FlowAction.SetVariable
            assertEquals(VariableOperation.SET, decoded.operation)
        }

    @Test
    fun `S5 and S6 - HttpRequest JSON path extraction, Regex matching, and Arabic runCount formatting work`() =
        runBlocking {
            // JSON dot + array-bracket extraction
            val sampleJson = """
                {
                  "weather": { "temp_c": 24, "desc": "صافي" },
                  "data": {
                    "items": [
                      { "title": "شاي", "price": 12 },
                      { "title": "قهوة", "price": 49.99 }
                    ]
                  },
                  "note": null
                }
            """.trimIndent()

            assertEquals("24", HttpRequestExecutor.extractJsonPath(sampleJson, "weather.temp_c"))
            assertEquals("49.99", HttpRequestExecutor.extractJsonPath(sampleJson, "data.items[1].price"))
            assertEquals("شاي", HttpRequestExecutor.extractJsonPath(sampleJson, "data.items.0.title"))
            assertEquals("", HttpRequestExecutor.extractJsonPath(sampleJson, "note"))
            assertTrue(HttpRequestExecutor.extractJsonPath(sampleJson, "weather")?.contains("temp_c") == true)
            assertNull(HttpRequestExecutor.extractJsonPath(sampleJson, "data.items[5].price"))
            assertNull(HttpRequestExecutor.extractJsonPath("not json {", "weather.temp_c"))

            // End-to-end mocked OkHttpClient execution for HttpRequest + responseJsonPath
            val mockClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(sampleJson.toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                }
                .build()
            val httpExecutor = HttpRequestExecutor(variableRepository, mockClient)
            val execCtx = ExecutionContext(flowId = "f_http", flowName = "test", triggerSummary = "manual")

            val successRes = httpExecutor.execute(
                FlowAction.HttpRequest(
                    url = "https://api.example.com/status",
                    method = HttpMethod.GET,
                    responseVariableName = "سعر_القهوة",
                    responseJsonPath = "data.items[1].price"
                ),
                execCtx
            )
            assertTrue(successRes is ActionExecutionResult.Success)
            assertEquals("49.99", execCtx.getVariable("سعر_القهوة"))
            assertEquals("49.99", variableRepository.getVariable("سعر_القهوة")?.value)

            val missingPathRes = httpExecutor.execute(
                FlowAction.HttpRequest(
                    url = "https://api.example.com/status",
                    method = HttpMethod.GET,
                    responseVariableName = "غير_موجود",
                    responseJsonPath = "weather.missing_key"
                ),
                execCtx
            )
            assertTrue(missingPathRes is ActionExecutionResult.Warning)
            assertEquals("", execCtx.getVariable("غير_موجود"))

            // ConditionEvaluator Regex matching (numeric-looking values must NOT bypass regex!)
            val otpCtx = ExecutionContext(
                flowId = "f_rx",
                flowName = "rx",
                triggerSummary = "manual",
                initialVariables = mapOf(
                    "msg" to "رمز التحقق الخاص بك هو 482910 صالح لدقيقة",
                    "code" to "123456"
                )
            )
            val otpRes = conditionEvaluator.evaluate(
                Condition.VariableCheck(
                    variableName = "msg",
                    operator = ComparisonOperator.MATCHES_REGEX,
                    expectedValue = "\\b\\d{6}\\b"
                ),
                otpCtx
            )
            assertTrue(otpRes.passed)

            val numericRegexRes = conditionEvaluator.evaluate(
                Condition.VariableCheck(
                    variableName = "code",
                    operator = ComparisonOperator.MATCHES_REGEX,
                    expectedValue = "345"
                ),
                otpCtx
            )
            assertTrue(numericRegexRes.passed)

            val invalidRegexRes = conditionEvaluator.evaluate(
                Condition.VariableCheck(
                    variableName = "msg",
                    operator = ComparisonOperator.MATCHES_REGEX,
                    expectedValue = "[unclosed"
                ),
                otpCtx
            )
            assertFalse(invalidRegexRes.passed)
            assertTrue(invalidRegexRes.detail.contains("Regex غير صالح"))

            // Arabic run count formatting helper
            assertEquals("", formatArabicRunCount(0))
            assertEquals("مرة واحدة", formatArabicRunCount(1))
            assertEquals("مرتان", formatArabicRunCount(2))
            assertEquals("5 مرات", formatArabicRunCount(5))
            assertEquals("15 مرة", formatArabicRunCount(15))
        }
}
