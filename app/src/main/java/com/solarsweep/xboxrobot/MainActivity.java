package com.solarsweep.xboxrobot;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.SparseIntArray;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;

public final class MainActivity extends Activity {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final long CHANGED_INTERVAL_MS=25, HEARTBEAT_MS=100;
    private static final long ARM_NEUTRAL_MS=150;
    private static final int BG=0xff101725, TEXT=0xffeaf0f8, MUTED=0xffa2afc1;
    private static final int GREEN=0xff279e69, RED=0xffcc4149;
    private static final Frame ZERO=new Frame(0,0,0,0);
    private volatile Frame frame=ZERO;
    private volatile Session session;
    private volatile boolean armed=false;
    private volatile long armTime=0, stopUntil=0;
    private BluetoothAdapter adapter;
    private final ArrayList<BluetoothDevice> paired=new ArrayList<>();
    private Spinner devices;
    private TextView linkText, armText;
    private TouchController controller;

    private static final class Frame {
        final int lt,rt,lx,rx;
        Frame(int lt,int rt,int lx,int rx) { this.lt=lt; this.rt=rt; this.lx=lx; this.rx=rx; }
        boolean neutral() { return lt==0 && rt==0 && lx==0 && rx==0; }
        static boolean same(Frame a, Frame b) {
            return a==b || (a!=null && b!=null && a.lt==b.lt && a.rt==b.rt && a.lx==b.lx && a.rx==b.rx);
        }
        byte[] bytes() { return ("J,"+lt+","+rt+","+lx+","+rx+"\n").getBytes(StandardCharsets.US_ASCII); }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        BluetoothManager manager=getSystemService(BluetoothManager.class);
        adapter=manager==null?null:manager.getAdapter();

        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        int pad=dp(10);
        root.setPadding(pad,pad,pad,pad);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(pad+insets.getSystemWindowInsetLeft(),pad+insets.getSystemWindowInsetTop(),
                    pad+insets.getSystemWindowInsetRight(),pad+insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(root);

        LinearLayout toolbar=new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(toolbar,new LinearLayout.LayoutParams(-1,-2));
        devices=new Spinner(this);
        toolbar.addView(devices,new LinearLayout.LayoutParams(0,dp(46),1));
        addButton(toolbar,"Refresh",0xff28364a,v->loadPaired());
        addButton(toolbar,"Connect",GREEN,v->connectSelected());
        addButton(toolbar,"Disconnect",0xff28364a,v->disconnect("Disconnected"));
        addButton(toolbar,"STOP",RED,v->disarm("Emergency stop"));

        LinearLayout status=new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(status,new LinearLayout.LayoutParams(-1,-2));
        linkText=label("HC-06 disconnected",MUTED);
        status.addView(linkText,new LinearLayout.LayoutParams(0,-2,1));
        armText=label("DISARMED",0xffffb5ae);
        armText.setGravity(Gravity.END);
        status.addView(armText,new LinearLayout.LayoutParams(-2,-2));

        controller=new TouchController(this);
        root.addView(controller,new LinearLayout.LayoutParams(-1,0,1));
        loadPaired();
    }

    private int dp(float n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private TextView label(String value,int color) {
        TextView text=new TextView(this);
        text.setText(value); text.setTextColor(color); text.setTextSize(14);
        text.setPadding(dp(4),dp(4),dp(4),dp(4));
        return text;
    }
    private void addButton(LinearLayout parent,String title,int color,View.OnClickListener action) {
        Button b=new Button(this);
        b.setText(title); b.setAllCaps(false); b.setTextColor(Color.WHITE);
        b.setTextSize(13); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setPadding(dp(8),0,dp(8),0);
        b.setBackgroundTintList(ColorStateList.valueOf(color)); b.setOnClickListener(action);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(48));
        lp.setMargins(dp(3),0,0,0); parent.addView(b,lp);
    }

