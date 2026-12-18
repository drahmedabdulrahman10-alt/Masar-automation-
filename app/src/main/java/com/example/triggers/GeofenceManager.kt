package com.example.triggers

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.domain.model.AutomationFlow
import com.example.domain.model.Trigger
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices

/**
 * Trigger #4 Manager: registers and updates battery-friendly hardware geofences via Play Services GeofencingClient.
 */
class GeofenceManager(private val context: Context) {

    companion object {
        private const val GEOFENCE_REQUEST_CODE = 7721

        private val _missingPermission = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

        /** Non-null while geofence triggers exist but a required location permission is missing. */
        val missingPermission: kotlinx.coroutines.flow.StateFlow<String?> = _missingPermission
        private const val ACTION_GEOFENCE_EVENT = "com.example.masar.ACTION_GEOFENCE_EVENT"
    }

    private val geofencingClient: GeofencingClient by lazy {
        LocationServices.getGeofencingClient(context)
    }

    private fun buildGeofencePendingIntent(): PendingIntent {
        val intent = Intent(context, GeofenceBroadcastReceiver::class.java).apply {
            action = ACTION_GEOFENCE_EVENT
        }
        val mutabilityFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        return PendingIntent.getBroadcast(
            context,
            GEOFENCE_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or mutabilityFlag
        )
    }

    fun hasFineLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** "Allow all the time" — required (Android 10+) for geofence transitions while the app is closed. */
    fun hasBackgroundLocationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return hasFineLocationPermission()
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Geofencing is only usable with BOTH the precise and the background location permissions. */
    fun hasLocationPermission(): Boolean = hasFineLocationPermission() && hasBackgroundLocationPermission()

    /** Arabic explanation of what is missing, or null when ready. */
    fun missingPermissionMessage(): String? = when {
        !hasFineLocationPermission() -> "السياج الجغرافي يحتاج صلاحية الموقع الدقيق"
        !hasBackgroundLocationPermission() -> "السياج الجغرافي يحتاج السماح بالموقع «طوال الوقت» (الخلفية)"
        else -> null
    }

    @SuppressLint("MissingPermission")
    fun syncAllGeofences(enabledFlows: List<AutomationFlow>, engineEnabled: Boolean) {
        val pendingIntent = buildGeofencePendingIntent()

        val geofences = if (engineEnabled) {
            enabledFlows.flatMap { flow ->
                flow.triggers.filterIsInstance<Trigger.Geofence>().mapNotNull { trigger ->
                    var transitions = 0
                    if (trigger.triggerOnEnter) transitions = transitions or Geofence.GEOFENCE_TRANSITION_ENTER
                    if (trigger.triggerOnExit) transitions = transitions or Geofence.GEOFENCE_TRANSITION_EXIT
                    if (transitions == 0) return@mapNotNull null

                    Geofence.Builder()
                        .setRequestId("${flow.id}::${trigger.id}")
                        .setCircularRegion(
                            trigger.latitude.coerceIn(-90.0, 90.0),
                            trigger.longitude.coerceIn(-180.0, 180.0),
                            trigger.radiusMeters.coerceIn(50f, 50_000f)
                        )
                        .setExpirationDuration(Geofence.NEVER_EXPIRE)
                        .setTransitionTypes(transitions)
                        .build()
                }
            }
        } else {
            emptyList()
        }

        if (geofences.isNotEmpty()) {
            val missing = missingPermissionMessage()
            if (missing != null) {
                android.util.Log.w("GeofenceManager", missing)
                _missingPermission.value = missing
            } else {
                _missingPermission.value = null
            }
        } else {
            _missingPermission.value = null
        }

        // Always clear old geofences first to stay strictly synchronized
        runCatching {
            geofencingClient.removeGeofences(pendingIntent).addOnCompleteListener {
                if (geofences.isEmpty() || !hasLocationPermission()) return@addOnCompleteListener
                val request = GeofencingRequest.Builder()
                    .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
                    .addGeofences(geofences)
                    .build()
                runCatching {
                    geofencingClient.addGeofences(request, pendingIntent)
                }
            }
        }
    }
}

/**
 * BroadcastReceiver handling OS-delivered Geofence ENTER and EXIT transitions.
 */
class GeofenceBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) return

        val transition = event.geofenceTransition
        val isEnter = transition == Geofence.GEOFENCE_TRANSITION_ENTER
        val isExit = transition == Geofence.GEOFENCE_TRANSITION_EXIT
        if (!isEnter && !isExit) return

        val triggeredIds = event.triggeringGeofences?.map { it.requestId }.orEmpty()
        if (triggeredIds.isEmpty()) return

        for (requestId in triggeredIds) {
            val parts = requestId.split("::")
            if (parts.size == 2) {
                TriggerExecutionWorker.enqueueGeofenceTrigger(
                    context = context.applicationContext,
                    flowId = parts[0],
                    triggerId = parts[1],
                    entered = isEnter
                )
            }
        }
    }
}
