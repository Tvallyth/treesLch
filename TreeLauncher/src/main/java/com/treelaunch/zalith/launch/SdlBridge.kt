/*
 * Tree Launcher
 * Copyright (C) 2026 De Vyc.jq and contributors
 *
 * Adapted from Zalith Launcher 2 (com.movtery.zalithlauncher.game.sdl.SdlBridge),
 * Copyright (C) 2025-2026 MovTery <movtery228@qq.com> and contributors,
 * GNU General Public License v3.0 or later.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.treelaunch.zalith.launch

import android.app.Activity
import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.Surface
import android.view.ViewGroup
import androidx.annotation.Keep
import androidx.annotation.MainThread
import com.treelaunch.zalith.feature.log.Logging
import org.libsdl.app.HIDDeviceManager
import org.libsdl.app.SDL
import org.libsdl.app.SDLActivity
import org.libsdl.app.SDLControllerManager
import org.libsdl.app.SDLSurface
import org.lwjgl.glfw.CallbackBridge
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong

/**
 * Owns the SDL integration state shared by the launcher and game JVM.
 * SDL is embedded (org.libsdl.app) without running SDLActivity as the game
 * Activity: the existing game Surface is bound via [prepareSurface].
 */
@Keep
object SdlBridge {
    private const val TAG = "SdlBridge"

    init {
        runCatching { System.loadLibrary("pojavexec") }
    }

    private val composeFocusCounter = AtomicLong(0)

    private var activityRef: WeakReference<Activity>? = null
    private var layoutRef: WeakReference<ViewGroup>? = null
    private var currentSurface: Surface? = null
    private var currentSource: Any? = null
    private var surfaceGeneration = 0L
    private var jniReady = false
    private var sdlInitialized = false

    @Volatile
    private var hidAcquired = false

    @Volatile
    private var inputListenerRegistered = false

    @JvmStatic
    @Synchronized
    fun setupJNI(): Boolean {
        if (jniReady) return true
        SDL.setupJNI()
        jniReady = true
        acquireHIDDeviceManager()
        val devicesSynced = SDLControllerManager.pollInputDevicesSafely("jni-setup")
        Logging.i(TAG, "Input devices synced after SDL JNI setup: $devicesSynced")
        return true
    }

    private fun acquireHIDDeviceManager() {
        if (hidAcquired) return
        if (!SDLActivity.nativeIsHIDAPIEnabled()) return
        val context = SDL.getContext() ?: return
        hidAcquired = true
        try {
            HIDDeviceManager.acquire(context)
            Logging.i(TAG, "HIDDeviceManager acquired, USB/BT hotplug monitoring enabled")
        } catch (t: Throwable) {
            Logging.w(TAG, "HIDDeviceManager acquire failed", t)
        }
    }

    private fun registerInputDeviceListener(context: Context) {
        if (inputListenerRegistered) return
        val inputManager = context.getSystemService(InputManager::class.java) ?: return
        inputListenerRegistered = true
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = syncInputDevices("added", deviceId)
            override fun onInputDeviceRemoved(deviceId: Int) = syncInputDevices("removed", deviceId)
            override fun onInputDeviceChanged(deviceId: Int) = syncInputDevices("changed", deviceId)
        }
        inputManager.registerInputDeviceListener(listener, null)
    }

    private fun isGamepadDevice(device: InputDevice): Boolean {
        val sources = device.sources
        return sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
    }

    private fun syncInputDevices(action: String, deviceId: Int) {
        if (!sdlEnabled) return
        val device = InputDevice.getDevice(deviceId)
        if (device != null && !isGamepadDevice(device)) return
        Logging.i(TAG, "Input device $action: ${device?.descriptor ?: deviceId}")
        if (action == "removed") {
            SDLControllerManager.removeInputDeviceSafely(action, deviceId)
        } else {
            SDLControllerManager.pollInputDevicesSafely(action)
        }
    }

    @JvmStatic
    @Synchronized
    fun markSdlInitialized(): Boolean {
        if (sdlInitialized) return false
        sdlInitialized = true
        return true
    }

    @JvmStatic
    @Synchronized
    fun clearSdlInitialized() {
        sdlInitialized = false
    }

    @JvmStatic
    @Volatile
    var sdlEnabled: Boolean = false

    /** SDL IME auto-show: Tree has no separate setting; game text input shows the IME. */
    @JvmStatic
    fun getSdlImeAutoShowEnabled(): Boolean = true

    @JvmStatic
    @MainThread
    fun prepareSurface(activity: Activity, surface: Surface, layout: ViewGroup?, source: Any? = null) {
        activityRef = WeakReference(activity)
        layoutRef = WeakReference(layout)
        currentSurface = surface
        currentSource = source
        surfaceGeneration++
        registerInputDeviceListener(activity)
        if (SDLActivity.getSDLSurface() == null) {
            SDL.initialize()
            SDL.setContext(activity)
            SDLActivity.externalInitialize(SDLSurface(activity), layout, surface)
        } else {
            SDLSurface.setNativeSurface(surface)
        }
    }

    @JvmStatic
    fun requestComposeFocus() {
        composeFocusCounter.incrementAndGet()
    }

    @JvmStatic
    @MainThread
    fun beginSurfaceDestroy(source: Any?, surface: Surface?): Boolean =
        source != null && currentSource === source && surface != null && currentSurface === surface

    @JvmStatic
    @MainThread
    fun unregisterSurface(surface: Surface?) {
        if (surface != null && currentSurface === surface) {
            currentSurface = null
            currentSource = null
        }
    }

    @JvmStatic
    @MainThread
    @Synchronized
    fun reset() {
        currentSurface = null
        currentSource = null
        surfaceGeneration = 0L
        activityRef = null
        layoutRef = null
        jniReady = false
        sdlInitialized = false
        sdlEnabled = false
        CallbackBridge.clearSdlBridgeState()
        SDLSurface.clearNativeSurface()
        SDL.initialize()
    }

    @JvmStatic
    external fun initializeControllerSubsystems()

    @JvmStatic
    external fun isSdlRenderActive(): Boolean

    @JvmStatic
    external fun setNativeTextInputActive(active: Boolean): Boolean

    @JvmStatic
    external fun isNativeTextInputActive(): Boolean
}
