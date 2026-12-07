package com.endurancerc.realdriver.core.services;

import java.util.LinkedList;
import java.util.List;

import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;

import com.endurancerc.realdriver.core.Consts;
import com.endurancerc.realdriver.core.events.DeviceDirectConnectEvent;
import com.endurancerc.realdriver.core.events.DevicePermissionNeededEvent;
import com.endurancerc.realdriver.core.events.PrepareDevicesListEvent;
import com.endurancerc.realdriver.core.events.SelectDeviceEvent;
import com.endurancerc.realdriver.core.events.USBDataSendEvent;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public abstract class AbstractUSBHIDService extends Service {

	private static final String TAG = AbstractUSBHIDService.class.getCanonicalName();

	public static final int SERVO_CONTROLLER_VID = 0x0925;
	public static final int SERVO_CONTROLLER_PID = 0x1299;

	public static final int REQUEST_GET_REPORT = 0x01;
	public static final int REQUEST_SET_REPORT = 0x09;
	public static final int REPORT_TYPE_INPUT = 0x0100;
	public static final int REPORT_TYPE_OUTPUT = 0x0200;
	public static final int REPORT_TYPE_FEATURE = 0x0300;

	private USBThreadDataReceiver usbThreadDataReceiver;

	private final Handler uiHandler        = new Handler();
	private final Handler reconnectHandler = new Handler();

	private static final int RECONNECT_POLL_MS = 500;
	private volatile boolean isPollingForDevice = false;

	private final Runnable reconnectRunnable = new Runnable() {
		@Override
		public void run() {
			if (!isPollingForDevice) return;
			for (UsbDevice d : mUsbManager.getDeviceList().values()) {
				if (d.getVendorId() == SERVO_CONTROLLER_VID
						&& d.getProductId() == SERVO_CONTROLLER_PID) {
					isPollingForDevice = false;
					if (mUsbManager.hasPermission(d)) {
						connectToDevice(d);
					} else {
						// No cached permission — request it; the broadcast receiver
						// or activity handler will finish the connection.
						mUsbManager.requestPermission(d, mPermissionIntent);
					}
					return;
				}
			}
			reconnectHandler.postDelayed(this, RECONNECT_POLL_MS);
		}
	};

	private void startReconnectPolling() {
		if (!isPollingForDevice) {
			isPollingForDevice = true;
			reconnectHandler.postDelayed(reconnectRunnable, RECONNECT_POLL_MS);
		}
	}

	private void stopReconnectPolling() {
		isPollingForDevice = false;
		reconnectHandler.removeCallbacks(reconnectRunnable);
	}

	private List<UsbInterface> interfacesList = null;

	private UsbManager mUsbManager;
	private UsbDeviceConnection connection;
	private UsbDevice device;

	public boolean connected;

	private IntentFilter filter;
	private PendingIntent mPermissionIntent;

	private boolean sendedDataType;

	protected EventBus eventBus = EventBus.getDefault();

	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	@Override
	public void onCreate() {
		super.onCreate();
		mUsbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
		mPermissionIntent = PendingIntent.getBroadcast(this, 0, new Intent(Consts.ACTION_USB_PERMISSION), PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_ALLOW_UNSAFE_IMPLICIT_INTENT : 0));
		filter = new IntentFilter(Consts.ACTION_USB_PERMISSION);
		filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
		filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
		filter.addAction(Consts.ACTION_USB_SHOW_DEVICES_LIST);
		filter.addAction(Consts.ACTION_USB_DATA_TYPE);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			registerReceiver(mUsbReceiver, filter, Context.RECEIVER_EXPORTED);
		} else {
			registerReceiver(mUsbReceiver, filter);
		}
		eventBus.register(this);
		autoConnectServoController();
	}

	private void autoConnectServoController() {
		for (UsbDevice d : mUsbManager.getDeviceList().values()) {
			if (d.getVendorId() == SERVO_CONTROLLER_VID && d.getProductId() == SERVO_CONTROLLER_PID) {
				stopReconnectPolling();
				if (mUsbManager.hasPermission(d)) {
					connectToDevice(d);
				} else {
					mUsbManager.requestPermission(d, mPermissionIntent);
				}
				break;
			}
		}
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		String action = intent.getAction();
		if (Consts.ACTION_USB_DATA_TYPE.equals(action)) {
			sendedDataType = intent.getBooleanExtra(Consts.ACTION_USB_DATA_TYPE, false);
		}
		onCommand(intent, action, flags, startId);
		return START_REDELIVER_INTENT;
	}

	@Override
	public void onDestroy() {
		stopReconnectPolling();
		eventBus.unregister(this);
		super.onDestroy();
		if (usbThreadDataReceiver != null) {
			usbThreadDataReceiver.stopThis();
		}
		unregisterReceiver(mUsbReceiver);
	}

	private class USBThreadDataReceiver extends Thread {

		private volatile boolean isStopped;

		public USBThreadDataReceiver() {
		}

		@Override
		public void run() {
			try {
				if (connection != null) {
					while (!isStopped) {
						for (UsbInterface intf: interfacesList) {
							for (int i = 0; i < intf.getEndpointCount(); i++) {
								UsbEndpoint endPointRead = intf.getEndpoint(i);
								if (UsbConstants.USB_DIR_IN == endPointRead.getDirection()) {
									final byte[] buffer = new byte[endPointRead.getMaxPacketSize()];
									final int status = connection.bulkTransfer(endPointRead, buffer, buffer.length, 100);
									if (status > 0) {
										uiHandler.post(new Runnable() {
											@Override
											public void run() {
												onUSBDataReceive(buffer);
											}
										});
									} else {
										int transfer = connection.controlTransfer(0xA0, REQUEST_GET_REPORT, REPORT_TYPE_OUTPUT, 0x00, buffer, buffer.length, 100);
										if (transfer > 0) {
											uiHandler.post(new Runnable() {
												@Override
												public void run() {
													onUSBDataReceive(buffer);
												}
											});
										}
									}
								}
							}
						}
					}
				}
			} catch (Exception e) {
				Log.e(TAG, "Error in receive thread", e);
			}
		}

		public void stopThis() {
			isStopped = true;
		}
	}

	/** Called when CallActivity receives onNewIntent(USB_DEVICE_ATTACHED). */
	@Subscribe(threadMode = ThreadMode.MAIN)
	public void onEvent(DeviceDirectConnectEvent event) {
		UsbDevice dev = event.getDevice();
		if (dev == null) return;
		if (mUsbManager.hasPermission(dev)) {
			connectToDevice(dev);
		} else {
			// Fallback: ask for permission via the service's PendingIntent
			mUsbManager.requestPermission(dev, mPermissionIntent);
		}
	}

	@Subscribe(threadMode = ThreadMode.MAIN)
	public void onEventMainThread(USBDataSendEvent event){
		sendData(event.getData(), sendedDataType);
	}

	@Subscribe(threadMode = ThreadMode.MAIN)
	public void onEvent(SelectDeviceEvent event) {
		device = (UsbDevice) mUsbManager.getDeviceList().values().toArray()[event.getDevice()];
		mUsbManager.requestPermission(device, mPermissionIntent);
	}

	@Subscribe(threadMode = ThreadMode.MAIN)
	public void onEventMainThread(PrepareDevicesListEvent event) {
        mUsbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        List<CharSequence> list = new LinkedList<CharSequence>();
        for (UsbDevice usbDevice : mUsbManager.getDeviceList().values()) {
            list.add(onBuildingDevicesList(usbDevice));
        }
        final CharSequence devicesName[] = new CharSequence[mUsbManager.getDeviceList().size()];
        list.toArray(devicesName);
		onShowDevicesList(devicesName);
    }

	//private void sendData(String data, boolean sendAsString) {
	private void sendData(byte[] data, boolean sendAsString) {
		//if (device != null && mUsbManager.hasPermission(device) && !data.isEmpty()) {
		if (device != null && mUsbManager.hasPermission(device) && data.length > 0) {
			// Try interrupt/bulk OUT endpoint first
			boolean sent = false;
			for (UsbInterface intf: interfacesList) {
				for (int i = 0; i < intf.getEndpointCount(); i++) {
					UsbEndpoint endPointWrite = intf.getEndpoint(i);
					if (UsbConstants.USB_DIR_OUT == endPointWrite.getDirection()) {
						onUSBDataSending(data);
						int status = connection.bulkTransfer(endPointWrite, data, data.length, 250);
						onUSBDataSended(status, data);
						sent = true;
					}
				}
			}
			// If no OUT endpoint found (common for pure HID devices), fall back to
			// HID SET_REPORT control transfer (bmRequestType=0x21, bRequest=0x09)
			if (!sent) {
				eventBus.post(new com.endurancerc.realdriver.core.events.LogMessageEvent("No OUT endpoint — trying HID SET_REPORT"));
				for (int ifIdx = 0; ifIdx < device.getInterfaceCount(); ifIdx++) {
					onUSBDataSending(data);
					int status = connection.controlTransfer(
							0x21,        // bmRequestType: Host→Device, Class, Interface
							0x09,        // bRequest: SET_REPORT
							0x0200,      // wValue: Output Report type (0x02), Report ID 0
							ifIdx,       // wIndex: interface number
							data, data.length, 250);
					onUSBDataSended(status, data);
					if (status >= 0) break; // stop on first successful interface
				}
			}
		}
	}

	/**
	 * receives the permission request to connect usb devices
	 */
	private final BroadcastReceiver mUsbReceiver = new BroadcastReceiver() {
		public void onReceive(Context context, Intent intent) {
			String action = intent.getAction();
			if (Consts.ACTION_USB_PERMISSION.equals(action)) {
				setDevice(intent);
			}
			if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
				UsbDevice attached = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
						? intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice.class)
						: (UsbDevice) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
				if (attached != null) {
					onDeviceConnected(attached);
					if (attached.getVendorId() == SERVO_CONTROLLER_VID && attached.getProductId() == SERVO_CONTROLLER_PID) {
						if (mUsbManager.hasPermission(attached)) {
							// Permission already granted — connect immediately, no dialog needed
							connectToDevice(attached);
						} else {
							// No permission yet — ask the activity to request it from a
							// visible, focusable window so the system dialog appears correctly
							eventBus.post(new DevicePermissionNeededEvent(attached));
						}
					}
				}
			}
			if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
				if (device != null) {
					UsbDevice detached = device;
					device = null;
					if (usbThreadDataReceiver != null) {
						usbThreadDataReceiver.stopThis();
						usbThreadDataReceiver = null;
					}
					if (connection != null) {
						connection.close();
						connection = null;
					}
					interfacesList = null;
					connected = false;
					onDeviceDisconnected(detached);
					// Start polling so we reconnect the moment the device reappears
					startReconnectPolling();
				}
			}
		}

		private void setDevice(Intent intent) {
			synchronized (this) {
				device = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
						? intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice.class)
						: (UsbDevice) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
				Log.d(TAG, "Broadcast received. Device: " + device);
				if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
					Log.d(TAG, "Permission granted for device: " + device.getDeviceName());
					onDeviceSelected(device);
					connection = mUsbManager.openDevice(device);
					if (connection == null) {
						return;
					}
					interfacesList = new LinkedList<>();
					for (int i = 0; i < device.getInterfaceCount(); i++) {
						UsbInterface intf = device.getInterface(i);
						connection.claimInterface(intf, true);
						interfacesList.add(intf);
					}
					connected = true;
					usbThreadDataReceiver = new USBThreadDataReceiver();
					usbThreadDataReceiver.start();
					onDeviceAttached(device);
				} else {
					Log.e(TAG, "Permission denied for the USB HID device");
				}
			}
		}
	};

	/**
	 * Opens a connection to the device directly. Call this only when
	 * mUsbManager.hasPermission(dev) is already true.
	 */
	private void connectToDevice(UsbDevice dev) {
		synchronized (this) {
			stopReconnectPolling();
			// Clean up any stale state first
			if (usbThreadDataReceiver != null) {
				usbThreadDataReceiver.stopThis();
				usbThreadDataReceiver = null;
			}
			if (connection != null) {
				connection.close();
				connection = null;
			}
			device = dev;
			onDeviceSelected(dev);
			connection = mUsbManager.openDevice(dev);
			if (connection == null) {
				Log.e(TAG, "openDevice returned null for " + dev.getDeviceName());
				return;
			}
			interfacesList = new LinkedList<>();
			for (int i = 0; i < dev.getInterfaceCount(); i++) {
				UsbInterface intf = dev.getInterface(i);
				connection.claimInterface(intf, true);
				interfacesList.add(intf);
			}
			connected = true;
			usbThreadDataReceiver = new USBThreadDataReceiver();
			usbThreadDataReceiver.start();
			onDeviceAttached(dev);
		}
	}

	public void onCommand(Intent intent, String action, int flags, int startId) {
	}

	public void onUSBDataReceive(byte[] buffer) {
	}

	public void onDeviceConnected(UsbDevice device) {
	}

	public void onDeviceDisconnected(UsbDevice device) {
	}

	public void onDeviceSelected(UsbDevice device) {
	}

	public void onDeviceAttached(UsbDevice device) {
	}

	public void onShowDevicesList(CharSequence[] deviceName) {
	}

	public CharSequence onBuildingDevicesList(UsbDevice usbDevice) {
		return null;
	}


	public void onUSBDataSending(byte[] data) { }

	public void onUSBDataSended(int status, byte[] out) {
	}

	public void onSendingError(Exception e) {
	}

}