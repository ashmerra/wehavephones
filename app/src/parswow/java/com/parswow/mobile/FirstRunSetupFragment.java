package com.parswow.mobile;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Button;
import android.widget.Spinner;
import android.os.Handler;
import android.os.Looper;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.parswow.R;
import com.parswow.XServerDisplayActivity;
import com.parswow.container.Container;
import com.parswow.container.ContainerManager;
import com.parswow.core.TarCompressorUtils;
import com.parswow.xenvironment.ImageFs;
import com.parswow.xenvironment.ImageFsInstaller;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * First-time setup, also reopened from Setup to add another container with its
 * own Battle.net (China runs a separate Battle.net app).
 */
public class FirstRunSetupFragment extends Fragment {
    private static final String ARG_NEW_CONTAINER = "newContainer";
    private static final AtomicBoolean WORKING = new AtomicBoolean();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static volatile String lastMessage = "";
    /** The container created by the new-container screen, 0 until it exists. */
    private static volatile int addedContainerId;
    private final Handler refreshHandler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!isAdded() || getView() == null) return;
            refreshState();
            refreshHandler.postDelayed(this, 1500);
        }
    };
    private ParsWowActivity activity;
    private TextView setupLog;
    private ProgressBar progressBar;
    private String selectedRegion;
    private Button prepareButton, bnetButton;
    private Spinner regionSpinner;
    private TextView bnetGuidance;

    /** Setup for an extra container; existing containers are left as they are. */
    public static FirstRunSetupFragment forNewContainer() {
        if (!WORKING.get()) {
            addedContainerId = 0;
            lastMessage = "";
        }
        FirstRunSetupFragment fragment = new FirstRunSetupFragment();
        Bundle args = new Bundle();
        args.putBoolean(ARG_NEW_CONTAINER, true);
        fragment.setArguments(args);
        return fragment;
    }

    private boolean isNewContainer() {
        return getArguments() != null && getArguments().getBoolean(ARG_NEW_CONTAINER);
    }

    /** The container this screen sets up: the active one, or the one it added. */
    private Container targetContainer() {
        if (!isNewContainer()) return ParsWowContainers.resolve(activity);
        return addedContainerId > 0 ? new ContainerManager(activity).getContainerById(addedContainerId) : null;
    }

    private InitialSetupState setupState() {
        if (!isNewContainer()) return ParsWowInitialSetup.load(activity);
        return ParsWowInitialSetup.load(activity, targetContainer(), false);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_parswow_first_run, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        activity = (ParsWowActivity)getActivity();
        setupLog = view.findViewById(R.id.TVSetupLog);
        progressBar = view.findViewById(R.id.PBSetup);

        prepareButton = view.findViewById(R.id.BTRunAll);
        bnetButton = view.findViewById(R.id.BTBnet);
        prepareButton.setOnClickListener(v -> runPreparation());
        bnetButton.setOnClickListener(v -> {
            activity.withStoragePermissions(() -> {
                if (liveSession() || !setupState().containerPrepared
                        || !WORKING.compareAndSet(false, true)) return;
                refreshState();
                installBattleNet();
            });
        });
        bnetGuidance = view.findViewById(R.id.TVBnetGuidance);
        Spinner region = regionSpinner = view.findViewById(R.id.SPSetupRegion);
        selectedRegion = ParsWowConfig.getGameRegion(activity);
        if (isNewContainer()) {
            ((TextView)view.findViewById(R.id.TVFirstRunLabel)).setText(R.string.parswow_new_container_label);
            ((TextView)view.findViewById(R.id.TVFirstRunTitle)).setText(R.string.parswow_new_container_title);
            ((TextView)view.findViewById(R.id.TVFirstRunIntro)).setText(R.string.parswow_new_container_intro);
            ((TextView)view.findViewById(R.id.TVFirstRunRegionLater)).setText(R.string.parswow_new_container_region);
        }
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(activity,
                R.array.parswow_regions, R.layout.parswow_spinner_item);
        adapter.setDropDownViewResource(R.layout.parswow_spinner_dropdown_item);
        region.setAdapter(adapter);
        for (int i = 0; i < WowFirstBoot.REGIONS.length; i++) {
            if (WowFirstBoot.REGIONS[i].equals(ParsWowConfig.getGameRegion(activity))) region.setSelection(i, false);
        }
        region.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View child, int position, long id) {
                selectedRegion = WowFirstBoot.REGIONS[position];
                // Before the new container exists, the active one is another container.
                Container target = targetContainer();
                if (target != null && target.id == ParsWowConfig.getContainerId(activity)) {
                    ParsWowConfig.setGameRegion(activity, WowFirstBoot.REGIONS[position]);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        setupLog.setText(lastMessage.isEmpty() ? getString(R.string.parswow_first_run_status) : lastMessage);
    }

    @Override public void onStart() {
        super.onStart();
        refreshState();
        refreshHandler.post(refresh);
    }

    @Override public void onStop() {
        refreshHandler.removeCallbacks(refresh);
        super.onStop();
    }

    @Override public void onResume() {
        super.onResume();
        refreshState();
    }

    @Override public void onDestroyView() {
        refreshHandler.removeCallbacks(refresh);
        prepareButton = bnetButton = null;
        setupLog = bnetGuidance = null;
        regionSpinner = null;
        progressBar = null;
        super.onDestroyView();
    }

    private boolean liveSession() {
        XServerDisplayActivity session = XServerDisplayActivity.getActiveInstance();
        return (session != null && session.isSessionActive()) || ProcessScanner.isWineSessionRunning();
    }

    void refreshState() {
        if (!isAdded() || prepareButton == null) return;
        InitialSetupState state = setupState();
        boolean busy = WORKING.get();
        if (!busy && state.complete && isResumed()) {
            if (isNewContainer()) activity.showHome();
            else activity.finishInitialSetup();
            return;
        }
        boolean live = liveSession();
        prepareButton.setText(state.containerPrepared ? R.string.parswow_first_run_container_ready : R.string.parswow_first_run_container_install);
        prepareButton.setEnabled(!busy && !state.containerPrepared && !live);
        bnetButton.setEnabled(!busy && state.containerPrepared && !live);
        regionSpinner.setEnabled(!busy);
        progressBar.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (!lastMessage.isEmpty()) setupLog.setText(lastMessage);
        else if (state.containerPrepared) setupLog.setText(R.string.parswow_first_run_container_next);
    }

    private void runPreparation() {
        activity.withStoragePermissions(this::prepareContainer);
    }

    private void prepareContainer() {
        if (liveSession()) {
            appendLine(activity.getString(R.string.parswow_settings_container_busy));
            return;
        }
        if (!WORKING.compareAndSet(false, true)) return;
        refreshState();
        clearLog();
        appendLine(activity.getString(R.string.parswow_setup_running));
        if (!ImageFs.find(activity).isValid()) {
            ImageFsInstaller.installIfNeeded(activity, success -> {
                if (success) startPreparation();
                else { appendLine(activity.getString(R.string.unable_to_install_system_files)); finishBusy(); }
            });
        }
        else startPreparation();
    }

    private void startPreparation() {
        WORKER.execute(() -> {
            try {
                if (!ensureSystemFiles() || !ensureWineLayers()) {
                    finishBusy();
                    return;
                }
                Container container = targetContainer();
                if (container != null) {
                    ParsWowContainers.remember(activity, container);
                    appendLine(activity.getString(R.string.parswow_setup_container_ok, container.getName()));
                    continueRunAll();
                    return;
                }
                String wineVersion = currentWineVersion();
                ParsWowContainers.CreateCallback onCreated = (created, error) -> {
                    if (created == null) {
                        appendLine(activity.getString(R.string.parswow_error_prefix) + error);
                        finishBusy();
                        return;
                    }
                    if (isNewContainer()) addedContainerId = created.id;
                    appendLine(activity.getString(R.string.parswow_setup_container_created, created.getName()));
                    ParsWowConfig.setGameRegion(activity, selectedRegion);
                    continueRunAll();
                };
                if (isNewContainer()) {
                    ParsWowContainers.create(activity, activity.getString(R.string.parswow_new_container_name,
                            selectedRegion.toUpperCase(Locale.US)), wineVersion, onCreated);
                }
                else ParsWowContainers.createDefault(activity, wineVersion, onCreated);
            }
            catch (Throwable throwable) {
                appendLine(activity.getString(R.string.parswow_error_prefix) + throwable);
                finishBusy();
            }
        });
    }

    private void continueRunAll() {
        WORKER.execute(() -> {
            try {
                if (!applyProfile() || !ensureShortcuts()) { finishBusy(); return; }
                Container container = ParsWowContainers.resolve(activity);
                container.putExtra(ParsWowInitialSetup.PREPARED_PROFILE, ParsWowRuntimeProfiles.loadOrNull(activity).getSelectedProfile(activity).name);
                container.saveData();
                appendLine(activity.getString(R.string.parswow_first_run_container_next));
            }
            catch (Throwable throwable) {
                appendLine(activity.getString(R.string.parswow_error_prefix) + throwable);
            }
            finishBusy();
        });
    }

    private boolean ensureSystemFiles() {
        ImageFs imageFs = ImageFs.find(activity);
        if (imageFs.isValid()) {
            appendLine(activity.getString(R.string.parswow_setup_system_files_ok));
            return true;
        }
        activity.runOnUiThread(() -> ImageFsInstaller.installIfNeeded(activity));
        appendLine(activity.getString(R.string.parswow_setup_system_files_wait));
        return false;
    }

    // Installs bundled layers (downloads only optional layers); a fresh
    // install has none of them, and the container is created from the layer's
    // prefixPack. Runs on a worker thread.
    private boolean ensureWineLayers() {
        ParsWowRuntimeProfiles profiles = ParsWowRuntimeProfiles.loadOrNull(activity);
        if (profiles == null) return false;
        LinkedHashMap<String, ParsWowRuntimeProfiles.Layer> layers = new LinkedHashMap<>();
        ParsWowRuntimeProfiles.Profile[] needed = {
                profiles.isHandoff() ? profiles.getBnetStageProfile() : profiles.getSingleStageProfile(),
                profiles.getSelectedProfile(activity)
        };
        for (ParsWowRuntimeProfiles.Profile profile : needed) {
            if (profile != null && profile.layer != null) {
                layers.put(profile.layer.name, profile.layer);
            }
        }

        File optDir = ImageFs.find(activity).getInstalledWineDir();
        File cacheDir = new File(activity.getCacheDir(), "wine-layers");
        for (ParsWowRuntimeProfiles.Layer layer : layers.values()) {
            if (WineLayerInstaller.isInstalled(optDir, layer.name)) continue;
            appendLine(activity.getString(layer.asset.isEmpty() ? R.string.parswow_setup_wine_downloading
                    : R.string.parswow_setup_wine_bundled, layer.name, layer.sizeLabel));
            final int[] lastPercent = {-1};
            String error = !layer.asset.isEmpty()
                    ? WineLayerInstaller.installBundled(layer.name, layer.sha256, optDir, cacheDir,
                    () -> activity.getAssets().open(layer.asset),
                    (archive, destination) -> TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archive, destination))
                    : WineLayerInstaller.install(layer.name, layer.url, layer.sha256, optDir, cacheDir,
                    (archive, destination) -> TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archive, destination),
                    (done, total) -> {
                        int percent = total > 0 ? (int)(done * 100 / total) : -1;
                        if (percent == lastPercent[0]) return;
                        lastPercent[0] = percent;
                        setProgress(percent);
                    });
            setProgress(-1);
            if (error != null) {
                appendLine(activity.getString(R.string.parswow_error_prefix) + error);
                return false;
            }
            appendLine(activity.getString(R.string.parswow_setup_wine_installed, layer.name));
        }
        return true;
    }

    private boolean applyProfile() {
        if (!ensureWineLayers()) return false;
        ParsWowRuntimeProfiles profiles = ParsWowRuntimeProfiles.loadOrNull(activity);
        if (profiles == null) {
            appendLine(activity.getString(R.string.parswow_error_prefix) + activity.getString(R.string.parswow_stage_no_profiles));
            return false;
        }
        ParsWowRuntimeApplier.Stage stage = profiles.isHandoff()
                ? ParsWowRuntimeApplier.Stage.BATTLE_NET
                : ParsWowRuntimeApplier.Stage.SINGLE;
        ParsWowRuntimeApplier.Result result = ParsWowRuntimeApplier.apply(activity, profiles,
                profiles.getSelectedProfile(activity), stage);
        appendSummary(result);
        if (result.success) appendLine(activity.getString(R.string.parswow_setup_profile_ok));
        return result.success;
    }

    private boolean ensureShortcuts() {
        Container container = ParsWowContainers.resolve(activity);
        if (container == null) {
            appendLine(activity.getString(R.string.parswow_error_prefix) + activity.getString(R.string.parswow_stage_setup_required));
            return false;
        }
        File wow = ParsWowShortcuts.ensureWowShortcut(container);
        if (wow != null) appendLine(activity.getString(R.string.parswow_setup_shortcuts_ok));
        else appendLine(activity.getString(R.string.parswow_error_prefix) + activity.getString(R.string.parswow_setup_shortcuts_failed));
        return wow != null;
    }

    private void installBattleNet() {
        final Container container = targetContainer();
        ParsWowContainers.remember(activity, container);
        if (container != null && BattleNetManager.isInstalled(container)) {
            appendLine(activity.getString(R.string.parswow_setup_bnet_installed));
            finishBusy();
            return;
        }
        appendLine(activity.getString(R.string.parswow_setup_bnet_downloading));
        refreshState();
        BattleNetManager.prepareInstaller(activity, container, selectedRegion, (installer, guestPath, error) -> {
            if (error != null) {
                appendLine(activity.getString(R.string.parswow_error_prefix) + error);
                finishBusy();
                return;
            }
            appendLine(activity.getString(R.string.parswow_installer_ready, installer.getPath()));
            if (container == null) {
                appendLine(activity.getString(R.string.parswow_error_prefix) + activity.getString(R.string.parswow_stage_setup_required));
                finishBusy();
                return;
            }
            StringBuilder launchError = new StringBuilder();
            if (BattleNetManager.launchInstaller(activity, container, installer, guestPath, launchError)) {
                appendLine(activity.getString(R.string.parswow_setup_bnet_launching));
            }
            else {
                appendLine(activity.getString(R.string.parswow_error_prefix) + launchError);
            }
            finishBusy();
        });
    }

    private String currentWineVersion() {
        ParsWowRuntimeProfiles profiles = ParsWowRuntimeProfiles.loadOrNull(activity);
        if (profiles == null) return "";
        ParsWowRuntimeProfiles.Profile profile = profiles.isHandoff()
                ? profiles.getBnetStageProfile()
                : profiles.getSingleStageProfile();
        return profile != null ? profile.wineVersion : "";
    }

    private void appendSummary(ParsWowRuntimeApplier.Result result) {
        for (String step : result.steps) appendLine(step);
        for (String error : result.errors) appendLine(activity.getString(R.string.parswow_error_prefix) + error);
    }

    private void appendLine(final String line) {
        lastMessage = line;
        activity.runOnUiThread(() -> {
            if (isAdded() && setupLog != null) setupLog.setText(line);
        });
    }

    private void clearLog() {
        lastMessage = "";
    }

    // percent < 0 returns the bar to indeterminate (extracting or idle).
    private void setProgress(int percent) {
        activity.runOnUiThread(() -> {
            if (!isAdded() || progressBar == null) return;
            progressBar.setIndeterminate(percent < 0);
            if (percent >= 0) progressBar.setProgress(percent);
        });
    }

    private void finishBusy() {
        activity.runOnUiThread(() -> {
            WORKING.set(false);
            // An install can finish after the view was recreated. Update the
            // current screen, rather than the fragment that started the work.
            Fragment current = activity.getSupportFragmentManager().findFragmentById(R.id.FLParsWowScreen);
            if (current instanceof FirstRunSetupFragment) ((FirstRunSetupFragment)current).refreshState();
        });
    }
}
