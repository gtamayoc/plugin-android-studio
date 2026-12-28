package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbDevice
import com.intellij.util.messages.Topic

interface DeviceStateListener {
    companion object {
        val TOPIC = Topic.create("ADB Devices Changed", DeviceStateListener::class.java)
    }

    fun onDevicesUpdated(devices: List<AdbDevice>)
}
