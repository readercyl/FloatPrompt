package com.readercyl.floatprompt;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 置顶悬浮提词窗：TYPE_APPLICATION_OVERLAY 覆盖在系统相机上方，独立于被摄内容。 */
public class PrompterService extends Service {

    public static final String ACTION_STOP = "com.readercyl.floatprompt.action.STOP";
    public static volatile boolean IS_RUNNING = false;

    private static final String CHANNEL_ID = "prompter";
    private static final int NOTIF_ID = 1001;
    private static final String TAG = "FloatPrompt";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private WindowManager wm;
    private View overlay;
    private ScrollView scrollView;
    private TextView tvScript;
    private TextView tvHandle;
    private TextView btnPlay;
    private GradientDrawable bgDrawable;
    private SharedPreferences prefs;
    private WindowManager.LayoutParams lp;

    private int screenW, screenH;
    private float density;
    private float yFraction = 0.14f;

    private int speed, fontSp, alphaPct, heightPct;
    private boolean playing;
    private boolean frameScheduled;
    private float scrollPos;
    private long lastFrameNanos;

    // 录制联动：宿主相机占用 + 系统麦克风录制中 → 自动从头滚动/暂停
    private CameraManager cameraManager;
    private AudioManager audioManager;
    private boolean cameraRegistered, audioRegistered;
    private final Set<String> unavailableCameras = new HashSet<>();
    private boolean cameraInUse, micActive, autoLink, wasRecording;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!playing || scrollView == null) return;
            if (lastFrameNanos == 0L) lastFrameNanos = frameTimeNanos;
            float dt = (frameTimeNanos - lastFrameNanos) / 1_000_000_000f;
            lastFrameNanos = frameTimeNanos;
            if (dt < 0f) dt = 0f;
            if (dt > 0.10f) dt = 0.10f;
            scrollPos += speed * density * dt;
            int dy = (int) scrollPos - scrollView.getScrollY();
            if (dy > 0) scrollView.scrollBy(0, dy);
            if (!scrollView.canScrollVertically(1)) {
                pauseScrolling();
                return;
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private final CameraManager.AvailabilityCallback cameraCallback = new CameraManager.AvailabilityCallback() {
        @Override
        public void onCameraAvailable(String cameraId) {
            unavailableCameras.remove(cameraId);
            boolean inUse = !unavailableCameras.isEmpty();
            if (inUse != cameraInUse) {
                cameraInUse = inUse;
                Log.d(TAG, "camera in use=" + inUse + " (" + cameraId + ")");
                updateLinkState();
            }
        }

        @Override
        public void onCameraUnavailable(String cameraId) {
            unavailableCameras.add(cameraId);
            if (!cameraInUse) {
                cameraInUse = true;
                Log.d(TAG, "camera in use=true (" + cameraId + ")");
                updateLinkState();
            }
        }
    };

    private final AudioManager.AudioRecordingCallback audioCallback = new AudioManager.AudioRecordingCallback() {
        @Override
        public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
            setMicActive(configs != null && !configs.isEmpty(), "callback");
        }
    };

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                    if (overlay == null || key == null) return;
                    if (Prefs.KEY_SPEED.equals(key)) {
                        int v = Prefs.getSpeed(PrompterService.this);
                        if (v != speed) {
                            speed = v;
                            updateHandle();
                        }
                    } else if (Prefs.KEY_FONT.equals(key)) {
                        int v = Prefs.getFont(PrompterService.this);
                        if (v != fontSp) {
                            fontSp = v;
                            tvScript.setTextSize(TypedValue.COMPLEX_UNIT_SP, v);
                            updateHandle();
                        }
                    } else if (Prefs.KEY_ALPHA.equals(key)) {
                        int v = Prefs.getAlpha(PrompterService.this);
                        if (v != alphaPct) {
                            alphaPct = v;
                            applyBackground();
                        }
                    } else if (Prefs.KEY_HEIGHT.equals(key)) {
                        int v = Prefs.getHeight(PrompterService.this);
                        if (v != heightPct) {
                            heightPct = v;
                            applyHeight();
                        }
                    } else if (Prefs.KEY_SCRIPT.equals(key)) {
                        String s = Prefs.getScript(PrompterService.this);
                        if (!s.equals(tvScript.getText().toString())) {
                            tvScript.setText(s);
                            resetScroll();
                        }
                    } else if (Prefs.KEY_AUTO_LINK.equals(key)) {
                        boolean v = Prefs.getAutoLink(PrompterService.this);
                        if (v != autoLink) {
                            autoLink = v;
                            wasRecording = autoLink && cameraInUse && micActive;
                        }
                    }
                }
            };

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        prefs = Prefs.raw(this);
        density = getResources().getDisplayMetrics().density;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "悬浮提词", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopPrompter();
            return START_NOT_STICKY;
        }
        startInForeground();
        if (!IS_RUNNING || overlay == null) showOverlay();
        return START_NOT_STICKY;
    }

    private void startInForeground() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, PrompterService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_prompt)
                .setContentTitle("悬浮提词进行中")
                .setContentText("点按返回设置，或打开相机录视频")
                .setOngoing(true)
                .setContentIntent(pi)
                .addAction(R.drawable.ic_stat_prompt, "关闭提词", stopPi)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void showOverlay() {
        speed = Prefs.getSpeed(this);
        fontSp = Prefs.getFont(this);
        alphaPct = Prefs.getAlpha(this);
        heightPct = Prefs.getHeight(this);
        autoLink = Prefs.getAutoLink(this);

        overlay = LayoutInflater.from(this).inflate(R.layout.overlay_prompter, null);
        scrollView = overlay.findViewById(R.id.scrollView);
        tvScript = overlay.findViewById(R.id.tvScript);
        tvHandle = overlay.findViewById(R.id.tvHandle);
        btnPlay = overlay.findViewById(R.id.btnPlay);

        Drawable bg = overlay.getBackground();
        if (bg instanceof GradientDrawable) {
            bgDrawable = (GradientDrawable) bg.mutate();
            overlay.setBackground(bgDrawable);
        }
        applyBackground();

        tvScript.setText(Prefs.getScript(this));
        tvScript.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp);

        overlay.findViewById(R.id.btnFontDown).setOnClickListener(v -> changeFont(-Prefs.FONT_STEP));
        overlay.findViewById(R.id.btnFontUp).setOnClickListener(v -> changeFont(Prefs.FONT_STEP));
        overlay.findViewById(R.id.btnSpeedDown).setOnClickListener(v -> changeSpeed(-Prefs.SPEED_STEP));
        overlay.findViewById(R.id.btnSpeedUp).setOnClickListener(v -> changeSpeed(Prefs.SPEED_STEP));
        overlay.findViewById(R.id.btnClose).setOnClickListener(v -> stopPrompter());
        btnPlay.setOnClickListener(v -> togglePlay());

        // 台词区域：上下拖动手动翻看（拖动时暂停自动滚动），轻点播放/暂停
        final int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        scrollView.setOnTouchListener(new View.OnTouchListener() {
            private float downY, lastY;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY = lastY = e.getY();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float y = e.getY();
                        if (!dragging && Math.abs(y - downY) > touchSlop) dragging = true;
                        if (dragging) {
                            if (playing) pauseScrolling();
                            int dy = Math.round(lastY - y);
                            if (dy != 0) {
                                scrollView.scrollBy(0, dy);
                                scrollPos = scrollView.getScrollY();
                            }
                            lastY = y;
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        if (!dragging) togglePlay();
                        return true;
                    default:
                        return true;
                }
            }
        });

        tvHandle.setOnTouchListener(new View.OnTouchListener() {
            private float downRawY;
            private int downY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawY = e.getRawY();
                        downY = lp.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        moveToY(Math.round(downY + (e.getRawY() - downRawY)));
                        return true;
                    default:
                        return true;
                }
            }
        });

        computeScreenSize();
        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                heightPx(),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 0;
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        lp.y = clampY(Math.round(screenH * yFraction));

        try {
            wm.addView(overlay, lp);
        } catch (Exception e) {
            Toast.makeText(this, "无法显示悬浮窗，请检查「显示在其他应用上层」权限", Toast.LENGTH_LONG).show();
            overlay = null;
            stopPrompter();
            return;
        }
        IS_RUNNING = true;
        yFraction = screenH > 0 ? lp.y / (float) screenH : yFraction;
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        unavailableCameras.clear();
        cameraInUse = false;
        micActive = false;
        wasRecording = false;
        registerLinkWatchers();
        updateHandle();
        updatePlayIcon();
    }

    // ---------- 录制联动 ----------

    private void registerLinkWatchers() {
        try {
            cameraManager = (CameraManager) getSystemService(CAMERA_SERVICE);
            if (cameraManager != null) {
                cameraManager.registerAvailabilityCallback(cameraCallback, mainHandler);
                cameraRegistered = true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "camera linkage unavailable", t);
        }
        try {
            audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (audioManager != null) {
                audioManager.registerAudioRecordingCallback(audioCallback, mainHandler);
                audioRegistered = true;
                refreshMicState();
            }
        } catch (Throwable t) {
            Log.w(TAG, "audio linkage unavailable", t);
        }
    }

    private void unregisterLinkWatchers() {
        if (cameraRegistered && cameraManager != null) {
            try {
                cameraManager.unregisterAvailabilityCallback(cameraCallback);
            } catch (Throwable ignored) {}
        }
        if (audioRegistered && audioManager != null) {
            try {
                audioManager.unregisterAudioRecordingCallback(audioCallback);
            } catch (Throwable ignored) {}
        }
        cameraRegistered = false;
        audioRegistered = false;
        unavailableCameras.clear();
        cameraInUse = false;
        micActive = false;
        wasRecording = false;
    }

    private void refreshMicState() {
        try {
            List<AudioRecordingConfiguration> cfgs = audioManager.getActiveRecordingConfigurations();
            setMicActive(cfgs != null && !cfgs.isEmpty(), "query");
        } catch (Throwable t) {
            Log.w(TAG, "query mic state failed", t);
        }
    }

    private void setMicActive(boolean active, String why) {
        if (active == micActive) return;
        micActive = active;
        Log.d(TAG, "mic active=" + active + " (" + why + ")");
        updateLinkState();
    }

    /** 录制中（相机被占用且麦克风正在采集）→ 从头自动滚动；录制结束 → 暂停。 */
    private void updateLinkState() {
        if (overlay == null || !autoLink) return;
        boolean recording = cameraInUse && micActive;
        if (recording == wasRecording) return;
        wasRecording = recording;
        if (recording) {
            Log.d(TAG, "link: start scrolling on record");
            resetScroll();
            startScrolling();
        } else {
            Log.d(TAG, "link: pause on record stop");
            pauseScrolling();
        }
    }

    // ---------- 窗口与滚动 ----------

    private void applyBackground() {
        if (bgDrawable != null) {
            bgDrawable.setColor(Color.argb(Math.round(255f * alphaPct / 100f), 0, 0, 0));
        }
    }

    private int heightPx() {
        return Math.max(dp(160), Math.round(screenH * heightPct / 100f));
    }

    private int clampY(int y) {
        int maxY = Math.max(0, screenH - heightPx());
        return Math.max(0, Math.min(maxY, y));
    }

    private void moveToY(int y) {
        if (overlay == null || lp == null) return;
        int ny = clampY(y);
        if (ny != lp.y) {
            lp.y = ny;
            wm.updateViewLayout(overlay, lp);
        }
        yFraction = screenH > 0 ? lp.y / (float) screenH : yFraction;
    }

    private void applyHeight() {
        if (lp == null || overlay == null) return;
        lp.height = heightPx();
        lp.y = clampY(lp.y);
        yFraction = screenH > 0 ? lp.y / (float) screenH : yFraction;
        wm.updateViewLayout(overlay, lp);
    }

    private void computeScreenSize() {
        if (Build.VERSION.SDK_INT >= 30) {
            Rect b = wm.getCurrentWindowMetrics().getBounds();
            screenW = b.width();
            screenH = b.height();
        } else {
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            screenW = dm.widthPixels;
            screenH = dm.heightPixels;
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (overlay == null || lp == null) return;
        int oldH = screenH;
        computeScreenSize();
        if (oldH > 0 && screenH != oldH) {
            yFraction = lp.y / (float) oldH;
        }
        lp.height = heightPx();
        lp.y = clampY(Math.round(screenH * yFraction));
        try {
            wm.updateViewLayout(overlay, lp);
        } catch (Exception ignored) {}
        yFraction = screenH > 0 ? lp.y / (float) screenH : yFraction;
    }

    private int dp(int v) {
        return Math.round(v * density);
    }

    private void changeFont(int delta) {
        int v = Math.max(Prefs.FONT_MIN, Math.min(Prefs.FONT_MAX, fontSp + delta));
        if (v == fontSp) return;
        fontSp = v;
        tvScript.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp);
        updateHandle();
        Prefs.setFont(this, fontSp);
    }

    private void changeSpeed(int delta) {
        int v = Math.max(Prefs.SPEED_MIN, Math.min(Prefs.SPEED_MAX, speed + delta));
        if (v == speed) return;
        speed = v;
        updateHandle();
        Prefs.setSpeed(this, speed);
    }

    private void updateHandle() {
        if (tvHandle != null) tvHandle.setText("≡  " + speed + " · " + fontSp);
    }

    private void updatePlayIcon() {
        if (btnPlay != null) btnPlay.setText(playing ? "Ⅱ" : "▶");
    }

    private void togglePlay() {
        if (playing) pauseScrolling();
        else startScrolling();
    }

    private void startScrolling() {
        if (scrollView == null) return;
        if (!scrollView.canScrollVertically(1)) {
            scrollView.scrollTo(0, 0);
            scrollPos = 0f;
            if (!scrollView.canScrollVertically(1)) {
                Toast.makeText(this, "台词已全部显示，无需滚动", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        playing = true;
        lastFrameNanos = 0L;
        scrollPos = scrollView.getScrollY();
        if (!frameScheduled) {
            frameScheduled = true;
            Choreographer.getInstance().postFrameCallback(frameCallback);
        }
        updatePlayIcon();
    }

    private void pauseScrolling() {
        playing = false;
        if (frameScheduled) {
            Choreographer.getInstance().removeFrameCallback(frameCallback);
            frameScheduled = false;
        }
        if (scrollView != null) scrollPos = scrollView.getScrollY();
        updatePlayIcon();
    }

    private void resetScroll() {
        pauseScrolling();
        if (scrollView != null) scrollView.scrollTo(0, 0);
        scrollPos = 0f;
    }

    private void teardown() {
        pauseScrolling();
        unregisterLinkWatchers();
        if (prefs != null) {
            try {
                prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
            } catch (Exception ignored) {}
        }
        if (overlay != null) {
            try {
                wm.removeView(overlay);
            } catch (Exception ignored) {}
            overlay = null;
        }
        scrollView = null;
        tvScript = null;
        tvHandle = null;
        btnPlay = null;
        bgDrawable = null;
        IS_RUNNING = false;
    }

    private void stopPrompter() {
        teardown();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        teardown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
