package com.parswow.mobile;

import android.app.AlertDialog;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Environment;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.Spinner;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.parswow.R;

import java.util.ArrayList;
import java.util.Arrays;

public class ParsWowSettingsFragment extends Fragment {
    private ParsWowActivity activity;
    private Spinner resolutionSpinner;
    /** The screen the resolution list was built for. */
    private String resolutionScreen;
    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_parswow_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        activity = (ParsWowActivity)getActivity();
        setUpGamePreferences(view);

        resolutionSpinner = view.findViewById(R.id.SPGameResolution);
        setUpResolution(resolutionSpinner);

        CheckBox saveMemory = view.findViewById(R.id.CBSaveMemory);
        saveMemory.setChecked(ParsWowConfig.isSaveMemory(activity));
        saveMemory.setOnCheckedChangeListener((button, checked) -> {
            ParsWowConfig.setSaveMemory(activity, checked);
            activity.updateStageStatus(getString(R.string.parswow_settings_saved), false);
        });

        CheckBox disableVoiceChat = view.findViewById(R.id.CBDisableWowVoiceChat);
        disableVoiceChat.setChecked(ParsWowConfig.isWowVoiceChatDisabled(activity));
        disableVoiceChat.setOnCheckedChangeListener((button, checked) -> {
            ParsWowConfig.setWowVoiceChatDisabled(activity, checked);
            activity.updateStageStatus(getString(R.string.parswow_settings_saved), false);
        });

        CheckBox disableGamepad = view.findViewById(R.id.CBDisableVirtualGamepad);
        CheckBox mobileTouch = view.findViewById(R.id.CBMobileTouch);
        mobileTouch.setChecked(ParsWowConfig.isMobileTouchEnabled(activity));
        disableGamepad.setEnabled(!mobileTouch.isChecked());
        mobileTouch.setOnCheckedChangeListener((button, checked) -> {
            ParsWowConfig.setMobileTouchEnabled(activity, checked);
            disableGamepad.setEnabled(!checked);
            activity.updateStageStatus(getString(R.string.parswow_mobile_touch_next_launch), false);
        });
        disableGamepad.setChecked(ParsWowConfig.isVirtualGamepadDisabled(activity));
        disableGamepad.setOnCheckedChangeListener((button, checked) -> {
            ParsWowConfig.setVirtualGamepadDisabled(activity, checked);
            activity.updateStageStatus(getString(R.string.parswow_settings_saved), false);
        });

        CheckBox keepRunning = view.findViewById(R.id.CBKeepRunningInBackground);
        keepRunning.setChecked(ParsWowConfig.isKeepRunningInBackground(activity));
        keepRunning.setOnCheckedChangeListener((button, checked) -> {
            ParsWowConfig.setKeepRunningInBackground(activity, checked);
            activity.updateStageStatus(getString(R.string.parswow_settings_saved), false);
        });

        CheckBox pictureInPicture = view.findViewById(R.id.CBPictureInPicture);
        pictureInPicture.setChecked(ParsWowConfig.isPictureInPicture(activity));
        pictureInPicture.setOnCheckedChangeListener((button, checked) -> {
            ParsWowConfig.setPictureInPicture(activity, checked);
            activity.updateStageStatus(getString(R.string.parswow_settings_saved), false);
        });

        CheckBox startInputBridge = view.findViewById(R.id.CBStartInputBridge);
        startInputBridge.setChecked(ParsWowConfig.isStartInputBridge(activity));
        startInputBridge.setOnCheckedChangeListener((button, checked) -> {
            ParsWowConfig.setStartInputBridge(activity, checked);
            boolean found = InputBridgeCompanion.hostExe(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)).isFile();
            activity.updateStageStatus(getString(checked && !found
                    ? R.string.parswow_settings_input_bridge_missing
                    : R.string.parswow_settings_saved), false);
        });

        CheckBox performanceOverlay = view.findViewById(R.id.CBPerformanceOverlay);
        performanceOverlay.setChecked(ParsWowConfig.isPerformanceOverlay(activity));
        performanceOverlay.setOnCheckedChangeListener((button, checked) -> {
            ParsWowConfig.setPerformanceOverlay(activity, checked);
            activity.updateStageStatus(getString(R.string.parswow_settings_saved), false);
        });
    }

    private void setUpGamePreferences(View view) {
        Spinner region = view.findViewById(R.id.SPSettingsRegion);
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(activity,
                R.array.parswow_regions, R.layout.parswow_spinner_item);
        adapter.setDropDownViewResource(R.layout.parswow_spinner_dropdown_item);
        region.setAdapter(adapter);
        region.setSelection(Arrays.asList(WowFirstBoot.REGIONS).indexOf(ParsWowConfig.getGameRegion(activity)), false);
        region.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View child, int position, long id) {
                String selected = WowFirstBoot.REGIONS[position];
                String current = ParsWowConfig.getGameRegion(activity);
                if (selected.equals(current)) return;
                // The installed Battle.net app only signs in to its own side.
                if (WowFirstBoot.isChina(selected) != WowFirstBoot.isChina(current)
                        && BattleNetManager.isInstalled(ParsWowContainers.resolve(activity))) {
                    region.setSelection(Arrays.asList(WowFirstBoot.REGIONS).indexOf(current), false);
                    new AlertDialog.Builder(activity)
                            .setMessage(R.string.parswow_settings_region_china)
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                    return;
                }
                ParsWowConfig.setGameRegionOverride(activity, selected);
                activity.updateStageStatus(getString(R.string.parswow_settings_saved), false);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    /**
     * The activity handles screen changes itself, so folding or unfolding
     * keeps this fragment. Rebuild the list for the new screen.
     */
    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (resolutionSpinner == null || activity == null) return;
        String screen = ParsWowConfig.currentNativeScreenSize(activity);
        if (screen != null && !screen.equals(resolutionScreen)) setUpResolution(resolutionSpinner);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        resolutionSpinner = null;
    }

    private void setUpResolution(Spinner spinner) {
        spinner.setOnItemSelectedListener(null);
        final String nativeSize = ParsWowConfig.currentNativeScreenSize(activity);
        resolutionScreen = nativeSize;
        final String[] sizes = MemoryTransforms.screenSizeOptions(nativeSize);
        ArrayList<String> labels = new ArrayList<>();
        for (String size : sizes) {
            if (size.equals(MemoryTransforms.DEFAULT_SCREEN_SIZE)) {
                labels.add(getString(R.string.parswow_settings_resolution_default, size));
            } else if (size.equals(nativeSize)) {
                labels.add(getString(R.string.parswow_settings_resolution_native, size));
            } else {
                labels.add(size);
            }
        }
        String current = ParsWowConfig.getGameScreenSize(activity);
        // A size set outside this list (by hand in the prefs) stays selectable.
        if (!Arrays.asList(sizes).contains(current)) labels.add(current);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, R.layout.parswow_spinner_item, labels);
        adapter.setDropDownViewResource(R.layout.parswow_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        int index = Arrays.asList(sizes).indexOf(current);
        spinner.setSelection(index >= 0 ? index : labels.size() - 1, false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View selectedView, int position, long id) {
                String size = position < sizes.length ? sizes[position] : current;
                if (size.equals(ParsWowConfig.getGameScreenSize(activity))) return;
                ParsWowConfig.setGameScreenSize(activity, size);
                activity.updateStageStatus(getString(R.string.parswow_settings_saved), false);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

}
