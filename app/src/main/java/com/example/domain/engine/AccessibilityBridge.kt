package com.example.domain.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Decoupled bridge allowing the Automation Engine's Action Executors to request
 * UI gestures, node clicks, and system screenshots from MasarAccessibilityService.
 */
interface AccessibilityActionBridge {
    suspend fun tapAt(x: Float, y: Float): ActionExecutionResult
    suspend fun clickNodeByText(targetText: String): ActionExecutionResult
    suspend fun clickNodeByViewId(viewId: String): ActionExecutionResult
    suspend fun takeScreenshot(): ActionExecutionResult
}

object AccessibilityBridgeHolder {
    @Volatile
    private var activeBridge: AccessibilityActionBridge? = null

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    fun attach(bridge: AccessibilityActionBridge) {
        activeBridge = bridge
        _isConnected.value = true
    }

    fun detach(bridge: AccessibilityActionBridge) {
        if (activeBridge === bridge) {
            activeBridge = null
            _isConnected.value = false
        }
    }

    fun current(): AccessibilityActionBridge? = activeBridge
}
