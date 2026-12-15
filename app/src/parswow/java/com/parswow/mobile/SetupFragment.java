package com.parswow.mobile;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.Spinner;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.parswow.R;
import com.parswow.BuildConfig;
import com.parswow.MainActivity;
import com.parswow.XServerDisplayActivity;
import com.parswow.container.Container;
import com.parswow.container.ContainerManager;
import com.parswow.mobile.updates.AppUpdates;

import java.util.ArrayList;
import java.util.Comparator;

/** Persistent container and runtime controls; installation is a separate first-run screen. */
public class SetupFragment extends Fragment {
    private ParsWowActivity activity;
    private Spinner containerSpinner, profileSpinner;
    private TextView profileDescription;
    private View importButton, cancelImportButton, manageContainers;
    private TextView importStatus;
    private ProgressBar importProgress;
    private boolean hasContainers;
    private final Handler importHandler = new Handler(Looper.getMainLooper());
    private final Runnable refreshImport = new Runnable() {
        @Override public void run() {
            if (!isAdded() || getView() == null) return;
            renderImport();
            importHandler.postDelayed(this, 500);
        }
    };
    private ParsWowRuntimeProfiles profiles;
    private ArrayList<ParsWowRuntimeProfiles.Profile> profileList = new ArrayList<>();

