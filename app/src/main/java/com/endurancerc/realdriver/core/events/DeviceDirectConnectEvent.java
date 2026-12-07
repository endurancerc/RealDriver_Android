package com.endurancerc.realdriver.core.events;

import android.hardware.usb.UsbDevice;

/**
 * Posted by CallActivity when it receives onNewIntent(USB_DEVICE_ATTACHED).
 * Android has already granted permission via the manifest device_filter at this
 * point, so the service can open the connection immediately.
 */
public class DeviceDirectConnectEvent {
    private final UsbDevice device;

    public DeviceDirectConnectEvent(UsbDevice device) {
        this.device = device;
    }

    public UsbDevice getDevice() {
        return device;
    }
}
