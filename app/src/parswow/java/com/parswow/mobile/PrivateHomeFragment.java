package com.parswow.mobile;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListPopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.parswow.R;
import com.parswow.container.Container;
import com.parswow.xenvironment.ImageFs;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The menu's Play screen for the private server: sign in with the server's website
 * account, then Play. Replaces the Battle.net game list.
 */
public class PrivateHomeFragment extends Fragment {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    private ParsWowActivity activity;
    private View loginPanel, registerPanel, playPanel, playButton, archSwitch, driverSection;
    private EditText regUser, regEmail, regPhone, regInvite, regPass, regPass2;
    private Button registerButton;
    private TextView regError;
    private boolean registering;
    private EditText userField, passwordField;
    private CheckBox rememberBox;
    private Button loginButton, scanButton;
    private TextView serverName, signedIn, clientStatus, loginError, stageStatus, archName, playLabel;
    private DriverPicker driverPicker;
    private ListPopupWindow archPopup;
    private boolean loggingIn;
    private boolean systemReady, clientReady;
    private boolean scanning, scanTried;
    private File clientRoot;
    private String stageMessage = "";
    private boolean stageError;

    private final ParsWowActivity.StageUpdater stageUpdater = (message, error) -> {
        if (!isAdded()) return;
        stageMessage = message;
        stageError = error;
        render();
    };

    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View content = inflater.inflate(R.layout.fragment_private_home, container, false);
        // Website card beside the login/play panel: create account, store, armory, download.
        android.widget.LinearLayout wrapper = new android.widget.LinearLayout(inflater.getContext());
        wrapper.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        wrapper.addView(content, new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        android.widget.ScrollView side = new android.widget.ScrollView(inflater.getContext());
        int dp = Math.round(getResources().getDisplayMetrics().density);
        side.setPadding(0, 16 * dp, 16 * dp, 16 * dp);
        side.setClipToPadding(false);
        side.addView(WebLinks.card(inflater.getContext()));
        wrapper.addView(side, new android.widget.LinearLayout.LayoutParams(220 * dp, ViewGroup.LayoutParams.MATCH_PARENT));
        return wrapper;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        activity = (ParsWowActivity)getActivity();
        final ServerConfig config = ServerConfig.get(activity);
        loginPanel = view.findViewById(R.id.LLLoginPanel);
        registerPanel = view.findViewById(R.id.LLRegisterPanel);
        regUser = view.findViewById(R.id.ETRegUser);
        regEmail = view.findViewById(R.id.ETRegEmail);
        regPhone = view.findViewById(R.id.ETRegPhone);
        regInvite = view.findViewById(R.id.ETRegInvite);
        regPass = view.findViewById(R.id.ETRegPass);
        regPass2 = view.findViewById(R.id.ETRegPass2);
        regError = view.findViewById(R.id.TVRegError);
        registerButton = view.findViewById(R.id.BTRegister);
        playPanel = view.findViewById(R.id.LLPlayPanel);
        playButton = view.findViewById(R.id.BTPlay);
        playLabel = view.findViewById(R.id.TVPlayLabel);
        archSwitch = view.findViewById(R.id.LLArchSwitch);
        archName = view.findViewById(R.id.TVArchName);
        driverSection = view.findViewById(R.id.LLDriverSection);
        userField = view.findViewById(R.id.ETSiteUser);
        passwordField = view.findViewById(R.id.ETSitePass);
        rememberBox = view.findViewById(R.id.CBRememberPassword);
        loginButton = view.findViewById(R.id.BTSiteLogin);
        scanButton = view.findViewById(R.id.BTScanClient);
        serverName = view.findViewById(R.id.TVServerName);
        signedIn = view.findViewById(R.id.TVSignedIn);
        clientStatus = view.findViewById(R.id.TVClientStatus);
        loginError = view.findViewById(R.id.TVLoginError);
        stageStatus = view.findViewById(R.id.TVStageStatus);
        serverName.setText(ServerConfig.SERVER_NAME);
        driverPicker = new DriverPicker(this, driverSection,
                view.findViewById(R.id.LLDriverSwitch), view.findViewById(R.id.TVDriverName));

        userField.setText(SiteAuth.lastUsername(activity));
        rememberBox.setChecked(true);
        loginButton.setOnClickListener(v -> signIn());
        passwordField.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                signIn();
                return true;
            }
            return false;
        });
        view.findViewById(R.id.TVSiteRegister).setOnClickListener(v -> {
            registering = true;
            regError.setVisibility(View.GONE);
            render();
        });
        view.findViewById(R.id.TVRegBack).setOnClickListener(v -> {
            registering = false;
            render();
        });
        registerButton.setOnClickListener(v -> createAccount());
        view.findViewById(R.id.TVSiteForgot).setOnClickListener(v -> showForgotDialog());
        view.findViewById(R.id.BTSiteLogout).setOnClickListener(v -> {
            SiteAuth.logout(activity);
            scanTried = false;
            passwordField.setText("");
            render();
        });
        archSwitch.setOnClickListener(v -> showArchChoices());
        scanButton.setOnClickListener(v -> scanClient());
        playButton.setOnClickListener(v -> play());
    }

    @Override
    public void onResume() {
        super.onResume();
        activity.setStageUpdater(stageUpdater);
        activity.setAtmosphereAnimated(true);
        render();
        refreshStatus();
        driverPicker.refresh();
    }

    @Override
    public void onPause() {
        if (archPopup != null) archPopup.dismiss();
        activity.setStageUpdater(null);
        activity.setAtmosphereAnimated(false);
        super.onPause();
    }

    // ---- sign in -------------------------------------------------------------------------

    private void signIn() {
        if (loggingIn) return;
        final String username = userField.getText().toString().trim();
        final String password = passwordField.getText().toString();
        final boolean remember = rememberBox.isChecked();
        loggingIn = true;
        loginError.setVisibility(View.GONE);
        loginButton.setEnabled(false);
        loginButton.setText(R.string.parswow_site_logging_in);
        final Context appContext = activity.getApplicationContext();
        final ParsWowActivity host = activity;
        WORKER.execute(() -> {
            final SiteAuth.Result result = SiteAuth.login(appContext, username, password, remember);
            host.runOnUiThread(() -> {
                loggingIn = false;
                if (!isAdded() || getView() == null) return;
                loginButton.setEnabled(true);
                loginButton.setText(R.string.parswow_site_login);
                if (result.ok) {
                    passwordField.setText("");
                    render();
                    if (systemReady && !clientReady) scanClient();
                }
                else {
                    loginError.setText(result.message);
                    loginError.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void createAccount() {
        if (loggingIn) return;
        final String password = regPass.getText().toString();
        if (!password.equals(regPass2.getText().toString())) {
            regError.setText(R.string.parswow_reg_mismatch);
            regError.setVisibility(View.VISIBLE);
            return;
        }
        final String username = regUser.getText().toString().trim();
        final String email = regEmail.getText().toString().trim();
        final String phone = regPhone.getText().toString().trim();
        final String invite = regInvite.getText().toString().trim();
        final boolean remember = rememberBox.isChecked();
        loggingIn = true;
        regError.setVisibility(View.GONE);
        registerButton.setEnabled(false);
        registerButton.setText(R.string.parswow_reg_creating);
        final Context appContext = activity.getApplicationContext();
        final ParsWowActivity host = activity;
        WORKER.execute(() -> {
            final SiteAuth.Result result = SiteAuth.register(appContext, username, email, password, phone, invite, remember);
            host.runOnUiThread(() -> {
                loggingIn = false;
                if (!isAdded() || getView() == null) return;
                registerButton.setEnabled(true);
                registerButton.setText(R.string.parswow_reg_submit);
                if (result.ok) {
                    registering = false;
                    regPass.setText("");
                    regPass2.setText("");
                    render();
                    if (systemReady && !clientReady) scanClient();
                }
                else {
                    regError.setText(result.message);
                    regError.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void showForgotDialog() {
        final Context context = requireContext();
        final float density = context.getResources().getDisplayMetrics().density;
        final android.widget.LinearLayout form = new android.widget.LinearLayout(context);
        form.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = Math.round(20 * density);
        form.setPadding(pad, pad / 2, pad, 0);
        final EditText user = new EditText(context);
        user.setHint(R.string.parswow_site_username);
        user.setSingleLine(true);
        user.setText(userField.getText());
        final EditText email = new EditText(context);
        email.setHint(R.string.parswow_reg_email);
        email.setSingleLine(true);
        email.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        form.addView(user);
        form.addView(email);
        new androidx.appcompat.app.AlertDialog.Builder(context, R.style.ParsWowDialog)
                .setTitle(R.string.parswow_forgot_title)
                .setView(form)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.parswow_forgot_send, (dialog, which) -> {
                    final String name = user.getText().toString();
                    final String mail = email.getText().toString();
                    final Context appContext = context.getApplicationContext();
                    final ParsWowActivity host = activity;
                    WORKER.execute(() -> {
                        final SiteAuth.Result result = SiteAuth.forgotPassword(appContext, name, mail);
                        host.runOnUiThread(() -> Toast.makeText(appContext, result.message, Toast.LENGTH_LONG).show());
                    });
                })
                .show();
    }

    // ---- play ----------------------------------------------------------------------------

    private void play() {
        if (!SiteAuth.isSignedIn(activity)) return;
        if (!systemReady) {
            activity.updateStageStatus(getString(R.string.parswow_pg_setup_first), true);
            activity.showSection(new SetupFragment());
            return;
        }
        if (!clientReady) {
            scanClient();
            return;
        }
        final ParsWowActivity host = activity;
        WORKER.execute(() -> {
            final com.parswow.mobile.security.IntegrityGuard.Result result = com.parswow.mobile.security.IntegrityGuard.check(host);
            host.runOnUiThread(() -> {
                if (host.isFinishing() || host.isDestroyed()) return;
                if (!result.ok()) { host.onIntegrityFailure(result); return; }
                ServerConfig config = ServerConfig.get(host);
                LaunchOverlayController.setGame(new LaunchOverlayController.Game(
                        config.serverName, getString(R.string.parswow_pg_game_line), 0xFFFFB400, "C"));
                ParsWowPlayController.playPrivate(host);
            });
        });
    }

    /**
     * Looks for Pars-WoW.exe on every drive, then points the game's realmlist.wtf and
     * Config.wtf at the server (account name prefilled). Runs in the background.
     */
    private void scanClient() {
        if (scanning || !isAdded()) return;
        scanning = true;
        scanTried = true;
        render();
        final Context appContext = activity.getApplicationContext();
        final ParsWowActivity host = activity;
        final View view = getView();
        WORKER.execute(() -> {
            ClientLocator.Found found = null;
            String problem = null;
            try {
                Container container = ParsWowContainers.resolve(appContext);
                if (container != null) {
                    found = ClientLocator.search(appContext, container);
                    if (found != null) {
                        ServerConfig config = ServerConfig.get(appContext);
                        SiteAuth.Session session = SiteAuth.saved(appContext);
                        PrivateClient.prepare(found.hostDir, PrivateClient.detectLocale(found.hostDir),
                                PrivateClient.REALMLIST, session != null ? session.account : null,
                                config.gxApi, ParsWowConfig.getGameScreenSize(appContext));
                    }
                }
            }
            catch (Throwable failure) {
                problem = appContext.getString(R.string.parswow_pg_prepare_failed, String.valueOf(failure.getMessage()));
            }
            final ClientLocator.Found result = found;
            final String error = problem;
            host.runOnUiThread(() -> {
                scanning = false;
                if (getView() != view || !isAdded()) return;
                clientRoot = result != null ? result.hostDir : null;
                clientReady = result != null && PrivateClient.isInstalled(result.hostDir);
                render();
                if (error != null) host.updateStageStatus(error, true);
                else if (!clientReady) host.updateStageStatus(getString(R.string.parswow_pg_scan_not_found), true);
            });
        });
    }

    private void showArchChoices() {
        if (archPopup != null) return;
        final Context context = requireContext();
        final PrivateClient.Arch[] values = PrivateClient.Arch.values();
        final String[] labels = {getString(R.string.parswow_pg_arch_auto),
                getString(R.string.parswow_pg_arch_32), getString(R.string.parswow_pg_arch_64)};
        final ListPopupWindow popup = new ListPopupWindow(context);
        archPopup = popup;
        popup.setAnchorView(archSwitch);
        popup.setWidth(archSwitch.getWidth());
        popup.setBackgroundDrawable(context.getDrawable(R.drawable.parswow_card_background));
        popup.setModal(true);
        popup.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_list_item_1, labels));
        popup.setOnDismissListener(() -> archPopup = null);
        popup.setOnItemClickListener((parent, item, position, id) -> {
            popup.dismiss();
            PrivateClient.Arch arch = values[position];
            if (clientRoot != null && clientReady) {
                if (arch == PrivateClient.Arch.X86 && !PrivateClient.has32(clientRoot)) {
                    Toast.makeText(context, getString(R.string.parswow_pg_arch_missing, PrivateClient.EXE_32), Toast.LENGTH_LONG).show();
                    return;
                }
                if (arch == PrivateClient.Arch.X64 && !PrivateClient.has64(clientRoot)) {
                    Toast.makeText(context, getString(R.string.parswow_pg_arch_missing, PrivateClient.EXE_64), Toast.LENGTH_LONG).show();
                    return;
                }
            }
            ParsWowConfig.setClientArch(context, arch);
            renderArch();
        });
        popup.show();
    }

    // ---- rendering -----------------------------------------------------------------------

    private void refreshStatus() {
        final Context appContext = activity.getApplicationContext();
        final ParsWowActivity host = activity;
        final View view = getView();
        WORKER.execute(() -> {
            boolean system = false, client = false;
            File root = null;
            try {
                ClientLocator.restore(appContext);
                Container container = ParsWowContainers.resolve(appContext);
                system = ImageFs.find(appContext).isValid() && container != null;
                if (container != null) {
                    root = PrivateClient.hostRoot(container, ServerConfig.get(appContext));
                    client = PrivateClient.isInstalled(root);
                }
            }
            catch (Throwable ignored) { /* shown as not ready */ }
            final boolean systemOk = system, clientOk = client;
            final File clientDir = root;
            host.runOnUiThread(() -> {
                if (getView() != view || !isAdded()) return;
                systemReady = systemOk;
                clientReady = clientOk;
                clientRoot = clientDir;
                render();
                // Signed in but no game folder yet: search the drives once on its own.
                if (systemOk && !clientOk && !scanTried && SiteAuth.isSignedIn(activity)) scanClient();
            });
        });
    }

    private void render() {
        if (!isAdded() || getView() == null) return;
        SiteAuth.Session session = SiteAuth.saved(activity);
        boolean in = session != null;
        loginPanel.setVisibility(!in && !registering ? View.VISIBLE : View.GONE);
        registerPanel.setVisibility(!in && registering ? View.VISIBLE : View.GONE);
        playPanel.setVisibility(in ? View.VISIBLE : View.GONE);
        if (in) {
            signedIn.setText(getString(R.string.parswow_site_signed_in, session.account));
            String exe = clientReady ? PrivateClient.pickExecutable(clientRoot, ParsWowConfig.getClientArch(activity)) : "";
            if (scanning) clientStatus.setText(R.string.parswow_pg_scanning);
            else if (clientReady) clientStatus.setText(getString(R.string.parswow_pg_client_at, exe, String.valueOf(ClientLocator.currentGuest())));
            else clientStatus.setText(R.string.parswow_pg_client_missing);
            // Play only appears once the game folder has been found and prepared.
            playButton.setVisibility(clientReady && !scanning ? View.VISIBLE : View.GONE);
            scanButton.setVisibility(!clientReady && !scanning ? View.VISIBLE : View.GONE);
            boolean busy = PrivateGameLauncher.isRunning();
            playButton.setEnabled(!busy);
            playLabel.setText(R.string.parswow_play);
            playLabel.setTextSize(26);
            renderArch();
        }
        renderStage();
    }

    private void renderArch() {
        PrivateClient.Arch arch = ParsWowConfig.getClientArch(activity);
        archName.setText(arch == PrivateClient.Arch.X86 ? R.string.parswow_pg_arch_32
                : arch == PrivateClient.Arch.X64 ? R.string.parswow_pg_arch_64 : R.string.parswow_pg_arch_auto);
    }

    private void renderStage() {
        if (stageStatus == null) return;
        if (stageMessage.isEmpty() || !activity.hasStageFromThisRun()) {
            stageStatus.setText("");
            return;
        }
        stageStatus.setText(stageMessage);
        stageStatus.setTextColor(activity.getColor(stageError ? R.color.parswow_error : R.color.parswow_text));
    }
}
