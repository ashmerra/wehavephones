package com.parswow.mobile;

import android.util.Log;
import android.widget.Toast;

import com.parswow.mobile.addons.required.ConsolePortUpdater;
import com.parswow.BuildConfig;
import com.parswow.R;
import com.parswow.XServerDisplayActivity;
import com.parswow.container.Container;
import com.parswow.container.Shortcut;
import com.parswow.core.EnvVars;
import com.parswow.core.FileUtils;
import com.parswow.winhandler.WinHandler;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

public final class ParsWowPlayController {
    private ParsWowPlayController() {}

    private static boolean blockDuringImport(ParsWowActivity activity) {
        if (!WowImportService.isRunning()) return false;
        activity.updateStageStatus(activity.getString(R.string.parswow_import_wait), true);
        return true;
    }

    /** Play always goes through Battle.net, which signs the game in. */
    public static void play(final ParsWowActivity activity) {
        if (blockDuringImport(activity)) return;
        if (RuntimeStageController.isRunning()) {
            activity.updateStageStatus(activity.getString(R.string.parswow_stage_already_running), false);
            return;
        }
        if (OneButtonLauncher.isRunning()) {
            activity.updateStageStatus(activity.getString(R.string.parswow_launch_in_progress), false);
            return;
        }
        activity.updateStageStatus(activity.getString(R.string.parswow_stage_preparing), false);

        Executors.newSingleThreadExecutor().execute(() -> {
            final ParsWowStatus status = ParsWowStatus.load(activity.getApplicationContext());
            if (status.container == null) {
                activity.runOnUiThread(() -> activity.updateStageStatus(activity.getString(R.string.parswow_stage_setup_required), true));
                return;
            }
            if (status.profiles == null) {
                activity.runOnUiThread(() -> activity.updateStageStatus(activity.getString(R.string.parswow_stage_no_profiles), true));
                return;
            }

            // Controller play needs ConsolePort in every non-Forever game; never blocks the launch.
            ConsolePortUpdater.Report controllers = ConsolePortUpdater.ensureInstalled(
                    activity.getApplicationContext(), status.container,
                    (product, version) -> activity.runOnUiThread(() -> activity.updateStageStatus(
                            activity.getString(R.string.parswow_stage_consoleport, version, product.getDisplayName()), false)));
            Log.i(ConsolePortUpdater.TAG, controllers.summary());

            if (status.profiles.isHandoff()) {
                activity.runOnUiThread(() -> {
                    RuntimeStageController.start(activity, activity::updateStageStatus);
                    activity.updateStageStatus(activity.getString(R.string.parswow_stage_handoff_started), false);
                });
                return;
            }

            activity.runOnUiThread(() -> startOneButton(activity));
        });
    }

