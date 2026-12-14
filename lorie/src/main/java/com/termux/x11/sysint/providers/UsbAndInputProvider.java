package com.termux.x11.sysint.providers;

import android.content.Context;
import android.hardware.input.InputManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.view.InputDevice;

import androidx.annotation.NonNull;

import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.Map;

public final class UsbAndInputProvider {
    private final Context context;

    public UsbAndInputProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public SysIntResult getUsbDevices() {
        UsbManager usbManager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (usbManager == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "UsbManager unavailable");
        }

        JSONObject data = new JSONObject();
        try {
            Map<String, UsbDevice> devices = null;
            try {
                devices = usbManager.getDeviceList();
            } catch (RuntimeException ignored) {}
            JSONArray list = new JSONArray();
            if (devices != null) {
                for (UsbDevice dev : devices.values()) {
                    if (dev == null) continue;
                    try {
                        JSONObject item = new JSONObject();
                        item.put("deviceName", dev.getDeviceName());
                        item.put("deviceId", dev.getDeviceId());
                        item.put("vendorId", dev.getVendorId());
                        item.put("productId", dev.getProductId());
                        item.put("deviceClass", dev.getDeviceClass());
                        item.put("deviceSubclass", dev.getDeviceSubclass());
                        item.put("deviceProtocol", dev.getDeviceProtocol());
                        item.put("interfaceCount", dev.getInterfaceCount());
                        item.put("manufacturerName", dev.getManufacturerName());
                        item.put("productName", dev.getProductName());
                        item.put("hasPermission", usbManager.hasPermission(dev));
                        list.put(item);
                    } catch (RuntimeException ignored) {}
                }
            }
            data.put("deviceCount", list.length());
            data.put("devices", list);
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    public SysIntResult getInputDevices() {
        InputManager im = (InputManager) context.getSystemService(Context.INPUT_SERVICE);
        if (im == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "InputManager unavailable");
        }

        JSONObject data = new JSONObject();
        try {
            int[] ids = null;
            try {
                ids = im.getInputDeviceIds();
            } catch (RuntimeException ignored) {}
            JSONArray devicesArr = new JSONArray();
            int gamepads = 0;
            int styluses = 0;
            int keyboards = 0;
            int mice = 0;
            int touchpads = 0;

            if (ids != null) {
                for (int id : ids) {
                    InputDevice dev;
                    try {
                        dev = im.getInputDevice(id);
                    } catch (RuntimeException ignored) {
                        continue;
                    }
                    if (dev == null) continue;
                    int sources = dev.getSources();

                    boolean isGamepad = hasSource(sources, InputDevice.SOURCE_GAMEPAD)
                            || hasSource(sources, InputDevice.SOURCE_JOYSTICK);
                    boolean isStylus = hasSource(sources, InputDevice.SOURCE_STYLUS)
                            || hasSource(sources, InputDevice.SOURCE_BLUETOOTH_STYLUS);
                    boolean isMouse = hasSource(sources, InputDevice.SOURCE_MOUSE)
                            || hasSource(sources, InputDevice.SOURCE_MOUSE_RELATIVE);
                    boolean isTouchpad = hasSource(sources, InputDevice.SOURCE_TOUCHPAD);
                    boolean isKeyboard = (sources & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
                            && dev.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC;

                    if (isGamepad) gamepads++;
                    if (isStylus) styluses++;
                    if (isKeyboard) keyboards++;
                    if (isMouse) mice++;
                    if (isTouchpad) touchpads++;

                    JSONObject item = new JSONObject();
                    item.put("id", dev.getId());
                    item.put("name", dev.getName());
                    item.put("descriptor", dev.getDescriptor());
                    item.put("vendorId", dev.getVendorId());
                    item.put("productId", dev.getProductId());
                    item.put("isVirtual", dev.isVirtual());
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        item.put("isExternal", dev.isExternal());
                    }
                    item.put("sourcesMask", sources);
                    item.put("isGamepad", isGamepad);
                    item.put("isStylus", isStylus);
                    item.put("isMouse", isMouse);
                    item.put("isTouchpad", isTouchpad);
                    item.put("isAlphabeticKeyboard", isKeyboard);
                    item.put("isTouchscreen", hasSource(sources, InputDevice.SOURCE_TOUCHSCREEN));

                    List<InputDevice.MotionRange> ranges = dev.getMotionRanges();
                    item.put("motionRangeCount", ranges != null ? ranges.size() : 0);
                    if (isStylus) {
                        item.put("supportsPressure", dev.getMotionRange(android.view.MotionEvent.AXIS_PRESSURE) != null);
                        item.put("supportsTilt", dev.getMotionRange(android.view.MotionEvent.AXIS_TILT) != null);
                        item.put("supportsOrientation", dev.getMotionRange(android.view.MotionEvent.AXIS_ORIENTATION) != null);
                    }
                    devicesArr.put(item);
                }
            }

            data.put("deviceCount", devicesArr.length());
            data.put("gamepadCount", gamepads);
            data.put("stylusCount", styluses);
            data.put("keyboardCount", keyboards);
            data.put("mouseCount", mice);
            data.put("touchpadCount", touchpads);
            data.put("devices", devicesArr);
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    private static boolean hasSource(int sources, int flag) {
        return (sources & flag) == flag;
    }
}
