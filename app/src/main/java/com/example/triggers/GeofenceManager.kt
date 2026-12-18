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
import com.example.MasarApplication
import com.example.domain.model.AutomationFlow
import com.example.domain.model.Trigger
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Trigger #4 Manager: registers and updates battery-friendly hardware geofences via Play Services GeofencingClient.
 */
class GeofenceManager(private val context: Context) {

    companion object {
        private const val GEOFENCE_REQUEST_CODE = 7721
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

    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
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

        val app = context.applicationContext as? MasarApplication ?: return
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                for (requestId in triggeredIds) {
                    val parts = requestId.split("::")
                    if (parts.size == 2) {
                        app.container.triggerDispatcher.dispatchGeofenceTransition(
                            flowId = parts[0],
                            triggerId = parts[1],
                            entered = isEnter
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