    private boolean permitted() {
        if (Build.VERSION.SDK_INT>=31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},1);
            return false;
        }
        return true;
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] results) {
        super.onRequestPermissionsResult(request,names,results);
        if (request==1 && results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED) loadPaired();
    }
    private void loadPaired() {
        if (!permitted()) return;
        if (adapter==null || !adapter.isEnabled()) { linkText.setText("Enable Bluetooth in Android settings"); return; }
        paired.clear(); ArrayList<String> names=new ArrayList<>(); int index=0;
        for (BluetoothDevice d:adapter.getBondedDevices()) {
            String name=d.getName();
            if (name!=null && name.toUpperCase(Locale.ROOT).contains("HC-06")) index=paired.size();
            paired.add(d); names.add(name==null?d.getAddress():name);
        }
        ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,names);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        devices.setAdapter(a);
        if (!paired.isEmpty()) devices.setSelection(index);
        else linkText.setText("Pair HC-06 in Android settings, then Refresh");
    }
    private void connectSelected() {
        if (!permitted() || adapter==null || !adapter.isEnabled()) return;
        int i=devices.getSelectedItemPosition();
        if (i<0 || i>=paired.size()) return;
        disconnect("Connecting...");
        Session next=new Session(paired.get(i)); session=next;
        new Thread(next,"HC06-Serial").start();
    }
    private void disconnect(String reason) {
        disarm(reason);
        Session old=session; session=null;
        if (old!=null) old.close();
        if (linkText!=null) linkText.setText(reason);
    }
    private void disarm(String reason) {
        armed=false;
        frame=ZERO;
        stopUntil=SystemClock.elapsedRealtime()+350;
        if (controller!=null) controller.clearControls();
        if (armText!=null) {
            armText.setText("DISARMED • "+reason);
            armText.setTextColor(0xffffb5ae);
        }
    }
    private void arm() {
        if (armed) return;
        Session s=session;
        if (s==null || !s.connected || !frame.neutral() || !controller.controlsClear() || SystemClock.elapsedRealtime()<stopUntil) {
            armText.setText("Connect HC-06 and release all controls"); return;
        }
        armTime=SystemClock.elapsedRealtime();
        armed=true;
        armText.setText("ARMED • Touch B to stop");
        armText.setTextColor(0xff82e9b7);
        controller.postInvalidateOnAnimation();
    }

    private final class Session implements Runnable {
        final BluetoothDevice device;
        volatile BluetoothSocket socket;
        volatile boolean connected,closed;
        Session(BluetoothDevice device) { this.device=device; }
        void close() {
            closed=true; connected=false;
            try { if (socket!=null) socket.close(); } catch (IOException ignored){}
        }
        @Override public void run() {
            String ending="Disconnected";
            try {
                BluetoothSocket b=device.createRfcommSocketToServiceRecord(SPP);
                socket=b;
                if (closed || session!=this) return;
                b.connect();
                if (closed || session!=this) return;
                OutputStream out=b.getOutputStream();
                connected=true;
                runOnUiThread(()->{ if(session==this) linkText.setText("Connected: "+device.getName()); });
                byte[] stop="S\n".getBytes(StandardCharsets.US_ASCII);
                Frame previous=null;
                long lastSent=0;
                while (!closed && session==this) {
                    long now=SystemClock.elapsedRealtime();
                    // Read the latest state, not a queue of old touch samples.
                    Frame desired=!armed?null:(now-armTime<ARM_NEUTRAL_MS?ZERO:frame);
                    boolean changed=!Frame.same(previous,desired);
                    boolean urgentStop=desired==null && previous!=null;
                    // 40Hz maximum on changes; 10Hz heartbeat while held. Stop takes priority.
                    if(lastSent==0 || urgentStop || (changed && now-lastSent>=CHANGED_INTERVAL_MS) || now-lastSent>=HEARTBEAT_MS) {
                        out.write(desired==null?stop:desired.bytes());
                        previous=desired; lastSent=SystemClock.elapsedRealtime();
                    }
                    Thread.sleep(8);
                }
            } catch(IOException | SecurityException e) {
                ending="Bluetooth lost/failed: "+e.getClass().getSimpleName();
            } catch(InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                close(); final String message=ending;
                runOnUiThread(()->{ if(session==this) disconnect(message); });
            }
        }
    }

    // One lightweight, landscape Canvas handles rendering and simultaneous touch inputs.
    private final class TouchController extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final SparseIntArray roles=new SparseIntArray();
        final int NONE=0, LT=1, RT=2, LEFT=3, RIGHT=4, ARM=5, STOP=6;
        final int PANEL=0xff1b293c, TRACK=0xff263950, EDGE=0xff40556f, ACCENT=0xff61b5f6;
        final float CX_L=225, CX_R=775, CY=245, STICK_R=111;
        float scale=1, offsetX=0,offsetY=0;
        int lt,rt,lx,ly,rx,ry;
        TouchController(Context context) {
            super(context); setClickable(true);
            setContentDescription("Touch gamepad. Left stick drives and steers, right stick rotates, LT and RT control speed. A arms, B stops.");
        }
        boolean controlsClear(){ return roles.size()==0; }
        void clearControls(){
            roles.clear(); lt=rt=lx=ly=rx=ry=0; frame=ZERO; postInvalidateOnAnimation();
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            super.onSizeChanged(w,h,oldW,oldH);
            scale=Math.min(w/1000f,h/420f);
            if(scale<=0) scale=1;
            offsetX=(w-1000*scale)/2; offsetY=(h-420*scale)/2;
        }
        void fill(int color){ p.setStyle(Paint.Style.FILL); p.setColor(color); }
        void rect(Canvas c,float l,float t,float r,float b,float radius,int color){
            fill(color); c.drawRoundRect(l,t,r,b,radius,radius,p);
        }
        void circle(Canvas c,float x,float y,float r,int color){ fill(color); c.drawCircle(x,y,r,p); }
        void line(Canvas c,float x1,float y1,float x2,float y2,int color,float width){
            p.setColor(color); p.setStrokeWidth(width); c.drawLine(x1,y1,x2,y2,p);
        }
        void label(Canvas c,String text,float x,float y,float size,int color,boolean bold){
            fill(color); p.setTextSize(size); p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(bold?android.graphics.Typeface.DEFAULT_BOLD:android.graphics.Typeface.DEFAULT);
            c.drawText(text,x,y,p);
        }
        void triggerDraw(Canvas c,float x,float right,String name,int value,int color){
            rect(c,x,10,right,105,20,PANEL);
            label(c,name,(x+right)/2,38,22,TEXT,true);
            float l=x+22,r=right-22;
            rect(c,l,51,r,82,15,TRACK);
            float width=(r-l)*value/255f;
            if(width>0) rect(c,l,51,l+width,82,15,color);
            circle(c,l+width,66,10,TEXT);
            label(c,Math.round(value*100f/255)+"%",(x+right)/2,99,15,MUTED,false);
        }
        void stickDraw(Canvas c,float cx,int x,int y,String heading,String helper){
            circle(c,cx,CY,STICK_R+8,EDGE); circle(c,cx,CY,STICK_R,TRACK);
            circle(c,cx,CY,STICK_R-18,PANEL);
            line(c,cx-84,CY,cx+84,CY,EDGE,2); line(c,cx,CY-84,cx,CY+84,EDGE,2);
            float nx=x/255f,ny=y/255f;
            float magnitude=(float)Math.sqrt(nx*nx+ny*ny);
            if(magnitude>1){nx/=magnitude;ny/=magnitude;}
            float kx=cx+nx*72,ky=CY+ny*72;
            circle(c,kx,ky,42,0xff101725); circle(c,kx,ky,36,ACCENT);
            circle(c,kx,ky,29,0xff376d97);
            label(c,heading,cx,375,25,TEXT,true);
            label(c,helper,cx,401,17,MUTED,false);
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            c.save(); c.translate(offsetX,offsetY); c.scale(scale,scale);
            Frame f=frame;
            triggerDraw(c,30,475,"LT  •  FORWARD",f.lt,GREEN);
            triggerDraw(c,525,970,"RT  •  REVERSE",f.rt,0xffba7354);
            stickDraw(c,CX_L,lx,ly,"LEFT STICK","Drive + steer");
            stickDraw(c,CX_R,rx,ry,"RIGHT STICK","Rotate left / right");
            // Two clearly functional face controls, not decorative button lookalikes.
            circle(c,440,232,48,armed?0xff155b40:GREEN);
            label(c,"A",440,244,33,Color.WHITE,true);
            label(c,"ARM",440,298,19,TEXT,true);
            circle(c,560,232,48,RED);
            label(c,"B",560,244,33,Color.WHITE,true);
            label(c,"STOP",560,298,19,TEXT,true);
            label(c,armed?"DRIVING ENABLED":"RELEASE TO ARM",500,342,16,armed?0xff82e9b7:MUTED,true);
            c.restore();
        }
        float px(MotionEvent e,int i){ return (e.getX(i)-offsetX)/scale; }
        float py(MotionEvent e,int i){ return (e.getY(i)-offsetY)/scale; }
        boolean near(float x,float y,float cx,float cy,float r){ return (x-cx)*(x-cx)+(y-cy)*(y-cy)<=r*r; }
        int role(float x,float y){
            if(near(x,y,560,232,54)) return STOP;
            if(near(x,y,440,232,54)) return ARM;
            if(y>=0 && y<=113 && x>=15 && x<=485) return LT;
            if(y>=0 && y<=113 && x>=515 && x<=985) return RT;
            if(near(x,y,CX_L,CY,STICK_R+28)) return LEFT;
            if(near(x,y,CX_R,CY,STICK_R+28)) return RIGHT;
            return NONE;
        }
        boolean hasRole(int role){
            for(int i=0;i<roles.size();i++) if(roles.valueAt(i)==role) return true;
            return false;
        }
        int unit(float n){ return Math.round(Math.max(0,Math.min(1,n))*255); }
        void update(int role,float x,float y){
            if(role==LT){lt=unit((x-52)/(453f-52));return;}
            if(role==RT){rt=unit((x-547)/(948f-547));return;}
            if(role!=LEFT && role!=RIGHT)return;
            float cx=role==LEFT?CX_L:CX_R;
            float dx=(x-cx)/STICK_R,dy=(y-CY)/STICK_R;
            float mag=(float)Math.sqrt(dx*dx+dy*dy);
            if(mag>1){dx/=mag;dy/=mag;}
            int xx=Math.round(dx*255), yy=Math.round(dy*255);
            if(role==LEFT){lx=xx;ly=yy;}else{rx=xx;ry=yy;}
        }
        void release(int role){
            if(role==LT)lt=0;
            if(role==RT)rt=0;
            if(role==LEFT){lx=0;ly=0;}
            if(role==RIGHT){rx=0;ry=0;}
        }
        void publish(){
            int f=lt,r=rt;
            // Vertical left stick is a convenient one-thumb throttle. Drag either trigger
            // to override it with explicit LT/RT speed, while X continues steering.
            if(!hasRole(LT)&&!hasRole(RT)){
                f=Math.max(0,-ly);r=Math.max(0,ly);
            }
            Frame next=new Frame(f,r,lx,rx);
            if(!Frame.same(frame,next))frame=next;
            postInvalidateOnAnimation();
        }
        @Override public boolean performClick(){super.performClick();return true;}
        @Override public boolean onTouchEvent(MotionEvent e){
            int action=e.getActionMasked(),index=e.getActionIndex();
            if(action==MotionEvent.ACTION_CANCEL){disarm("Touch cancelled");return true;}
            // Old queued touch commands must not be allowed to start movement.
            if(SystemClock.uptimeMillis()-e.getEventTime()>200){disarm("Delayed touch input");return true;}
            if(action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_POINTER_DOWN){
                if(action==MotionEvent.ACTION_DOWN && !controlsClear())clearControls();
                float x=px(e,index),y=py(e,index);int r=role(x,y);
                if(r==STOP){disarm("B stop");return true;}
                if(r==ARM){arm();return true;}
                if(r!=NONE && !hasRole(r)){
                    roles.put(e.getPointerId(index),r);update(r,x,y);publish();
                }
                return true;
            }
            if(action==MotionEvent.ACTION_MOVE){
                for(int i=0;i<e.getPointerCount();i++){
                    int r=roles.get(e.getPointerId(i),NONE);
                    if(r!=NONE)update(r,px(e,i),py(e,i));
                }
                publish();return true;
            }
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_POINTER_UP){
                int id=e.getPointerId(index); release(roles.get(id,NONE));roles.delete(id);
                if(action==MotionEvent.ACTION_UP){clearControls();performClick();}
                else publish();
                return true;
            }
            return true;
        }
    }

    @Override protected void onPause(){disconnect("App left foreground");super.onPause();}
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus && armed && armText!=null)disarm("App lost focus");
    }
}
