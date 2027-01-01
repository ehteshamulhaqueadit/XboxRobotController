package com.solarsweep.xboxrobot;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Bundle;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;

public final class MainActivity extends Activity implements InputManager.InputDeviceListener {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final long SEND_INTERVAL = 50L;
    private static final Frame ZERO = new Frame(0, 0, 0, 0);
    private volatile Frame frame = ZERO;
    private volatile boolean armed = false;
    private volatile long armTime = 0;
    private volatile long stopUntil = 0;
    private volatile Session session;
    private volatile int controllerId = -1;
    private boolean hasAxisSample = false;
    private TextView linkText, controllerText, axisText, armText;
    private Spinner deviceList;
    private final ArrayList<BluetoothDevice> paired = new ArrayList<>();
    private BluetoothAdapter adapter;
    private InputManager inputManager;

    private static final class Frame {
        final int lt, rt, lx, rx;
        Frame(int a, int b, int c, int d) { lt=a; rt=b; lx=c; rx=d; }
        boolean neutral() { return lt<=18 && rt<=18 && Math.abs(lx)<=25 && Math.abs(rx)<=25; }
        byte[] bytes() {
            return ("J,"+lt+","+rt+","+lx+","+rx+"\n").getBytes(StandardCharsets.US_ASCII);
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 35) getWindow().setDecorFitsSystemWindows(true);
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();
        inputManager = getSystemService(InputManager.class);
        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(20 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad * 2, pad, pad * 2);
        scroll.addView(layout);
        setContentView(scroll);
        TextView title = new TextView(this);
        title.setText("Xbox Robot Controller"); title.setTextSize(24); layout.addView(title);
        linkText = label(layout, "Bluetooth: disconnected");
        deviceList = new Spinner(this); layout.addView(deviceList);
        button(layout, "Refresh paired devices", v -> loadPaired());
        button(layout, "Connect selected device", v -> connectSelected());
        button(layout, "Disconnect", v -> disconnect("Disconnected"));
        controllerText = label(layout, "Gamepad: move a stick to detect");
        axisText = label(layout, "LT 0   RT 0   LX 0   RX 0");
        armText = label(layout, "Disarmed");
        label(layout, "LT: forward  •  RT: reverse\nLeft stick: steer while driving\nRight stick: rotate in place (overrides drive)\nA: arm with all controls released\nB: emergency stop");
        Button stop = button(layout, "STOP / DISARM", v -> disarm("Stopped"));
        stop.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffb71c1c));
        stop.setTextColor(0xffffffff);
        loadPaired();
    }

    private TextView label(LinearLayout parent, String content) {
        TextView text = new TextView(this); text.setText(content); text.setTextSize(16);
        text.setPadding(0, 12, 0, 12); parent.addView(text); return text;
    }
    private Button button(LinearLayout parent, String label, View.OnClickListener cb) {
        Button b = new Button(this); b.setText(label); b.setAllCaps(false); b.setOnClickListener(cb);
        parent.addView(b); return b;
    }

    private boolean permitted() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
            return false;
        }
        return true;
    }
    @Override public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        super.onRequestPermissionsResult(request, names, results);
        if (request==1 && results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED) loadPaired();
    }
    private void loadPaired() {
        if (!permitted()) return;
        if (adapter == null || !adapter.isEnabled()) { linkText.setText("Turn Bluetooth on in Android settings"); return; }
        paired.clear(); ArrayList<String> names = new ArrayList<>();
        int selected = 0;
        for (BluetoothDevice d : adapter.getBondedDevices()) {
            String name = d.getName();
            if (name != null && name.toUpperCase(java.util.Locale.ROOT).contains("HC-06")) selected = paired.size();
            paired.add(d); names.add((name == null ? "Unknown" : name) + "  " + d.getAddress());
        }
        deviceList.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        if (!paired.isEmpty()) deviceList.setSelection(selected);
        if (paired.isEmpty()) linkText.setText("Pair the HC-06 in Android Bluetooth settings first");
    }
    private void connectSelected() {
        if (!permitted() || adapter == null || !adapter.isEnabled()) return;
        int i = deviceList.getSelectedItemPosition();
        if (i < 0 || i >= paired.size()) return;
        disconnect("Connecting...");
        Session next = new Session(paired.get(i));
        session = next;
        new Thread(next, "HC06-serial").start();
    }
    private void disconnect(String reason) {
        disarm(reason);
        Session old = session; session = null;
        if (old != null) old.close();
        linkText.setText(reason);
    }
    private void disarm(String reason) {
        armed = false;
        stopUntil = android.os.SystemClock.elapsedRealtime()+400;
        armText.setText("Disarmed: " + reason);
    }
    private void arm() {
        Session s = session;
        if (s == null || !s.connected || controllerId == -1 || !hasAxisSample || !frame.neutral() ||
                android.os.SystemClock.elapsedRealtime() < stopUntil) {
            armText.setText("Release all controls, connect HC-06, then press A"); return;
        }
        armTime = android.os.SystemClock.elapsedRealtime();
        armed = true;
        armText.setText("Armed • B stops");
    }

    private final class Session implements Runnable {
        final BluetoothDevice device;
        volatile BluetoothSocket socket;
        volatile boolean closed, connected;
        Session(BluetoothDevice d) { device=d; }
        void close() {
            closed=true; connected=false;
            try { if (socket != null) socket.close(); } catch (IOException ignored) {}
        }
        @Override public void run() {
            String ending = "Disconnected";
            try {
                BluetoothSocket b = device.createRfcommSocketToServiceRecord(SPP);
                socket=b;
                if (closed || session != this) { close(); return; }
                b.connect();
                if (closed || session != this) return;
                OutputStream out = b.getOutputStream();
                connected=true;
                runOnUiThread(() -> { if (session == this) linkText.setText("Connected to " + device.getName()); });
                byte[] stop = "S\n".getBytes(StandardCharsets.US_ASCII);
                while (!closed && session == this) {
                    // Send neutral for 150 ms after A, allowing the Arduino to rearm.
                    if (!armed || InputDevice.getDevice(controllerId)==null) out.write(stop);
                    else if (android.os.SystemClock.elapsedRealtime()-armTime < 150) out.write(ZERO.bytes());
                    else out.write(frame.bytes());
                    out.flush();
                    Thread.sleep(SEND_INTERVAL);
                }
            } catch (IOException | SecurityException e) {
                ending = "Bluetooth connection lost/failed: " + e.getClass().getSimpleName();
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally {
                close();
                final String message = ending;
                runOnUiThread(() -> { if (session == this) disconnect(message); });
            }
        }
    }

    private boolean selectController(InputDevice device) {
        if (device == null) return false;
        if (controllerId != -1 && controllerId != device.getId()) return false;
        if (controllerId == -1) {
            controllerId=device.getId(); frame=ZERO; hasAxisSample=false;
            controllerText.setText("Gamepad: " + device.getName());
        }
        return true;
    }
    private void showFrame(Frame f) {
        frame=f;
        axisText.setText("LT " + f.lt + "   RT " + f.rt + "   LX " + f.lx + "   RX " + f.rx);
    }
    private InputDevice.MotionRange range(InputDevice d, int axis) {
        return d.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK);
    }
    private int trigger(MotionEvent e, InputDevice d, int primary, int fallback, int old) {
        int axis = range(d, primary) != null ? primary : fallback;
        InputDevice.MotionRange r = range(d, axis);
        if (r == null || r.getRange() <= 0) return old;
        float n=(e.getAxisValue(axis)-r.getMin())/r.getRange();
        return Math.round(Math.max(0, Math.min(1, n))*255);
    }
    private int stick(MotionEvent e, InputDevice d, int axis) {
        InputDevice.MotionRange r=range(d, axis);
        if (r == null) return 0;
        float x=e.getAxisValue(axis);
        if (Math.abs(x)<=r.getFlat()) return 0;
        float n=x<0 ? x/Math.max(0.001f,-r.getMin()) : x/Math.max(0.001f,r.getMax());
        return Math.round(Math.max(-1,Math.min(1,n))*255);
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK &&
                e.getActionMasked() == MotionEvent.ACTION_MOVE && selectController(e.getDevice())) {
            InputDevice d=e.getDevice(); Frame old=frame;
            int lt=trigger(e,d,MotionEvent.AXIS_LTRIGGER,MotionEvent.AXIS_BRAKE,old.lt);
            int rt=trigger(e,d,MotionEvent.AXIS_RTRIGGER,MotionEvent.AXIS_GAS,old.rt);
            int lx=stick(e,d,MotionEvent.AXIS_X);
            int rightAxis=range(d,MotionEvent.AXIS_Z)!=null ? MotionEvent.AXIS_Z : MotionEvent.AXIS_RX;
            showFrame(new Frame(lt,rt,lx,stick(e,d,rightAxis)));
            hasAxisSample=true;
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD && selectController(e.getDevice())) {
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            if (!down && e.getAction()!=KeyEvent.ACTION_UP) return super.dispatchKeyEvent(e);
            int code=e.getKeyCode(); InputDevice d=e.getDevice(); Frame f=frame;
            if (code==KeyEvent.KEYCODE_BUTTON_A) { if (down && e.getRepeatCount()==0) arm(); return true; }
            if (code==KeyEvent.KEYCODE_BUTTON_B) { if (down) disarm("Xbox B"); return true; }
            if (code==KeyEvent.KEYCODE_BUTTON_L2 || code==KeyEvent.KEYCODE_BUTTON_R2) {
                if (code==KeyEvent.KEYCODE_BUTTON_L2 && range(d,MotionEvent.AXIS_LTRIGGER)==null && range(d,MotionEvent.AXIS_BRAKE)==null)
                    showFrame(new Frame(down?255:0,f.rt,f.lx,f.rx));
                if (code==KeyEvent.KEYCODE_BUTTON_R2 && range(d,MotionEvent.AXIS_RTRIGGER)==null && range(d,MotionEvent.AXIS_GAS)==null)
                    showFrame(new Frame(f.lt,down?255:0,f.lx,f.rx));
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override protected void onResume() { super.onResume(); if (inputManager!=null) inputManager.registerInputDeviceListener(this,null); }
    @Override protected void onPause() {
        disconnect("App left foreground");
        frame=ZERO; controllerId=-1; hasAxisSample=false;
        if (inputManager!=null) inputManager.unregisterInputDeviceListener(this);
        super.onPause();
    }
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus && armed && armText!=null) disarm("App lost focus");
    }
    @Override public void onInputDeviceAdded(int id) {}
    @Override public void onInputDeviceChanged(int id) {}
    @Override public void onInputDeviceRemoved(int id) {
        if (id==controllerId) {
            disarm("Gamepad disconnected"); frame=ZERO; controllerId=-1; hasAxisSample=false;
            controllerText.setText("Gamepad disconnected");
        }
    }
}
