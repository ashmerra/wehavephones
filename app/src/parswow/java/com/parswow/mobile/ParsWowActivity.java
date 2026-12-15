package com.parswow.mobile;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.parswow.mobile.addons.AddonsActivity;
import com.parswow.mobile.addons.required.ConsolePortUpdater;
import com.parswow.mobile.devices.DeviceRulesStore;
import com.parswow.mobile.updates.AppUpdateUi;
import com.parswow.mobile.security.IntegrityCard;
import com.parswow.mobile.security.IntegrityGuard;
import com.parswow.mobile.security.IntegrityMonitor;
import com.parswow.MainActivity;
import com.parswow.R;
import com.parswow.SessionKeepAliveService;

public class ParsWowActivity extends AppCompatActivity {
    public static final byte PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE = 11;
    private static final String TAG = "ParsWow";
    /** Wine services become zombie leaders a few seconds after a session ends. */
    private static final long LEFTOVER_REAP_DELAY_MS = 10_000L;

    public interface StageUpdater {
        void onStageUpdate(String message, boolean error);
    }

    private volatile String lastStageMessage = "";
    private volatile boolean lastStageError = false;
    /** False until a stage update arrives in this process; the restored message is from an earlier run. */
    private volatile boolean stageFromThisRun = false;
    private StageUpdater stageUpdater;
    private boolean firstRunShowing;
    private boolean initialPermissionsChecked;
    private boolean storagePermissionPending;
    private boolean notificationChannelPrepared;
    private Runnable afterStoragePermission;
    private AppUpdateUi appUpdateUi;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable reapLeftovers = () -> new Thread(() -> {
        int reaped = ParsWowSessionLauncher.reapLeftoversWhenIdle();
        if (reaped > 0) Log.i(TAG, "Reaped " + reaped + " leftover Wine process(es)");
    }, "parswow-reap").start();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!com.parswow.mobile.license.LicenseActivity.ensureActivated(this)) return;
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        if (savedInstanceState != null) {
            initialPermissionsChecked = savedInstanceState.getBoolean("initialPermissionsChecked");
            storagePermissionPending = savedInstanceState.getBoolean("storagePermissionPending");
        }
        setContentView(R.layout.activity_parswow);
        appUpdateUi = new AppUpdateUi(this);
        lastStageMessage = ParsWowConfig.getLastStageStatus(this);
        ParsWowMemoryTrim.install();
        GameCategoryHint.apply(this);
        SecretStore.purgeAccountCredentials(this);

        firstRunShowing = !ParsWowInitialSetup.isComplete(this);
        findViewById(R.id.ParsWowRail).setVisibility(firstRunShowing ? View.GONE : View.VISIBLE);
        Fragment restored = getSupportFragmentManager().findFragmentById(R.id.FLParsWowScreen);
        if (savedInstanceState == null || (restored instanceof FirstRunSetupFragment) != firstRunShowing) {
            getSupportFragmentManager().popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.FLParsWowScreen, firstRunShowing ? new FirstRunSetupFragment() : new PrivateHomeFragment())
                    .commitNow();
        }
        setUpRail();
        if (!firstRunShowing && (WowImportService.isRunning() || getIntent().getBooleanExtra("show_wow_import", false))) {
            showSection(new SetupFragment());
        }
        DeviceRulesStore.refreshAsync(getApplicationContext());
        IntegrityMonitor.start(getApplicationContext());
        if (!firstRunShowing) {
            if (!handleIntegrityIntent(getIntent())) routeAwayFromPlayIfBroken();
        }
    }

    /** Opened by the monitor after it closed the game: show Setup and tell the player why. */
    private boolean handleIntegrityIntent(Intent intent) {
        String name = intent != null ? intent.getStringExtra(IntegrityMonitor.EXTRA_PROBLEM) : null;
        if (name == null) return false;
        intent.removeExtra(IntegrityMonitor.EXTRA_PROBLEM);
        IntegrityGuard.Problem problem;
        try { problem = IntegrityGuard.Problem.valueOf(name); } catch (IllegalArgumentException e) { problem = IntegrityGuard.Problem.ENVIRONMENT; }
        onIntegrityFailure(problem);
        return true;
    }

    /** Sends the player to Setup (never to Play) and explains the problem. */
    public void onIntegrityFailure(IntegrityGuard.Result result) { onIntegrityFailure(result.problem); }

    public void onIntegrityFailure(IntegrityGuard.Problem problem) {
        showSection(new SetupFragment());
        if (problem == IntegrityGuard.Problem.CLIENT_MISSING || problem == IntegrityGuard.Problem.NONE) return;
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.parswow_integrity_title)
                .setMessage(IntegrityCard.messageFor(this, problem))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    /** Checks in the background; when the Play page is showing and something is wrong, moves to Setup. */
    private void routeAwayFromPlayIfBroken() {
        final Context appContext = getApplicationContext();
        new Thread(() -> {
            IntegrityGuard.Result result = IntegrityGuard.check(appContext);
            if (result.ok()) return;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || firstRunShowing) return;
                Fragment current = getSupportFragmentManager().findFragmentById(R.id.FLParsWowScreen);
                if (current instanceof PrivateHomeFragment) {
                    if (result.problem == IntegrityGuard.Problem.LICENSE) startActivity(new Intent(this, com.parswow.mobile.license.LicenseActivity.class));
                    else onIntegrityFailure(result);
                }
            });
        }, "parswow-integrity").start();
    }

    /** Rail "Play": opens the Play page only when the client and the realmlist are right. */
    private void guardedShowHome() {
        final Context appContext = getApplicationContext();
        new Thread(() -> {
            IntegrityGuard.Result result = IntegrityGuard.check(appContext);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (result.ok()) showHome();
                else if (result.problem == IntegrityGuard.Problem.LICENSE) startActivity(new Intent(this, com.parswow.mobile.license.LicenseActivity.class));
                else onIntegrityFailure(result);
            });
        }, "parswow-integrity").start();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!handleIntegrityIntent(intent) && intent.getBooleanExtra("show_wow_import", false)) showSection(new SetupFragment());
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) return;
        // Wait for the startup screen to be visible. Android 13+ also asks
        // about notifications when our first channel is created; let the file
        // access request finish before triggering that second dialog.
        if (!initialPermissionsChecked) {
            initialPermissionsChecked = true;
            requestAppPermissions();
        }
        prepareNotificationPermission();
        if (!storagePermissionPending && !firstRunShowing) appUpdateUi.onForegroundReady();
    }

    private void prepareNotificationPermission() {
        if (!storagePermissionPending && !notificationChannelPrepared && hasWindowFocus()
                && ParsWowConfig.isKeepRunningInBackground(this)) {
            notificationChannelPrepared = true;
            SessionKeepAliveService.createChannel(this);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean("initialPermissionsChecked", initialPermissionsChecked);
        outState.putBoolean("storagePermissionPending", storagePermissionPending);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        appUpdateUi.onResume();
        if (!firstRunShowing) routeAwayFromPlayIfBroken();
        handler.postDelayed(reapLeftovers, LEFTOVER_REAP_DELAY_MS);
        if (firstRunShowing && ParsWowInitialSetup.isComplete(this)) finishInitialSetup();
    }

    @Override protected void onPause() {
        handler.removeCallbacks(reapLeftovers);
        appUpdateUi.onPause();
        super.onPause();
    }

    public void checkForAppUpdates() { appUpdateUi.checkManually(); }

    /** Landscape navigation rail; each entry replaces the screen on top of Play, so Back returns to Play. */
    private void setUpRail() {
        findViewById(R.id.RailPlay).setOnClickListener((v) -> guardedShowHome());
        // The add-on manager is built around Battle.net game folders; it stays hidden until it is adapted to the 4.3.4 client.
        findViewById(R.id.RailAddons).setVisibility(View.GONE);
        findViewById(R.id.RailSetup).setOnClickListener((v) -> showSection(new SetupFragment()));
        findViewById(R.id.RailSettings).setOnClickListener((v) -> showSection(new ParsWowSettingsFragment()));
        // Locked app: no diagnostics/log screen and no raw container manager.
        findViewById(R.id.RailDiagnostics).setVisibility(View.GONE);
        findViewById(R.id.RailRuntime).setVisibility(View.GONE);
        FragmentManager fragmentManager = getSupportFragmentManager();
        fragmentManager.registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentResumed(@NonNull FragmentManager manager, @NonNull Fragment fragment) {
                if (fragment.getId() == R.id.FLParsWowScreen) highlightRail(fragment);
            }
        }, false);
    }

    private void highlightRail(Fragment current) {
        int[][] entries = {
                {R.id.RailPlay, current instanceof PrivateHomeFragment ? 1 : 0},
                {R.id.RailSetup, current instanceof SetupFragment ? 1 : 0},
                {R.id.RailSettings, current instanceof ParsWowSettingsFragment ? 1 : 0},
        };
        for (int[] entry : entries) findViewById(entry[0]).setSelected(entry[1] == 1);
    }

    /** The approved wordmark keeps the middle word in flip-phone blue. */
    private static void colorLogo(TextView logo) {
        android.text.SpannableString name = new android.text.SpannableString(logo.getText());
        int start = name.toString().indexOf("Have");
        if (start >= 0) name.setSpan(new android.text.style.ForegroundColorSpan(0xFF62B2F2),
                start, start + 4, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        logo.setText(name);
    }

    /** Shared LCD screen background lifecycle. */
    public void setAtmosphereAnimated(boolean animated) {
        ParsWowAtmosphereView atmosphere = findViewById(R.id.VAtmosphere);
        if (atmosphere != null) atmosphere.setAnimated(animated);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        ParsWowMemoryTrim.trimFromUi(this, level);
    }

    @Override
    protected void onDestroy() {
        ParsWowMemoryTrim.uninstall();
        super.onDestroy();
    }

    public void showScreen(Fragment fragment) {
        if (firstRunShowing) return;
        FragmentManager fragmentManager = getSupportFragmentManager();
        fragmentManager.beginTransaction()
                .replace(R.id.FLParsWowScreen, fragment)
                .addToBackStack(null)
                .commit();
    }

    /** Rail navigation: Play plus one screen, never a deeper stack. */
    public void showSection(Fragment fragment) {
        if (firstRunShowing) return;
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.FLParsWowScreen);
        if (current != null && current.getClass() == fragment.getClass()) return;
        showHome();
        showScreen(fragment);
    }

    public void showHome() {
        if (firstRunShowing) return;
        getSupportFragmentManager().popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
    }

    /** The first-run screen is never placed on the navigation back stack. */
    public void finishInitialSetup() {
        if (!firstRunShowing || !ParsWowInitialSetup.isComplete(this)
                || getSupportFragmentManager().isStateSaved()) return;
        firstRunShowing = false;
        findViewById(R.id.ParsWowRail).setVisibility(View.VISIBLE);
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.FLParsWowScreen, new PrivateHomeFragment()).commit();
    }

    public void setStageUpdater(StageUpdater updater) {
        this.stageUpdater = updater;
        if (updater != null && !lastStageMessage.isEmpty()) updater.onStageUpdate(lastStageMessage, lastStageError);
    }

    public void updateStageStatus(String message, boolean error) {
        stageFromThisRun = true;
        lastStageMessage = message != null ? message : "";
        lastStageError = error;
        ParsWowConfig.setLastStageStatus(this, lastStageMessage);
        StageUpdater updater = stageUpdater;
        if (updater != null) updater.onStageUpdate(lastStageMessage, lastStageError);
    }

    public boolean hasStageFromThisRun() {
        return stageFromThisRun;
    }

    public String getLastStageMessage() {
        return lastStageMessage;
    }

    public boolean isLastStageError() {
        return lastStageError;
    }

    @Override
    public void onBackPressed() {
        FragmentManager fragmentManager = getSupportFragmentManager();
        if (fragmentManager.getBackStackEntryCount() > 0) {
            fragmentManager.popBackStack();
        }
        else {
            super.onBackPressed();
        }
    }

    private boolean hasStoragePermissions() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    /** Continue the requested setup step as soon as file access is granted. */
    public void withStoragePermissions(Runnable action) {
        if (hasStoragePermissions()) {
            action.run();
            return;
        }
        afterStoragePermission = action;
        initialPermissionsChecked = true;
        requestAppPermissions();
    }

    private boolean requestAppPermissions() {
        if (hasStoragePermissions()) {
            return false;
        }
        if (storagePermissionPending) return true;
        storagePermissionPending = true;
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE},
                PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE);
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE) {
            storagePermissionPending = false;
            Runnable action = afterStoragePermission;
            afterStoragePermission = null;
            if (hasStoragePermissions()) {
                if (action != null) action.run();
            }
            else {
                Toast.makeText(this, R.string.parswow_permission_required, Toast.LENGTH_LONG).show();
            }
            prepareNotificationPermission();
        }
    }
}