    private static void hideParent(View child, int levels) {
        View target = child;
        for (int i = 0; i < levels && target != null && target.getParent() instanceof View; i++) target = (View)target.getParent();
        if (target != null) target.setVisibility(View.GONE);
    }

    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View content = inflater.inflate(R.layout.fragment_parswow_setup, container, false);
        android.content.Context c = inflater.getContext();
        int dp = Math.round(getResources().getDisplayMetrics().density);
        android.widget.LinearLayout wrapper = new android.widget.LinearLayout(c);
        wrapper.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.widget.LinearLayout top = new android.widget.LinearLayout(c);
        top.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        top.setPadding(26 * dp, 12 * dp, 26 * dp, 0);
        android.widget.LinearLayout.LayoutParams half = new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        half.setMargins(0, 0, 6 * dp, 0);
        top.addView(new com.parswow.mobile.security.IntegrityCard(c, () -> {
            if (getActivity() instanceof ParsWowActivity) ((ParsWowActivity)getActivity()).showHome();
        }), half);
        android.widget.LinearLayout.LayoutParams second = new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        second.setMargins(6 * dp, 0, 0, 0);
        top.addView(WebLinks.card(c), second);
        wrapper.addView(top, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrapper.addView(content, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return wrapper;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        activity = (ParsWowActivity)getActivity();
        AppUpdates updates = AppUpdates.get(activity);
        ((TextView)view.findViewById(R.id.TVAppUpdateVersion)).setText(getString(R.string.parswow_update_version, BuildConfig.VERSION_NAME));
        ((TextView)view.findViewById(R.id.TVAppUpdateHint)).setText(updates.isSupported()
                ? R.string.parswow_update_card_hint : R.string.parswow_update_card_dev);
        CheckBox automaticUpdates = view.findViewById(R.id.CBAutomaticAppUpdates);
        automaticUpdates.setChecked(updates.isSupported() && updates.isAutomatic());
        automaticUpdates.setEnabled(updates.isSupported());
        automaticUpdates.setOnCheckedChangeListener((button, checked) -> updates.setAutomatic(checked));
        view.findViewById(R.id.BTCheckAppUpdates).setOnClickListener(v -> activity.checkForAppUpdates());
        // Locked app: no self-update card, no container management (exactly one container exists).
        hideParent(view.findViewById(R.id.TVAppUpdateVersion), 2);
        containerSpinner = view.findViewById(R.id.SPActiveContainer);
        hideParent(containerSpinner, 1);
        manageContainers = view.findViewById(R.id.BTManageContainers);
        manageContainers.setOnClickListener(v -> {
            Intent intent = new Intent(activity, MainActivity.class);
            intent.putExtra("selected_menu_item_id", R.id.main_menu_containers);
            startActivity(intent);
        });
        view.findViewById(R.id.BTNewContainer).setOnClickListener(v -> {
            if (WowImportService.isRunning()) {
                Toast.makeText(activity, R.string.parswow_import_wait, Toast.LENGTH_LONG).show();
                return;
            }
            activity.showSection(FirstRunSetupFragment.forNewContainer());
        });
        importButton = view.findViewById(R.id.BTImportWow);
        cancelImportButton = view.findViewById(R.id.BTCancelWowImport);
        importStatus = view.findViewById(R.id.TVImportWowStatus);
        importProgress = view.findViewById(R.id.PBImportWow);
        importButton.setOnClickListener(v -> activity.withStoragePermissions(() -> {
            WowImportService.start(activity.getApplicationContext(), ParsWowContainers.resolve(activity));
            if (getView() != null) renderImport();
        }));
        cancelImportButton.setOnClickListener(v -> {
            WowImportService.cancel();
            cancelImportButton.setEnabled(false);
        });
        profileSpinner = view.findViewById(R.id.SPRuntimeProfile);
        profileDescription = view.findViewById(R.id.TVProfileDescription);

        profiles = ParsWowRuntimeProfiles.loadOrNull(activity);
        ArrayList<String> names = new ArrayList<>();
        if (profiles != null) {
            profileList = profiles.getProfiles();
            for (ParsWowRuntimeProfiles.Profile profile : profileList) names.add(profile.name);
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, R.layout.parswow_spinner_item, names);
        adapter.setDropDownViewResource(R.layout.parswow_spinner_dropdown_item);
        profileSpinner.setAdapter(adapter);
        profileSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View selectedView, int position, long id) {
                selectProfile(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        String selected = ParsWowConfig.getRuntimeProfile(activity);
        int initial = 0;
        for (int i = 0; i < profileList.size(); i++) {
            if (profileList.get(i).name.equals(selected)) {
                initial = i;
                break;
            }
        }
        if (!profileList.isEmpty()) profileSpinner.setSelection(initial, false);

    }

    @Override
    public void onResume() {
        super.onResume();
        // Container management can create, rename, or remove entries while this
        // setup view stays on the back stack.
        refreshContainers();
        importHandler.post(refreshImport);
    }

    @Override public void onPause() {
        importHandler.removeCallbacks(refreshImport);
        super.onPause();
    }

    @Override public void onDestroyView() {
        importHandler.removeCallbacks(refreshImport);
        super.onDestroyView();
    }

    private void renderImport() {
        WowImportService.State state = WowImportService.state();
        importButton.setEnabled(hasContainers && !state.running);
        manageContainers.setEnabled(!state.running);
        containerSpinner.setEnabled(hasContainers && !state.running);
        cancelImportButton.setVisibility(state.running ? View.VISIBLE : View.GONE);
        importProgress.setVisibility(state.running ? View.VISIBLE : View.GONE);
        importProgress.setIndeterminate(state.total == 0);
        if (state.total > 0) importProgress.setProgress(state.percent());
        importStatus.setVisibility(state.message.isEmpty() ? View.GONE : View.VISIBLE);
        importStatus.setText(state.message);
        importStatus.setTextColor(activity.getColor(state.error ? R.color.parswow_error : R.color.parswow_text_dim));
        if (!state.running) cancelImportButton.setEnabled(true);
    }

    private void refreshContainers() {
        ArrayList<Container> containers = new ContainerManager(activity).getContainers();
        hasContainers = !containers.isEmpty();
        containers.sort(Comparator.comparingInt(container -> container.id));
        Container active = ParsWowContainers.resolve(activity);
        ArrayList<String> labels = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < containers.size(); i++) {
            Container container = containers.get(i);
            labels.add(getString(R.string.parswow_settings_container_entry, container.getName(), container.id));
            if (active != null && container.id == active.id) selected = i;
        }
        if (containers.isEmpty()) labels.add(getString(R.string.parswow_settings_container_empty));

        containerSpinner.setOnItemSelectedListener(null);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, R.layout.parswow_spinner_item, labels);
        adapter.setDropDownViewResource(R.layout.parswow_spinner_dropdown_item);
        containerSpinner.setAdapter(adapter);
        containerSpinner.setEnabled(hasContainers && !WowImportService.isRunning());
        containerSpinner.setSelection(selected, false);
        containerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View selectedView, int position, long id) {
                if (position < 0 || position >= containers.size()) return;
                Container container = containers.get(position);
                if (container.id == ParsWowConfig.getContainerId(activity)) return;
                if (WowImportService.isRunning()) {
                    Toast.makeText(activity, R.string.parswow_import_wait, Toast.LENGTH_LONG).show();
                    refreshContainers();
                    return;
                }
                XServerDisplayActivity session = XServerDisplayActivity.getActiveInstance();
                if ((session != null && session.isSessionActive()) || OneButtonLauncher.isRunning() || PrivateGameLauncher.isRunning()
                        || ProcessScanner.isWineSessionRunning()) {
                    // Launchers reuse the live Wine session. Changing its target
                    // would otherwise pair another prefix's files with that session.
                    Toast.makeText(activity, R.string.parswow_settings_container_busy, Toast.LENGTH_LONG).show();
                    refreshContainers();
                    return;
                }
                ParsWowContainers.remember(activity, container);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void selectProfile(int position) {
        if (profiles == null || position < 0 || position >= profileList.size()) return;
        ParsWowRuntimeProfiles.Profile profile = profileList.get(position);
        ParsWowConfig.setRuntimeProfile(activity, profile.name);
        profileDescription.setText(profile.description);
    }
}
