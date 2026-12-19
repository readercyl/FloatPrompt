package com.readercyl.floatprompt;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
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
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class MainActivity extends Activity {

    private static final int REQ_NOTIFICATIONS = 11;

    private EditText etScript;
    private SeekBar sbSpeed, sbFont, sbAlpha, sbHeight;
    private TextView tvSpeed, tvFont, tvAlpha, tvHeight;
    private TextView btnToggle;
    private TextView tvClear;
    private TextView tvVersion;
    private TextView tvCheckUpdate;
    private CheckBox cbAutoLink;

    private boolean suppress;
    private boolean pendingStart;
    private boolean awaitingNotificationToStart;
    private boolean checkingUpdate;
    private boolean downloadingUpdate;
    private String promptedVersion;
    private File pendingInstallApk;
    private ProgressDialog progressDialog;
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
        tvVersion = findViewById(R.id.tvVersion);
        tvCheckUpdate = findViewById(R.id.tvCheckUpdate);
        cbAutoLink = findViewById(R.id.cbAutoLink);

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

        tvVersion.setText("v" + UpdateChecker.currentVersionName(this));
        tvCheckUpdate.setOnClickListener(v -> checkForUpdate(true));
        cbAutoLink.setOnCheckedChangeListener((b, checked) -> {
            if (!suppress) Prefs.setAutoLink(this, checked);
        });

        loadFromPrefs();
        handler.postDelayed(() -> checkForUpdate(false), 800);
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
        cbAutoLink.setChecked(Prefs.getAutoLink(this));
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

    // ---------- 应用内升级 ----------

    private void checkForUpdate(boolean manual) {
        if (checkingUpdate || downloadingUpdate) return;
        checkingUpdate = true;
        if (manual) tvCheckUpdate.setText("检查中…");
        UpdateChecker.check(this, (info, error) -> {
            checkingUpdate = false;
            tvCheckUpdate.setText("检查更新");
            if (isFinishing() || isDestroyed()) return;
            if (error != null) {
                if (manual) Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
                return;
            }
            if (info == null) {
                if (manual) {
                    Toast.makeText(this, "已是最新版本 " + UpdateChecker.currentVersionName(this), Toast.LENGTH_SHORT).show();
                }
                return;
            }
            if (!manual && info.versionName.equals(promptedVersion)) return;
            promptedVersion = info.versionName;
            showUpdateDialog(info);
        });
    }

    private void showUpdateDialog(UpdateChecker.UpdateInfo info) {
        String notes = info.notes == null ? "" : info.notes.trim();
        if (notes.isEmpty()) notes = "修复问题并改进体验。";
        if (notes.length() > 700) notes = notes.substring(0, 700) + "…";
        new AlertDialog.Builder(this)
                .setTitle("发现新版本 " + info.versionName)
                .setMessage(notes)
                .setNegativeButton("稍后", null)
                .setPositiveButton("立即更新", (d, w) -> startUpdateDownload(info))
                .show();
    }

    private void startUpdateDownload(UpdateChecker.UpdateInfo info) {
        if (downloadingUpdate) return;
        downloadingUpdate = true;
        ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("正在下载 " + info.versionName);
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setProgress(0);
        pd.setCancelable(false);
        pd.show();
        progressDialog = pd;
        UpdateChecker.download(this, info,
                percent -> {
                    if (progressDialog != null && progressDialog.isShowing()) progressDialog.setProgress(percent);
                },
                (apk, error) -> {
                    downloadingUpdate = false;
                    if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
                    progressDialog = null;
                    if (isFinishing() || isDestroyed()) return;
                    if (error != null || apk == null) {
                        Toast.makeText(this, error != null ? error : "下载失败，请重试", Toast.LENGTH_LONG).show();
                        return;
                    }
                    installApk(apk);
                });
    }

    private void installApk(File apk) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            pendingInstallApk = apk;
            Toast.makeText(this, "请打开「允许安装未知应用」，返回后自动继续安装", Toast.LENGTH_LONG).show();
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                pendingInstallApk = null;
                Toast.makeText(this, "无法打开安装权限设置，请到系统设置中手动开启", Toast.LENGTH_LONG).show();
            }
            return;
        }
        launchInstaller(apk);
    }

    private void launchInstaller(File apk) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(UpdateFileProvider.uriFor(apk), "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "无法调起系统安装器，请重试", Toast.LENGTH_LONG).show();
        }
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
        if (pendingInstallApk != null && getPackageManager().canRequestPackageInstalls()) {
            File apk = pendingInstallApk;
            pendingInstallApk = null;
            launchInstaller(apk);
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
        if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
        progressDialog = null;
        super.onDestroy();
    }
}
