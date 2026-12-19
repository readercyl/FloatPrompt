package com.readercyl.floatprompt;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final int REQ_NOTIFICATIONS = 11;

    private EditText etScript;
    private SeekBar sbSpeed, sbFont, sbAlpha, sbHeight;
    private TextView tvSpeed, tvFont, tvAlpha, tvHeight;
    private TextView btnToggle;
    private TextView tvClear;

    private boolean suppress;
    private boolean pendingStart;
    private boolean awaitingNotificationToStart;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        etScript = findViewById(R.id.etScript);
        sbSpeed = findViewById(R.id.sbSpeed);
        sbFont = findViewById(R.id.sbFont);
        sbAlpha = findViewById(R.id.sbAlpha);
        sbHeight = findViewById(R.id.sbHeight);
        tvSpeed = findViewById(R.id.tvSpeed);
        tvFont = findViewById(R.id.tvFont);
        tvAlpha = findViewById(R.id.tvAlpha);
        tvHeight = findViewById(R.id.tvHeight);
        btnToggle = findViewById(R.id.btnToggle);
        tvClear = findViewById(R.id.tvClear);

        sbSpeed.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!suppress) Prefs.setSpeed(MainActivity.this, Prefs.SPEED_MIN + progress * Prefs.SPEED_STEP);
                refreshLabels();
            }
        });
        sbFont.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!suppress) Prefs.setFont(MainActivity.this, Prefs.FONT_MIN + progress * Prefs.FONT_STEP);
                refreshLabels();
            }
        });
        sbAlpha.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!suppress) Prefs.setAlpha(MainActivity.this, Prefs.ALPHA_MIN + progress * Prefs.ALPHA_STEP);
                refreshLabels();
            }
        });
        sbHeight.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!suppress) Prefs.setHeight(MainActivity.this, Prefs.HEIGHT_MIN + progress * Prefs.HEIGHT_STEP);
                refreshLabels();
            }
        });

        // 编辑台词时实时保存，悬浮窗运行中也能同步到新台词
        etScript.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (!suppress) Prefs.setScript(MainActivity.this, s.toString());
            }
        });

        tvClear.setOnClickListener(v -> confirmClear());
        btnToggle.setOnClickListener(v -> onToggle());

        loadFromPrefs();
    }

    private abstract static class SimpleSeekListener implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar seekBar) {}
        @Override public void onStopTrackingTouch(SeekBar seekBar) {}
    }

    private void loadFromPrefs() {
        suppress = true;
        String script = Prefs.getScript(this);
        if (!etScript.getText().toString().equals(script)) {
            etScript.setText(script);
            etScript.setSelection(etScript.getText().length());
        }
        sbSpeed.setProgress((Prefs.getSpeed(this) - Prefs.SPEED_MIN) / Prefs.SPEED_STEP);
        sbFont.setProgress((Prefs.getFont(this) - Prefs.FONT_MIN) / Prefs.FONT_STEP);
        sbAlpha.setProgress((Prefs.getAlpha(this) - Prefs.ALPHA_MIN) / Prefs.ALPHA_STEP);
        sbHeight.setProgress((Prefs.getHeight(this) - Prefs.HEIGHT_MIN) / Prefs.HEIGHT_STEP);
        refreshLabels();
        suppress = false;
    }

    private void refreshLabels() {
        tvSpeed.setText(String.valueOf(Prefs.SPEED_MIN + sbSpeed.getProgress() * Prefs.SPEED_STEP));
        tvFont.setText(String.valueOf(Prefs.FONT_MIN + sbFont.getProgress() * Prefs.FONT_STEP));
        tvAlpha.setText((Prefs.ALPHA_MIN + sbAlpha.getProgress() * Prefs.ALPHA_STEP) + "%");
        tvHeight.setText((Prefs.HEIGHT_MIN + sbHeight.getProgress() * Prefs.HEIGHT_STEP) + "%");
    }

    private void confirmClear() {
        if (etScript.getText().length() == 0) return;
        new AlertDialog.Builder(this)
                .setMessage("清空当前台词稿？")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    etScript.setText("");
                    Prefs.setScript(this, "");
                })
                .show();
    }

    private void onToggle() {
        if (PrompterService.IS_RUNNING) {
            stopService(new Intent(this, PrompterService.class));
            handler.postDelayed(this::updateToggle, 300);
            Toast.makeText(this, "已关闭悬浮提词", Toast.LENGTH_SHORT).show();
            return;
        }
        String script = etScript.getText().toString();
        if (script.trim().isEmpty()) {
            Toast.makeText(this, "请先输入台词稿", Toast.LENGTH_SHORT).show();
            etScript.requestFocus();
            return;
        }
        Prefs.setScript(this, script);
        if (needsNotificationPermission()) {
            awaitingNotificationToStart = true;
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIFICATIONS);
            return;
        }
        proceedStart();
    }

    /** 通知权限弹窗结束后继续走开启流程（无论是否授权都不阻塞提词）。 */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATIONS && awaitingNotificationToStart) {
            awaitingNotificationToStart = false;
            proceedStart();
        }
    }

    private void proceedStart() {
        if (!Settings.canDrawOverlays(this)) {
            pendingStart = true;
            Toast.makeText(this, "请打开「显示在其他应用上层」开关", Toast.LENGTH_LONG).show();
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            try {
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, "无法打开悬浮窗权限设置，请到系统设置中手动授权", Toast.LENGTH_LONG).show();
                pendingStart = false;
            }
            return;
        }
        startPrompter();
    }

    private void startPrompter() {
        startForegroundService(new Intent(this, PrompterService.class));
        Toast.makeText(this, "悬浮提词已开启，打开相机录视频即可", Toast.LENGTH_SHORT).show();
        moveTaskToBack(true);
    }

    private boolean needsNotificationPermission() {
        return Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED;
    }

    private void updateToggle() {
        boolean running = PrompterService.IS_RUNNING;
        btnToggle.setText(running ? R.string.btn_stop : R.string.btn_start);
        btnToggle.setBackgroundResource(running ? R.drawable.bg_danger_btn : R.drawable.bg_primary_btn);
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadFromPrefs();
        updateToggle();
        if (pendingStart && Settings.canDrawOverlays(this)) {
            pendingStart = false;
            startPrompter();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        Prefs.setScript(this, etScript.getText().toString());
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