    /**
     * Ask Battle.net to install a game it lists but that is not on disk
     * ({@code Battle.net.exe --game=<id> --install}). A running client gets the
     * request forwarded in-session; otherwise the verified runtime is applied
     * and Battle.net starts with the flags. The user confirms the install
     * (location, size) in the Battle.net window.
     */
    public static void install(final ParsWowActivity activity, final BattleNetGames.Game game) {
        if (blockDuringImport(activity)) return;
        final String name = game.getDisplayName();
        final String flags = ParsWowLaunchPlan.installFlags(game.bnetGameId());
        if (flags.isEmpty()) {
            activity.updateStageStatus(activity.getString(R.string.parswow_install_unknown_id, name), true);
            return;
        }
        if (OneButtonLauncher.isRunning() || RuntimeStageController.isRunning()) {
            activity.updateStageStatus(activity.getString(R.string.parswow_launch_in_progress), false);
            return;
        }
        activity.updateStageStatus(activity.getString(R.string.parswow_install_starting, name), false);

        Executors.newSingleThreadExecutor().execute(() -> {
            final android.content.Context context = activity.getApplicationContext();
            XServerDisplayActivity session = XServerDisplayActivity.getActiveInstance();
            WinHandler winHandler = session != null && session.isSessionActive() ? session.getWinHandler() : null;
            if (winHandler != null && ProcessScanner.isLauncherRunning()) {
                final Container container = ParsWowContainers.resolve(context);
                String command = ParsWowLaunchPlan.winHandlerCommand(ParsWowLaunchPlan.INSTALL_BAT_GUEST);
                if (container == null || !FileUtils.write(ParsWowPaths.installBat(container),
                        ParsWowLaunchPlan.installBat(ParsWowPaths.bnetGuestDir(container), game.bnetGameId()).getBytes(StandardCharsets.UTF_8))) {
                    activity.runOnUiThread(() -> activity.updateStageStatus(
                            activity.getString(R.string.parswow_launch_write_failed, ParsWowLaunchPlan.INSTALL_BAT_NAME), true));
                    return;
                }
                winHandler.exec(command);
                activity.runOnUiThread(() -> {
                    activity.updateStageStatus(activity.getString(R.string.parswow_install_sent, name), false);
                    ParsWowSessionLauncher.launch(activity, container, null);
                });
                return;
            }

            final ParsWowRuntimeApplier.Result result = ParsWowRuntimeApplier.apply(activity, ParsWowRuntimeApplier.Stage.BATTLE_NET);
            ParsWowRuntimeProfiles profiles = ParsWowRuntimeProfiles.loadOrNull(context);
            if (!result.success || profiles == null || result.profile == null) {
                final String message = activity.getString(R.string.parswow_stage_apply_failed) + ": " + result.errors;
                activity.runOnUiThread(() -> activity.updateStageStatus(message, true));
                return;
            }
            String startBat = ParsWowLaunchPlan.appendBnetFlags(profiles.buildBnetBat(result.profile), flags);
            if (!FileUtils.write(ParsWowPaths.startBat(result.container), startBat.getBytes(StandardCharsets.UTF_8))) {
                activity.runOnUiThread(() -> activity.updateStageStatus(
                        activity.getString(R.string.parswow_launch_write_failed, ParsWowLaunchPlan.START_BAT_NAME), true));
                return;
            }
            final File shortcut = ParsWowShortcuts.ensureShortcut(result.container,
                    ParsWowLaunchPlan.START_SHORTCUT_NAME, ParsWowLaunchPlan.START_BAT_GUEST);
            activity.runOnUiThread(() -> {
                if (shortcut != null && ParsWowSessionLauncher.launch(activity, result.container, shortcut)) {
                    activity.updateStageStatus(activity.getString(R.string.parswow_install_sent, name), false);
                }
                else {
                    activity.updateStageStatus(activity.getString(R.string.parswow_stage_launch_failed), true);
                }
            });
        });
    }

