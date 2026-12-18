package com.example

import android.content.Context
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.BackupOperationResult
import com.example.data.backup.JsonBackupManager
import com.example.data.backup.RestoreMode
import com.example.data.local.MasarDatabase
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.repository.FlowRepository
import com.example.data.repository.VariableRepository
import com.example.domain.engine.ShizukuManager
import com.example.domain.engine.VariableInterpolator
import com.example.domain.engine.executors.HttpRequestExecutor
import com.example.domain.model.AutomationFlow
import com.example.domain.model.Condition
import com.example.domain.model.FlowAction
import com.example.domain.model.MasarJson
import com.example.domain.model.NetworkConditionType
import com.example.domain.model.Trigger
import com.example.domain.model.VariableType
import com.example.domain.templates.MasarTemplates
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
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.StringReader

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Batch1CriticalFixesTest {

    private lateinit var context: Context
    private lateinit var database: MasarDatabase
    private lateinit var flowRepository: FlowRepository
    private lateinit var variableRepository: VariableRepository
    private lateinit var backupManager: JsonBackupManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, MasarDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        flowRepository = FlowRepository(database.flowDao())
        variableRepository = VariableRepository(database.variableDao())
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
    fun `C1 - all templates and NetworkBluetooth plus SetVariable serialize without discriminator collision`() {
        for (template in MasarTemplates.all) {
            val flow = template.buildFlow()
            val entity = flow.toEntity()
            val restored = entity.toDomain()
            assertEquals(flow.name, restored.name)
            assertEquals(flow.triggers.size, restored.triggers.size)
            assertEquals(flow.conditions.size, restored.conditions.size)
            assertEquals(flow.actions.size, restored.actions.size)
        }

        val complexFlow = AutomationFlow(
            name = "اختبار التسلسل",
            triggers = listOf(Trigger.Manual()),
            conditions = listOf(
                Condition.NetworkBluetooth(
                    type = NetworkConditionType.WIFI_CONNECTED,
                    expectedSsid = "HomeWifi"
                )
            ),
            actions = listOf(
                FlowAction.SetVariable(
                    name = "counter",
                    valueTemplate = "42",
                    type = VariableType.INT,
                    persistent = true
                )
            )
        )

        val json = MasarJson.instance.encodeToString(AutomationFlow.serializer(), complexFlow)
        val decoded = MasarJson.instance.decodeFromString(AutomationFlow.serializer(), json)
        assertEquals(complexFlow.conditions.size, decoded.conditions.size)
        assertEquals(complexFlow.actions.size, decoded.actions.size)
    }

    @Test
    fun `C3 - ShizukuManager process runner enforces timeout and drains concurrent stdout stderr without deadlock`() =
        runBlocking {
            val startMs = System.currentTimeMillis()
            val hanging = ProcessBuilder("sh", "-c", "sleep 15").start()
            val timeoutRes = ShizukuManager.runProcessWithTimeout(
                process = hanging,
                timeoutSeconds = 1L
            )
            val elapsedMs = System.currentTimeMillis() - startMs

            assertFalse(timeoutRes.success)
            assertEquals(-2, timeoutRes.exitCode)
            assertTrue("Process should terminate quickly on timeout, took ${elapsedMs}ms", elapsedMs < 5_000L)

            // Large simultaneous stdout & stderr output (> 80 KB each) must not deadlock or OOM
            val noisy = ProcessBuilder(
                "sh",
                "-c",
                "head -c 90000 /dev/zero | tr '\\0' 'A'; head -c 90000 /dev/zero | tr '\\0' 'E' >&2"
            ).start()
            val noisyRes = ShizukuManager.runProcessWithTimeout(
                process = noisy,
                timeoutSeconds = 5L,
                maxOutputChars = 4_096
            )
            assertTrue(noisyRes.success)
            assertEquals(4_096, noisyRes.output.length)
        }

    @Test
    fun `C4 - shell interpolation neutralizes command injection across unquoted single and double quotes`() =
        runBlocking {
            val malicious = "hello'; echo INJECTED_1; \"$(echo INJECTED_2)\" `echo INJECTED_3`"
            val vars = mapOf("notif_text" to malicious)

            val templates = listOf(
                "printf '%s' {notif_text}",
                "printf '%s' '{notif_text}'",
                "printf '%s' \"Msg: {notif_text}!\""
            )

            val expectedOutputs = listOf(
                malicious,
                malicious,
                "Msg: $malicious!"
            )

            templates.zip(expectedOutputs).forEach { (tpl, expected) ->
                val safeCmd = VariableInterpolator.interpolateForShell(tpl, vars)
                val proc = ProcessBuilder("sh", "-c", safeCmd).start()
                val res = ShizukuManager.runProcessWithTimeout(proc, timeoutSeconds = 3L)
                assertTrue("Command failed for template: $tpl", res.success)
                assertEquals(expected, res.output)
            }
        }

    @Test
    fun `C6 - backup manager rejects unrelated JSON without wiping data and bounds memory streams`() =
        runBlocking {
            val existingFlow = MasarTemplates.all.first().buildFlow()
            flowRepository.saveFlow(existingFlow)
            variableRepository.setVariable("user_key", "keep_me", VariableType.STRING)

            // Arbitrary empty JSON object must NOT pass validation or delete existing user flows
            val invalidRes = backupManager.importFromJsonString("{}", RestoreMode.REPLACE_ALL)
            assertTrue(invalidRes is BackupOperationResult.Error)
            assertEquals(1, flowRepository.getAllFlowsOnce().size)
            assertEquals(1, variableRepository.getAllVariablesOnce().size)

            // Valid export & transactional REPLACE_ALL restore
            val exportedJson = backupManager.exportToJsonString()
            flowRepository.deleteAllFlows()
            assertEquals(0, flowRepository.getAllFlowsOnce().size)

            val restoreRes = backupManager.importFromJsonString(exportedJson, RestoreMode.REPLACE_ALL)
            assertTrue(restoreRes is BackupOperationResult.ImportSuccess)
            assertEquals(1, flowRepository.getAllFlowsOnce().size)

            // Bounded stream readers cap oversized inputs
            val oversizedStream = ByteArrayInputStream(ByteArray(2_048) { 'x'.code.toByte() })
            val boundedBytes = JsonBackupManager.readStreamBoundedBytes(oversizedStream, maxBytes = 1_024)
            assertTrue(boundedBytes is JsonBackupManager.Companion.BoundedReadResult.TooLarge)

            val boundedHttp = HttpRequestExecutor.readBoundedResponseText(
                StringReader("A".repeat(10_000)),
                maxChars = 512
            )
            assertEquals(512, boundedHttp.length)
        }

    @Test
    fun `C7 - FileProvider resolves files inside external masar_files directory`() {
        val baseDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "masar_files")
        baseDir.mkdirs()
        val targetFile = File(baseDir, "bank_notifications.txt").apply {
            writeText("test entry")
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            targetFile
        )
        assertNotNull(uri)
    }
}
