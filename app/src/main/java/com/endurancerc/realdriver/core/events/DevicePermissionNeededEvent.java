package com.endurancerc.realdriver.core.events;

import android.hardware.usb.UsbDevice;

/**
 * Fired when a matching USB device is attached but permission has not yet been
 * granted. The activity (which has a visible, focusable window) should handle
 * this by calling requestPermission so the system dialog appears correctly.
 */
public class DevicePermissionNeededEvent {
    private final UsbDevice device;

    public DevicePermissionNeededEvent(UsbDevice device) {
        this.device = device;
    }

    public UsbDevice getDevice() {
        return device;
    }
}