    /**
     * Single-runtime one-button flow under the launch overlay; after it steps
     * aside, stage changes are mirrored as toasts over the game.
     */
    private static void startOneButton(final ParsWowActivity activity) {
        final android.content.Context appContext = activity.getApplicationContext();
        final OneButtonLauncher.Stage[] shown = {null};
        LaunchOverlayController.begin(activity);
        OneButtonLauncher.start(activity, new OneButtonLauncher.Listener() {
            @Override
            public void onStage(OneButtonLauncher.Stage stage, String message, boolean error) {
                activity.updateStageStatus(message, error);
                boolean covered = LaunchOverlayController.isCovering();
                LaunchOverlayController.onOneButtonStage(appContext, stage, message, error);
                if (stage == shown[0] && !error) return;
                shown[0] = stage;
                if (!covered) Toast.makeText(appContext, message, error ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onProgress(double progress) {
                LaunchOverlayController.onOneButtonProgress(progress);
            }
        });
    }

    /**
     * Play's "Open Battle.net" (and Play with no game installed yet): start
     * Battle.net alone, which signs in with the login it saved itself.
     */
    public static void openBattleNet(ParsWowActivity activity, ParsWowActivity.StageUpdater listener) {
        if (blockDuringImport(activity)) return;
        listener.onStageUpdate(activity.getString(R.string.parswow_bnet_launching), false);
        XServerDisplayActivity live = XServerDisplayActivity.getActiveInstance();
        if (live != null && live.isSessionActive()) {
            Container container = ParsWowContainers.resolve(activity);
            if (container != null) ParsWowSessionLauncher.launch(activity, container, null);
            return;
        }
        Executors.newSingleThreadExecutor().execute(() -> {
            ParsWowRuntimeApplier.Result result = ParsWowRuntimeApplier.apply(activity, ParsWowRuntimeApplier.Stage.BATTLE_NET);
            if (!result.success) {
                final String message = activity.getString(R.string.parswow_stage_apply_failed) + ": " + result.errors;
                activity.runOnUiThread(() -> listener.onStageUpdate(message, true));
                return;
            }
            final Container container = result.container;
            ParsWowStatus status = ParsWowStatus.load(activity.getApplicationContext());
            BattleNetGames.Game selected = BattleNetGames.pick(status.games, ParsWowConfig.getProductDir(activity));
            final File shortcut = ParsWowShortcuts.ensureBnetShortcut(container);
            String javascriptMode = BuildConfig.DEBUG && shortcut != null
                    ? new EnvVars(new Shortcut(container, shortcut).getExtra("envVars")).get("WHP_BNET_V8_MODE") : "";
            String flags = ParsWowLaunchPlan.openFlags(selected != null ? selected.bnetGameId() : null,
                    javascriptMode, BuildConfig.DEBUG);
            if (!flags.isEmpty()) {
                File batch = ParsWowPaths.bnetBat(container);
                String content = FileUtils.readString(batch);
                if (content == null || !FileUtils.write(batch,
                        ParsWowLaunchPlan.appendBnetFlags(content, flags).getBytes(StandardCharsets.UTF_8))) {
                    activity.runOnUiThread(() -> listener.onStageUpdate(
                            activity.getString(R.string.parswow_launch_write_failed, "bnet.bat"), true));
                    return;
                }
            }
            // Pressing Play in Battle.net then also closes Battle.net, as Play's launch does.
            String exitStatus = ParsWowBnetConfig.applyExitOnGameLaunch(ParsWowPaths.bnetRoamingDir(container),
                    ParsWowPaths.parswowDir(activity));
            Log.i(OneButtonLauncher.TAG, "game launch: " + exitStatus);
            activity.runOnUiThread(() -> {
                if (ParsWowSessionLauncher.launch(activity, container, shortcut)) {
                    activity.updateStageStatus(activity.getString(R.string.parswow_bnet_launching), false);
                    startLauncherReaper(activity);
                }
                else listener.onStageUpdate(activity.getString(R.string.parswow_stage_launch_failed), true);
            });
        });
    }

    /** Closes Battle.net once WoW runs. */
    static void startLauncherReaper(final ParsWowActivity activity) {
        ParsWowLauncherReaper.start(activity, new ParsWowLauncherReaper.Listener() {
            @Override
            public void onLauncherClosed(final int count) {
                activity.runOnUiThread(() -> {
                    String message = activity.getString(R.string.parswow_memory_launcher_closed, count);
                    activity.updateStageStatus(message, false);
                    Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
                });
            }

            @Override
            public void onLauncherCloseSkipped(final String message) {
                activity.runOnUiThread(() -> activity.updateStageStatus(message, false));
            }
        });
    }
    /**
     * Play for the private server: starts the 4.3.4 client directly (no Battle.net) under the
     * launch overlay, signed in with the website account. See {@link PrivateGameLauncher}.
     */
    public static void playPrivate(final ParsWowActivity activity) {
        if (blockDuringImport(activity)) return;
        if (PrivateGameLauncher.isRunning() || OneButtonLauncher.isRunning() || RuntimeStageController.isRunning()) {
            activity.updateStageStatus(activity.getString(R.string.parswow_launch_in_progress), false);
            return;
        }
        activity.updateStageStatus(activity.getString(R.string.parswow_stage_preparing), false);
        final android.content.Context appContext = activity.getApplicationContext();
        final OneButtonLauncher.Stage[] shown = {null};
        LaunchOverlayController.begin(activity);
        PrivateGameLauncher.start(activity, new OneButtonLauncher.Listener() {
            @Override
            public void onStage(OneButtonLauncher.Stage stage, String message, boolean error) {
                activity.updateStageStatus(message, error);
                boolean covered = LaunchOverlayController.isCovering();
                LaunchOverlayController.onOneButtonStage(appContext, stage, message, error);
                if (stage == shown[0] && !error) return;
                shown[0] = stage;
                if (!covered) Toast.makeText(appContext, message, error ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
            }
        });
    }
}
