package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ExecutionLogDao
import com.example.data.local.ExecutionLogEntity
import com.example.data.local.MasarDatabase
import com.example.data.repository.ExecutionLogRepository
import com.example.data.repository.FlowRepository
import com.example.data.repository.PreferencesRepository
import com.example.data.repository.VariableRepository
import com.example.domain.engine.ConditionEvaluator
import com.example.domain.engine.FlowExecutor
import com.example.domain.engine.ShizukuManager
import com.example.domain.engine.ShizukuStatus
import com.example.domain.model.AutomationFlow
import com.example.domain.model.BatteryTriggerMode
import com.example.domain.model.FlowAction
import com.example.domain.model.RequiredPermissionBadge
import com.example.domain.model.Trigger
import com.example.triggers.TriggerCoordinator
import com.example.triggers.TriggerDispatcher
import com.example.ui.components.formatArabicDuration
import com.example.ui.components.formatArabicTimestamp
import com.example.ui.components.isGrantedIn
import com.example.ui.permissions.PermissionHealthSnapshot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Batch3PerformanceUxFixesTest {

    private lateinit var context: Context
    private lateinit var database: MasarDatabase
    private lateinit var flowRepository: FlowRepository
    private lateinit var variableRepository: VariableRepository
    private lateinit var executionLogDao: ExecutionLogDao
    private lateinit var executionLogRepository: ExecutionLogRepository
    private lateinit var preferencesRepository: PreferencesRepository
    private lateinit var shizukuManager: ShizukuManager
    private lateinit var flowExecutor: FlowExecutor
    private lateinit var triggerDispatcher: TriggerDispatcher

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, MasarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        flowRepository = FlowRepository(database.flowDao())
        variableRepository = VariableRepository(database.variableDao())
        executionLogDao = database.executionLogDao()
        executionLogRepository = ExecutionLogRepository(executionLogDao)
        preferencesRepository = PreferencesRepository(context)
        preferencesRepository.setEngineEnabled(true)
        shizukuManager = ShizukuManager(context)
        flowExecutor = FlowExecutor(
            context = context,
            flowRepository = flowRepository,
            variableRepository = variableRepository,
            executionLogRepository = executionLogRepository,
            conditionEvaluator = ConditionEvaluator(context),
            shizukuManager = shizukuManager
        )
        triggerDispatcher = TriggerDispatcher(
            flowRepository = flowRepository,
            preferencesRepository = preferencesRepository,
            flowExecutor = flowExecutor
        )
    }

    @After
    fun tearDown() = runBlocking {
        triggerDispatcher.stopObserving()
        preferencesRepository.setEngineEnabled(true)
        database.close()
    }

    @Test
    fun `P1 - TriggerDispatcher caches active triggers for O(1) short-circuiting and bounds cooldown map`() =
        runBlocking {
            triggerDispatcher.startObserving()

            // Wait for initial empty snapshot to load -> all fast flags become false
            withTimeout(3_000L) {
                while (triggerDispatcher.canDispatchAppEvents()) {
                    kotlinx.coroutines.delay(20)
                }
            }
            assertFalse(triggerDispatcher.hasVolumeTriggers.value)
            assertFalse(triggerDispatcher.hasAppEventTriggers.value)
            assertFalse(triggerDispatcher.canDispatchNotifications())
            assertFalse(triggerDispatcher.canDispatchVolumeButtons())

            // Save an enabled flow with VolumeButton + AppEvent -> snapshot flips true
            flowRepository.saveFlow(
                AutomationFlow(
                    id = "flow_p1",
                    name = "اختبار الذاكرة المؤقتة",
                    isEnabled = true,
                    triggers = listOf(
                        Trigger.VolumeButton(),
                        Trigger.AppEvent(packageName = "com.whatsapp", appLabel = "WhatsApp")
                    ),
                    actions = listOf(FlowAction.ClipboardControl(text = "ok"))
                )
            )

            withTimeout(3_000L) {
                triggerDispatcher.hasVolumeTriggers.first { it }
                triggerDispatcher.hasAppEventTriggers.first { it }
            }
            assertTrue(triggerDispatcher.canDispatchAppEvents())
            assertTrue(triggerDispatcher.canDispatchVolumeButtons())
            assertFalse(triggerDispatcher.canDispatchNotifications())

            // Turning engine off clears all fast-path flags immediately
            preferencesRepository.setEngineEnabled(false)
            withTimeout(3_000L) {
                triggerDispatcher.hasVolumeTriggers.first { !it }
                triggerDispatcher.hasAppEventTriggers.first { !it }
            }
            assertFalse(triggerDispatcher.canDispatchAppEvents())
            assertFalse(triggerDispatcher.canDispatchNotifications())
            assertFalse(triggerDispatcher.canDispatchVolumeButtons())

            // Bounded cooldown map evicts stale entries while keeping fresh ones, and caps total entries
            val now = 1_000_000L
            for (i in 0 until 130) {
                triggerDispatcher.recordCooldownForTest("stale_$i", now - 400_000L)
            }
            for (i in 0 until 130) {
                triggerDispatcher.recordCooldownForTest("fresh_$i", now - 1_000L)
            }
            triggerDispatcher.pruneCooldownsIfNeeded(now = now, maxEntries = 256, maxAgeMs = 300_000L)
            assertEquals(130, triggerDispatcher.cooldownCountForTest())
            assertFalse(triggerDispatcher.hasCooldownForTest("stale_0"))
            assertTrue(triggerDispatcher.hasCooldownForTest("fresh_0"))

            // When > maxEntries fresh keys exist, oldest are evicted down to maxEntries
            for (i in 0 until 300) {
                triggerDispatcher.recordCooldownForTest("burst_$i", now + i)
            }
            triggerDispatcher.pruneCooldownsIfNeeded(now = now + 500L, maxEntries = 256, maxAgeMs = 300_000L)
            assertEquals(256, triggerDispatcher.cooldownCountForTest())
            assertTrue(triggerDispatcher.hasCooldownForTest("burst_299"))
        }

    @Test
    fun `P2 - TriggerCoordinator computes selective foreground listener flags accurately`() {
        val chargingOnlyFlow = AutomationFlow(
            name = "شاحن فقط",
            isEnabled = true,
            triggers = listOf(Trigger.BatteryState(mode = BatteryTriggerMode.CHARGING_PLUGGED)),
            actions = listOf(FlowAction.WaitDelay(delayMillis = 1000L))
        )
        val chargingReq = TriggerCoordinator.computeForegroundRequirements(listOf(chargingOnlyFlow), engineEnabled = true)
        assertTrue(chargingReq.requiresService)
        assertEquals(1, chargingReq.activeFlowCount)
        assertTrue(chargingReq.needsCharging)
        assertFalse(chargingReq.needsBatteryLevel)
        assertFalse(chargingReq.needsWifi)

        val wifiOnlyFlow = AutomationFlow(
            name = "واي فاي فقط",
            isEnabled = true,
            triggers = listOf(Trigger.WifiState(connected = true)),
            actions = listOf(FlowAction.WaitDelay(delayMillis = 1000L))
        )
        val wifiReq = TriggerCoordinator.computeForegroundRequirements(listOf(wifiOnlyFlow), engineEnabled = true)
        assertTrue(wifiReq.requiresService)
        assertEquals(1, wifiReq.activeFlowCount)
        assertTrue(wifiReq.needsWifi)
        assertFalse(wifiReq.needsBatteryLevel)
        assertFalse(wifiReq.needsCharging)

        val batteryLevelFlow = AutomationFlow(
            name = "مستوى البطارية",
            isEnabled = true,
            triggers = listOf(Trigger.BatteryState(mode = BatteryTriggerMode.LEVEL_BELOW, thresholdPercent = 20)),
            actions = listOf(FlowAction.WaitDelay(delayMillis = 1000L))
        )
        val levelReq = TriggerCoordinator.computeForegroundRequirements(listOf(batteryLevelFlow), engineEnabled = true)
        assertTrue(levelReq.requiresService)
        assertTrue(levelReq.needsBatteryLevel)
        assertFalse(levelReq.needsCharging)
        assertFalse(levelReq.needsWifi)

        val manualOnlyFlow = AutomationFlow(
            name = "يدوي",
            isEnabled = true,
            triggers = listOf(Trigger.Manual()),
            actions = listOf(FlowAction.WaitDelay(delayMillis = 1000L))
        )
        val noFgsReq = TriggerCoordinator.computeForegroundRequirements(listOf(manualOnlyFlow), engineEnabled = true)
        assertFalse(noFgsReq.requiresService)
        assertEquals(0, noFgsReq.activeFlowCount)

        // Disabled engine turns off service regardless of triggers
        val disabledReq = TriggerCoordinator.computeForegroundRequirements(
            listOf(chargingOnlyFlow, wifiOnlyFlow, batteryLevelFlow),
            engineEnabled = false
        )
        assertFalse(disabledReq.requiresService)
        assertEquals(0, disabledReq.activeFlowCount)
        assertFalse(disabledReq.needsBatteryLevel)
        assertFalse(disabledReq.needsCharging)
        assertFalse(disabledReq.needsWifi)
    }

    @Test
    fun `P7 - Duration, timestamp formatting, and missing-permission badge mapping work cleanly`() {
        assertEquals("0 مللي ثانية", formatArabicDuration(-10L))
        assertEquals("450 مللي ثانية", formatArabicDuration(450L))
        assertEquals("2.5 ثانية", formatArabicDuration(2_500L))
        assertEquals("2 د و 5 ث", formatArabicDuration(125_000L))

        val formattedTs = formatArabicTimestamp(1_700_000_000_000L)
        assertTrue(formattedTs.contains("•"))
        assertTrue(formattedTs.isNotBlank())

        val partialLocationHealth = PermissionHealthSnapshot(
            accessibilityEnabled = true,
            notificationListenerEnabled = false,
            dndAccessGranted = true,
            batteryOptimizationIgnored = true,
            fineLocationGranted = true,
            backgroundLocationGranted = false,
            exactAlarmGranted = true,
            postNotificationsGranted = true,
            shizukuStatus = ShizukuStatus.STOPPED
        )
        assertTrue(RequiredPermissionBadge.ACCESSIBILITY.isGrantedIn(partialLocationHealth))
        assertFalse(RequiredPermissionBadge.NOTIFICATION_LISTENER.isGrantedIn(partialLocationHealth))
        assertTrue(RequiredPermissionBadge.DND_ACCESS.isGrantedIn(partialLocationHealth))
        assertTrue(RequiredPermissionBadge.LOCATION.isGrantedIn(partialLocationHealth))
        assertFalse(RequiredPermissionBadge.BACKGROUND_LOCATION.isGrantedIn(partialLocationHealth))
        assertTrue(RequiredPermissionBadge.EXACT_ALARM.isGrantedIn(partialLocationHealth))
        assertFalse(RequiredPermissionBadge.SHIZUKU.isGrantedIn(partialLocationHealth))

        val fullHealth = partialLocationHealth.copy(
            backgroundLocationGranted = true,
            shizukuStatus = ShizukuStatus.READY
        )
        assertTrue(RequiredPermissionBadge.BACKGROUND_LOCATION.isGrantedIn(fullHealth))
        assertTrue(RequiredPermissionBadge.SHIZUKU.isGrantedIn(fullHealth))
    }

    @Test
    fun `P8 - ExecutionLogDao insertAndTrimIfNeeded throttles trimming and keeps newest rows`() =
        runBlocking {
            fun makeLog(ts: Long) = ExecutionLogEntity(
                flowId = "f1",
                flowName = "اختبار",
                triggerSummary = "يدوي",
                status = "SUCCESS",
                summaryMessage = "ok",
                stepsJson = "[]",
                startedAt = ts,
                durationMillis = 10L
            )

            // With keepCount = 5 and trimSlack = 2, up to 7 logs are kept without unnecessary delete queries
            for (i in 1..7) {
                executionLogDao.insertAndTrimIfNeeded(makeLog(i * 1000L), keepCount = 5, trimSlack = 2)
            }
            assertEquals(7, executionLogDao.countLogs())

            // On the 8th insert (> 5 + 2), it trims cleanly back to the 5 newest rows (4000..8000)
            executionLogDao.insertAndTrimIfNeeded(makeLog(8000L), keepCount = 5, trimSlack = 2)
            assertEquals(5, executionLogDao.countLogs())
            val remainingTimestamps = executionLogRepository.observeRecentLogs(limit = 20).first()
                .map { it.startedAt }
            assertEquals(listOf(8000L, 7000L, 6000L, 5000L, 4000L), remainingTimestamps)
        }
}
