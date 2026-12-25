package dev.entrynav2.miniaa;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Network;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mini-AA: a German, step-by-step guide that updates Android Auto in an EntryNav2 head unit.
 *
 * The screen guides the driver through connecting to the car (QR code and Wi-Fi), checking and installing the newest
 * EntryNav2-AA release (found on GitHub, or the archive built into the app), then restarting the head unit. The root
 * password is built in, and the sound over Wi-Fi screen turns the setting on or off.
 */
public final class MainActivity extends Activity {
    private static final String ARCHIVE_ASSET = "update.tar";
    private static final String VERSION_ASSET = "update-version.txt";
    private static final String PREFS = "mini_aa";
    private static final String DEFAULT_PASSWORD = "Entry0?Evo!1";
    private static final String STATE_STEP = "pending_step";
    private static final String STATE_PENDING_SSID = "pending_ssid";
    private static final String STATE_PENDING_WIFI_PASSWORD = "pending_wifi_password";
    private static final String STATE_PENDING_HOST = "pending_host";

    private static final int REQUEST_SCAN = 1001;
    private static final int REQUEST_ADD_WIFI = 1002;

    private static final int STEP_WELCOME = 0;
    private static final int STEP_SCAN = 1;
    private static final int STEP_PASSWORD = 2;
    private static final int STEP_UPDATE = 3;
    private static final int STEP_RESTART = 4;
    private static final int STEP_SOUND = 5;
    private static final int ACTION_UPDATE = 0;
    private static final int ACTION_SOUND = 1;
    private static final int REBOOT_AFTER_UPDATE = 1;
    private static final int REBOOT_AFTER_SOUND = 2;

    private Ui ui;
    private ScrollView scroll;
    private LinearLayout content;
    private SharedPreferences prefs;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private volatile byte[] bundledArchive;
    private volatile String bundledVersion;
    private volatile UpdateClient.Release latestRelease;
    private volatile boolean releaseCheckDone;
    private boolean releaseCheckStarted;

    private String host = "192.168.43.1";
    private int port = HeadUnit.DEFAULT_PORT;
    private String carSsid;
    private String password = DEFAULT_PASSWORD;
    private boolean savePassword = true;
    private boolean hasLink;
    private CarLink pendingLink;
    private boolean manualWifiFallback;
    private int currentStep = STEP_WELCOME;
    private int afterSetup = ACTION_UPDATE;
    private volatile int runId;
    private boolean busy;
    private String installedVersionNow;

    private TextView welcomeCardTitle;
    private TextView welcomeCardSub;
    private TextView scanStatusCard;
    private LinearLayout scanExtra;
    private EditText scanHostField;
    private EditText scanPortField;
    private Button scanButton;
    private EditText passwordInput;
    private TextView passwordError;
    private ImageView updateImage;
    private TextView updateTitle;
    private TextView updateText;
    private TextView updateStatus;
    private ProgressBar updateSpinner;
    private ProgressBar updateProgress;
    private LinearLayout updateStatusCard;
    private LinearLayout updateButtons;
    private TextView updateDetailsToggle;
    private TextView updateDetails;
    private Switch soundSwitch;
    private TextView soundStatus;
    private LinearLayout soundButtons;
    private Button soundSave;
    private HeadUnit.SoundState currentSound;
    private boolean soundReady;
    private boolean soundCanTurnOff;
    private TextView restartStatus;
    private LinearLayout restartButtons;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        ui = new Ui(this);
        host = prefs.getString("host", "192.168.43.1");
        if (host == null || host.trim().isEmpty()) {
            host = "192.168.43.1";
        }
        port = prefs.getInt("port", HeadUnit.DEFAULT_PORT);
        if (port < 1 || port > 65535) {
            port = HeadUnit.DEFAULT_PORT;
        }
        carSsid = prefs.getString("car_ssid", null);
        hasLink = prefs.getBoolean("has_link", carSsid != null);
        savePassword = prefs.getBoolean("save_password", true);
        if (savePassword) {
            final String saved = SavedPassword.load(prefs);
            if (saved != null && !saved.trim().isEmpty()) {
                password = saved;
            }
        }
        int initialStep = STEP_WELCOME;
        if (savedInstanceState != null) {
            pendingLink = CarLink.of(
                    savedInstanceState.getString(STATE_PENDING_SSID),
                    savedInstanceState.getString(STATE_PENDING_WIFI_PASSWORD),
                    savedInstanceState.getString(STATE_PENDING_HOST));
            final int restored = savedInstanceState.getInt(STATE_STEP, STEP_WELCOME);
            if (restored == STEP_SCAN || restored == STEP_PASSWORD) {
                initialStep = restored;
            }
        }
        buildRoot();
        showStep(initialStep);
        loadBundledUpdate();
        refreshLatestRelease();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_STEP, currentStep);
        if (pendingLink != null) {
            outState.putString(STATE_PENDING_SSID, pendingLink.ssid);
            outState.putString(STATE_PENDING_WIFI_PASSWORD, pendingLink.password);
            outState.putString(STATE_PENDING_HOST, pendingLink.host);
        }
    }

    @Override
    protected void onDestroy() {
        runId++;
        io.shutdownNow();
        net.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if ((currentStep == STEP_UPDATE || currentStep == STEP_RESTART || currentStep == STEP_SOUND) && busy) {
            return;
        }
        if (currentStep == STEP_WELCOME) {
            super.onBackPressed();
            return;
        }
        runId++;
        busy = false;
        afterSetup = ACTION_UPDATE;
        pendingLink = null;
        manualWifiFallback = false;
        showStep(STEP_WELCOME);
    }

    private void buildRoot() {
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        final LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(8));
        final ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher);
        logo.setContentDescription(null);
        bar.addView(logo, new LinearLayout.LayoutParams(ui.dp(34), ui.dp(34)));
        final TextView name = ui.text("Mini-AA", 20, Ui.TEXT, true);
        final LinearLayout.LayoutParams nameParams =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameParams.leftMargin = ui.dp(10);
        bar.addView(name, nameParams);
        root.addView(bar);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(ui.dp(20), ui.dp(6), ui.dp(20), ui.dp(36));
        scroll.addView(
                content,
                new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final LinearLayout.LayoutParams scrollParams =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(scroll, scrollParams);
        setContentView(root);
    }

    private void clearScreenRefs() {
        welcomeCardTitle = null;
        welcomeCardSub = null;
        scanStatusCard = null;
        scanExtra = null;
        scanHostField = null;
        scanPortField = null;
        scanButton = null;
        passwordInput = null;
        passwordError = null;
        updateImage = null;
        updateTitle = null;
        updateText = null;
        updateStatus = null;
        updateSpinner = null;
        updateProgress = null;
        updateStatusCard = null;
        updateButtons = null;
        updateDetailsToggle = null;
        updateDetails = null;
        soundSwitch = null;
        soundStatus = null;
        soundButtons = null;
        soundSave = null;
        currentSound = null;
        soundReady = false;
        soundCanTurnOff = false;
        restartStatus = null;
        restartButtons = null;
    }

    private void showStep(int step) {
        currentStep = step;
        clearScreenRefs();
        content.removeAllViews();
        switch (step) {
            case STEP_SCAN:
                buildScan();
                break;
            case STEP_PASSWORD:
                buildPassword();
                break;
            case STEP_UPDATE:
                buildUpdate();
                break;
            case STEP_RESTART:
                buildRestart();
                break;
            case STEP_SOUND:
                buildSound();
                break;
            default:
                buildWelcome();
                break;
        }
        scroll.post(() -> scroll.scrollTo(0, 0));
    }

    // ---- shared building blocks ------------------------------------------------------------------------------------

    private void addBack() {
        final TextView back = ui.text("‹ Zurück", 15, Ui.ACCENT, false);
        back.setPadding(ui.dp(2), ui.dp(6), ui.dp(12), ui.dp(6));
        back.setClickable(true);
        back.setFocusable(true);
        back.setOnClickListener(v -> {
            if ((currentStep == STEP_UPDATE || currentStep == STEP_SOUND) && busy) {
                return;
            }
            runId++;
            busy = false;
            afterSetup = ACTION_UPDATE;
            pendingLink = null;
            manualWifiFallback = false;
            showStep(STEP_WELCOME);
        });
        content.addView(
                back,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private int progressTotal() {
        return 3;
    }

    private void addProgress(int position, int total) {
        final TextView label = ui.text("Schritt " + position + " von " + total, 14, Ui.ACCENT, true);
        ui.add(content, label, 4);
        final LinearLayout bars = new LinearLayout(this);
        bars.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 1; i <= total; i++) {
            final View bar = new View(this);
            bar.setBackground(ui.fill(i <= position ? Ui.ACCENT : Color.rgb(216, 224, 236), 3));
            final LinearLayout.LayoutParams barParams =
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i > 1) {
                barParams.leftMargin = ui.dp(5);
            }
            bars.addView(bar, barParams);
        }
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(5));
        params.topMargin = ui.dp(8);
        params.bottomMargin = ui.dp(6);
        content.addView(bars, params);
    }

    private ImageView addIllustration(int res) {
        final ImageView image = new ImageView(this);
        image.setImageResource(res);
        image.setContentDescription(null);
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ui.dp(150), ui.dp(150));
        params.gravity = Gravity.CENTER_HORIZONTAL;
        params.topMargin = ui.dp(6);
        content.addView(image, params);
        return image;
    }

    private TextView addTitle(String value) {
        final TextView title = ui.text(value, 27, Ui.TEXT, true);
        ui.add(content, title, 10);
        return title;
    }

    private TextView addBody(String value) {
        final TextView body = ui.text(value, 17, Ui.MUTED, false);
        body.setLineSpacing(0f, 1.18f);
        ui.add(content, body, 8);
        return body;
    }

    private TextView messageCard(String value, int textColor, int fill, int stroke) {
        final TextView view = ui.text(value, 15, textColor, false);
        view.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        view.setBackground(ui.rounded(fill, stroke, 14));
        return view;
    }

    private View stepRow(int number, String value) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        final TextView badge = ui.text(String.valueOf(number), 15, Color.WHITE, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(ui.circle(Ui.ACCENT));
        row.addView(badge, new LinearLayout.LayoutParams(ui.dp(28), ui.dp(28)));
        final TextView text = ui.text(value, 16, Ui.TEXT, false);
        text.setLineSpacing(0f, 1.15f);
        final LinearLayout.LayoutParams textParams =
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textParams.leftMargin = ui.dp(12);
        row.addView(text, textParams);
        return row;
    }

    private void addStepsCard(String... rows) {
        final LinearLayout card = ui.card();
        for (int i = 0; i < rows.length; i++) {
            final LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                params.topMargin = ui.dp(14);
            }
            card.addView(stepRow(i + 1, rows[i]), params);
        }
        ui.add(content, card, 18);
    }

    private EditText addField(LinearLayout parent, int inputType, String hint) {
        final EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setInputType(inputType);
        field.setTypeface(Typeface.DEFAULT);
        field.setTextSize(17);
        field.setTextColor(Ui.TEXT);
        field.setHintTextColor(Ui.HINT);
        field.setHint(hint);
        field.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        field.setBackground(ui.rounded(Ui.CARD, Ui.BORDER, 14));
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = ui.dp(8);
        parent.addView(field, params);
        return field;
    }

    private boolean passwordEmpty() {
        return password == null || password.trim().isEmpty();
    }

    // ---- welcome ---------------------------------------------------------------------------------------------------

    private void buildWelcome() {
        addIllustration(R.drawable.ill_car);
        addTitle("Android Auto in deinem MINI");
        addBody("Mini-AA aktualisiert Android Auto in deinem Auto und schaltet den Ton über WLAN. Du wirst Schritt "
                + "für Schritt geführt.");
        final String just = installedVersionNow;
        installedVersionNow = null;
        if (just != null) {
            final TextView done = messageCard(
                    "Update auf Version " + just + " ist fertig.", Ui.OK, Ui.SOFT_GREEN, Color.rgb(190, 226, 201));
            ui.add(content, done, 16);
        }
        addStepsCard("Auto verbinden", "Version prüfen und Update laden", "Auto neu starten");

        welcomeCardTitle = ui.text("", 16, Ui.TEXT, true);
        welcomeCardSub = ui.text("", 14, Ui.MUTED, false);
        final LinearLayout versionCard = ui.card();
        versionCard.addView(welcomeCardTitle);
        final LinearLayout.LayoutParams subParams =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subParams.topMargin = ui.dp(4);
        versionCard.addView(welcomeCardSub, subParams);
        ui.add(content, versionCard, 12);
        renderWelcomeVersion();

        final TextView hint = messageCard(
                "Auto abstellen und die Zündung an lassen. Beende Android Auto im Auto, bevor du startest.",
                Ui.MUTED,
                Ui.SOFT_GRAY,
                Ui.BORDER);
        hint.setTextSize(14);
        ui.add(content, hint, 12);

        final Button go = ui.primary(welcomeButtonLabel());
        go.setOnClickListener(v -> onWelcomeGo());
        ui.add(content, go, 22);
        final Button sound = ui.secondary("Ton über WLAN einstellen");
        sound.setOnClickListener(v -> onSoundGo());
        ui.add(content, sound, 10);
        if (hasLink) {
            final TextView change = ui.link("Anderes Auto verbinden");
            change.setOnClickListener(v -> {
                if (busy) {
                    return;
                }
                afterSetup = ACTION_UPDATE;
                clearCarLink();
                showStep(STEP_SCAN);
            });
            ui.addCentered(content, change, 8);
        }
    }

    private String welcomeButtonLabel() {
        if (!hasLink) {
            return "Los geht's";
        }
        return passwordEmpty() ? "Weiter" : "Update prüfen";
    }

    private void onWelcomeGo() {
        afterSetup = ACTION_UPDATE;
        if (!hasLink) {
            showStep(STEP_SCAN);
            return;
        }
        if (passwordEmpty()) {
            showStep(STEP_PASSWORD);
            return;
        }
        startAfterSetup();
    }

    private void onSoundGo() {
        if (busy) {
            return;
        }
        afterSetup = ACTION_SOUND;
        if (!hasLink) {
            showStep(STEP_SCAN);
            return;
        }
        if (passwordEmpty()) {
            showStep(STEP_PASSWORD);
            return;
        }
        startAfterSetup();
    }

    private void renderWelcomeVersion() {
        if (welcomeCardTitle == null || welcomeCardSub == null) {
            return;
        }
        final UpdateClient.Release release = latestRelease;
        final String built = bundledVersion;
        if (release != null) {
            if (built != null
                    && ReleaseVersion.isValid(built)
                    && ReleaseVersion.compare(release.version, built) <= 0) {
                welcomeCardTitle.setText("Version " + built);
                welcomeCardSub.setText("Mini-AA ist auf dem neuesten Stand.");
            } else {
                welcomeCardTitle.setText("Neue Version " + release.version + " verfügbar");
                welcomeCardSub.setText("Mini-AA lädt sie beim Update aus dem Internet.");
            }
        } else if (!releaseCheckDone) {
            welcomeCardTitle.setText("Version wird gesucht …");
            welcomeCardSub.setText("Mini-AA prüft, ob es ein Update gibt.");
        } else if (built != null) {
            welcomeCardTitle.setText("Version " + built + " ist eingebaut");
            welcomeCardSub.setText("Mit Internet sucht Mini-AA nach neueren Versionen.");
        } else {
            welcomeCardTitle.setText("Keine Update-Datei gefunden");
            welcomeCardSub.setText("Installiere Mini-AA neu.");
        }
    }

    // ---- step 1: connect the car -----------------------------------------------------------------------------------

    private void buildScan() {
        addBack();
        addProgress(1, progressTotal());
        addIllustration(R.drawable.ill_qr);
        addTitle("Auto verbinden");
        addBody("Scanne den QR-Code im Auto. Mini-AA richtet die Verbindung ein.");
        addStepsCard(
                "Im Auto: Media → Android Auto → Mini-AA öffnen.",
                "Tippe hier auf „Code scannen“.",
                "Halte das Handy auf den QR-Code und tippe im Fenster auf „Speichern“.");

        scanStatusCard = messageCard("", Ui.MUTED, Ui.SOFT_GRAY, Ui.BORDER);
        scanStatusCard.setVisibility(View.GONE);
        ui.add(content, scanStatusCard, 14);

        final boolean dialog =
                pendingLink != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !manualWifiFallback;
        final String label = pendingLink == null ? "Code scannen" : dialog ? "WLAN speichern" : "Weiter";
        scanButton = ui.primary(label);
        scanButton.setOnClickListener(v -> {
            if (busy) {
                return;
            }
            if (pendingLink == null) {
                onScanClicked();
                return;
            }
            if (dialog) {
                useScannedLink(pendingLink);
            } else {
                final CarLink link = pendingLink;
                pendingLink = null;
                manualWifiFallback = false;
                applyCarLink(link);
                advanceAfterLink();
            }
        });
        ui.add(content, scanButton, 20);
        scanExtra = ui.column();
        ui.add(content, scanExtra, 0);

        if (pendingLink != null) {
            if (dialog) {
                showScanMessage("Der Code wurde gelesen. Tippe auf „WLAN speichern“, um fortzufahren.", Ui.MUTED, false);
            } else {
                showScanMessage(
                        "Verbinde dein Handy im WLAN mit „" + pendingLink.ssid
                                + "“ und tippe dann auf „Weiter“.",
                        Ui.MUTED,
                        false);
                addWifiOpenButton();
            }
        }
        addManualSection();
    }

    private void addManualSection() {
        final LinearLayout manual = ui.column();
        manual.setVisibility(View.GONE);
        scanHostField = addField(
                manual, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, "Adresse (z. B. 192.168.43.1)");
        scanHostField.setText(host);
        scanPortField = addField(manual, InputType.TYPE_CLASS_NUMBER, "Port");
        scanPortField.setText(String.valueOf(port));
        final Button connect = ui.secondary("Mit dieser Adresse verbinden");
        connect.setOnClickListener(v -> connectManual());
        ui.add(manual, connect, 12);

        final TextView toggle = ui.link("Adresse von Hand eingeben");
        toggle.setOnClickListener(v -> {
            final boolean show = manual.getVisibility() != View.VISIBLE;
            manual.setVisibility(show ? View.VISIBLE : View.GONE);
            toggle.setText(show ? "Adresse ausblenden" : "Adresse von Hand eingeben");
        });
        ui.addCentered(content, toggle, 12);
        ui.add(content, manual, 4);
    }

    private void connectManual() {
        if (busy || scanHostField == null || scanPortField == null) {
            return;
        }
        final String newHost = scanHostField.getText().toString().trim();
        if (newHost.isEmpty()) {
            showScanMessage("Tippe die Adresse des Autos ein.", Ui.ERROR, true);
            return;
        }
        int newPort;
        try {
            newPort = Integer.parseInt(scanPortField.getText().toString().trim());
        } catch (NumberFormatException e) {
            newPort = -1;
        }
        if (newPort < 1 || newPort > 65535) {
            showScanMessage("Der Port muss zwischen 1 und 65535 liegen. Meist ist es 22.", Ui.ERROR, true);
            return;
        }
        host = newHost;
        port = newPort;
        hasLink = true;
        carSsid = null;
        pendingLink = null;
        manualWifiFallback = false;
        prefs.edit()
                .putString("host", host)
                .putInt("port", port)
                .putBoolean("has_link", true)
                .remove("car_ssid")
                .apply();
        if (passwordEmpty()) {
            showStep(STEP_PASSWORD);
        } else {
            startAfterSetup();
        }
    }

    private void onScanClicked() {
        if (busy) {
            return;
        }
        pendingLink = null;
        manualWifiFallback = false;
        startActivityForResult(new Intent(this, QrScanActivity.class), REQUEST_SCAN);
    }

    private void useScannedLink(CarLink link) {
        pendingLink = link;
        manualWifiFallback = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            showScanMessage("Speichere das WLAN „" + link.ssid + "“ im nächsten Fenster.", Ui.MUTED, false);
            try {
                startActivityForResult(WifiJoin.addNetworkIntent(link), REQUEST_ADD_WIFI);
                return;
            } catch (ActivityNotFoundException e) {
                manualWifiFallback = true;
            }
        }
        showStep(STEP_SCAN);
        openWifiSettings();
    }

    private void showScanMessage(String text, int color, boolean error) {
        if (scanStatusCard == null) {
            return;
        }
        scanStatusCard.setText(text);
        scanStatusCard.setTextColor(color);
        scanStatusCard.setBackground(ui.rounded(
                error ? Ui.SOFT_RED : Ui.SOFT_GRAY, error ? Color.rgb(233, 185, 185) : Ui.BORDER, 14));
        scanStatusCard.setVisibility(View.VISIBLE);
    }

    private void addWifiOpenButton() {
        if (scanExtra == null) {
            return;
        }
        final Button wifi = ui.secondary("WLAN öffnen");
        wifi.setOnClickListener(v -> openWifiSettings());
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = ui.dp(10);
        scanExtra.addView(wifi, params);
    }

    private void applyCarLink(CarLink link) {
        host = link.host;
        port = HeadUnit.DEFAULT_PORT;
        carSsid = link.ssid;
        hasLink = true;
        prefs.edit()
                .putString("host", host)
                .putInt("port", port)
                .putString("car_ssid", link.ssid)
                .putBoolean("has_link", true)
                .apply();
    }

    private void clearCarLink() {
        hasLink = false;
        carSsid = null;
        pendingLink = null;
        manualWifiFallback = false;
        prefs.edit().remove("car_ssid").putBoolean("has_link", false).apply();
    }

    private void advanceAfterLink() {
        if (passwordEmpty()) {
            showStep(STEP_PASSWORD);
        } else {
            startAfterSetup();
        }
    }

    private void startAfterSetup() {
        if (afterSetup == ACTION_SOUND) {
            showStep(STEP_SOUND);
            startSoundFlow();
        } else {
            showStep(STEP_UPDATE);
            startUpdateFlow();
        }
    }

    // ---- step 2: car password --------------------------------------------------------------------------------------

    private void buildPassword() {
        addBack();
        addProgress(1, progressTotal());
        addIllustration(R.drawable.ill_key);
        addTitle("Dein Auto-Passwort");
        addBody("Mini-AA braucht das Passwort für dein Auto, um das Update zu installieren und den Ton über WLAN "
                + "einzustellen.");
        if (carSsid != null) {
            final TextView saved = messageCard(
                    "WLAN „" + carSsid + "“ ist gespeichert.", Ui.OK, Ui.SOFT_GREEN, Color.rgb(190, 226, 201));
            ui.add(content, saved, 12);
        }
        passwordInput = addField(
                content, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, "Auto-Passwort");
        passwordInput.setTextSize(18);
        passwordInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        passwordInput.setSaveEnabled(false);
        passwordInput.setText(password);
        passwordInput.setSelection(passwordInput.getText().length());
        passwordInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                password = s == null ? "" : s.toString();
            }
        });

        final CheckBox box = new CheckBox(this);
        box.setText("Auf diesem Handy speichern");
        box.setTextSize(16);
        box.setTextColor(Ui.TEXT);
        box.setChecked(savePassword);
        box.setPadding(ui.dp(6), ui.dp(8), ui.dp(6), ui.dp(8));
        box.setOnCheckedChangeListener((buttonView, isChecked) -> {
            savePassword = isChecked;
            prefs.edit().putBoolean("save_password", isChecked).apply();
            if (!isChecked) {
                SavedPassword.clear(prefs);
            }
        });
        ui.add(content, box, 10);
        final TextView saveHint = ui.text(
                "Verschlüsselt gespeichert. Du musst das Passwort dann nicht noch einmal eingeben.", 13, Ui.MUTED, false);
        ui.add(content, saveHint, 2);

        final TextView info = messageCard(
                "Mini-AA hat das übliche Auto-Passwort schon eingetragen. Wenn dein Auto ein anderes Passwort hat, "
                        + "ändere es hier.",
                Ui.MUTED,
                Ui.SOFT_GRAY,
                Ui.BORDER);
        info.setTextSize(14);
        ui.add(content, info, 14);

        passwordError = ui.text("", 15, Ui.ERROR, true);
        passwordError.setVisibility(View.GONE);
        ui.add(content, passwordError, 10);

        final Button next = ui.primary("Weiter");
        next.setOnClickListener(v -> onPasswordNext());
        ui.add(content, next, 20);
    }

    private void onPasswordNext() {
        final String value = passwordInput == null ? password : passwordInput.getText().toString();
        if (value.trim().isEmpty()) {
            passwordError.setText("Bitte gib das Auto-Passwort ein.");
            passwordError.setVisibility(View.VISIBLE);
            return;
        }
        password = value;
        prefs.edit().putBoolean("save_password", savePassword).apply();
        startAfterSetup();
    }

    // ---- step 3: check, download and install ------------------------------------------------------------------------

    private void buildUpdate() {
        addProgress(2, progressTotal());
        updateImage = addIllustration(R.drawable.ill_download);
        updateTitle = addTitle("Update prüfen");
        updateText = addBody("Mini-AA schaut nach, welche Version im Auto ist.");

        updateStatusCard = ui.card();
        final LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        updateSpinner = new ProgressBar(this);
        statusRow.addView(updateSpinner, new LinearLayout.LayoutParams(ui.dp(30), ui.dp(30)));
        updateStatus = ui.text("Bitte warte einen Moment …", 16, Ui.TEXT, false);
        final LinearLayout.LayoutParams statusParams =
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        statusParams.leftMargin = ui.dp(12);
        statusRow.addView(updateStatus, statusParams);
        updateStatusCard.addView(statusRow);
        updateProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        updateProgress.setMax(100);
        updateProgress.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        updateProgress.setVisibility(View.GONE);
        final LinearLayout.LayoutParams barParams =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barParams.topMargin = ui.dp(10);
        updateStatusCard.addView(updateProgress, barParams);
        ui.add(content, updateStatusCard, 16);

        updateButtons = ui.column();
        ui.add(content, updateButtons, 6);

        updateDetails = ui.text("", 12, Ui.MUTED, false);
        updateDetails.setTypeface(Typeface.MONOSPACE);
        updateDetails.setTextIsSelectable(true);
        updateDetails.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        updateDetails.setBackground(ui.rounded(Ui.SOFT_GRAY, Ui.BORDER, 12));
        updateDetails.setVisibility(View.GONE);

        updateDetailsToggle = ui.link("Technische Details anzeigen");
        updateDetailsToggle.setVisibility(View.GONE);
        updateDetailsToggle.setOnClickListener(v -> {
            final boolean show = updateDetails.getVisibility() != View.VISIBLE;
            updateDetails.setVisibility(show ? View.VISIBLE : View.GONE);
            updateDetailsToggle.setText(show ? "Technische Details ausblenden" : "Technische Details anzeigen");
        });
        ui.addCentered(content, updateDetailsToggle, 8);
        ui.add(content, updateDetails, 6);
    }

    private void setUpdateState(
            int imageRes, String title, String text, String status, boolean spinnerOn, int percent, int statusColor) {
        if (updateImage == null) {
            return;
        }
        updateImage.setImageResource(imageRes);
        updateTitle.setText(title);
        updateTitle.setTextColor(Ui.TEXT);
        updateText.setText(text);
        updateText.setTextColor(Ui.MUTED);
        updateStatusCard.setVisibility(View.VISIBLE);
        updateStatus.setText(status);
        updateStatus.setTextColor(statusColor);
        updateSpinner.setVisibility(spinnerOn ? View.VISIBLE : View.INVISIBLE);
        if (percent >= 0) {
            updateProgress.setVisibility(View.VISIBLE);
            updateProgress.setIndeterminate(false);
            updateProgress.setProgress(Math.max(0, Math.min(100, percent)));
        } else {
            updateProgress.setVisibility(View.GONE);
        }
        updateButtons.removeAllViews();
        updateDetailsToggle.setVisibility(View.GONE);
        updateDetails.setVisibility(View.GONE);
        updateDetailsToggle.setText("Technische Details anzeigen");
    }

    private void showDownloadPercent(int percent) {
        if (updateStatus == null) {
            return;
        }
        updateStatus.setText("Update wird geladen … " + percent + " %");
        updateProgress.setVisibility(View.VISIBLE);
        updateProgress.setIndeterminate(false);
        updateProgress.setProgress(percent);
    }

    private void setUpdateResult(int imageRes, String title, String text) {
        if (updateImage == null) {
            return;
        }
        updateImage.setImageResource(imageRes);
        updateTitle.setText(title);
        updateTitle.setTextColor(Ui.TEXT);
        updateText.setText(text);
        updateText.setTextColor(Ui.MUTED);
        updateStatusCard.setVisibility(View.GONE);
        updateButtons.removeAllViews();
        updateDetailsToggle.setVisibility(View.GONE);
        updateDetails.setVisibility(View.GONE);
        updateDetailsToggle.setText("Technische Details anzeigen");
    }

    private void addUpdateButton(String label, boolean primary, Runnable action) {
        if (updateButtons == null) {
            return;
        }
        final Button button = primary ? ui.primary(label) : ui.secondary(label);
        button.setOnClickListener(v -> action.run());
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = ui.dp(10);
        updateButtons.addView(button, params);
    }

    private void applyUpdateDetails(String raw, String warning) {
        if (updateDetails == null || updateDetailsToggle == null) {
            return;
        }
        final StringBuilder details = new StringBuilder();
        if (raw != null && !raw.trim().isEmpty()) {
            details.append(raw.trim());
        }
        if (warning != null && !warning.trim().isEmpty()) {
            if (details.length() > 0) {
                details.append("\n");
            }
            details.append(warning.trim());
        }
        if (details.length() == 0) {
            updateDetailsToggle.setVisibility(View.GONE);
            updateDetails.setVisibility(View.GONE);
            return;
        }
        updateDetails.setText(details.toString());
        updateDetails.setVisibility(View.GONE);
        updateDetailsToggle.setText("Technische Details anzeigen");
        updateDetailsToggle.setVisibility(View.VISIBLE);
    }

    private void showUpdateUpToDate(String installed) {
        busy = false;
        setUpdateResult(
                R.drawable.ill_check,
                "Alles ist aktuell",
                "Dein Auto hat Version " + installed + ". Du musst nichts tun.");
        addUpdateButton("Fertig", true, () -> showStep(STEP_WELCOME));
    }

    private void showUpdateError(Err kind, String ssid, String warning, String raw) {
        busy = false;
        if (updateImage == null) {
            return;
        }
        switch (kind) {
            case WIFI:
                setUpdateResult(
                        R.drawable.ill_warning,
                        "WLAN fehlt",
                        "Dein Handy ist nicht mit dem WLAN vom Auto verbunden. Öffne die WLAN-Einstellungen, verbinde "
                                + "dich mit „" + (ssid == null ? "dem Auto" : ssid)
                                + "“ und tippe dann auf „Nochmal versuchen“.");
                addUpdateButton("Nochmal versuchen", true, this::startUpdateFlow);
                addUpdateButton("WLAN öffnen", false, this::openWifiSettings);
                break;
            case PASSWORD:
                setUpdateResult(
                        R.drawable.ill_warning,
                        "Passwort stimmt nicht",
                        "Das Auto-Passwort ist nicht richtig. Tippe auf „Passwort ändern“ und gib es noch einmal ein.");
                addUpdateButton("Passwort ändern", true, () -> showStep(STEP_PASSWORD));
                break;
            case CONNECT:
                setUpdateResult(
                        R.drawable.ill_warning,
                        "Keine Verbindung zum Auto",
                        "Mini-AA erreicht dein Auto nicht. Prüfe, ob das Auto an ist und ob dein Handy im WLAN vom "
                                + "Auto ist.");
                addUpdateButton("Nochmal versuchen", true, this::startUpdateFlow);
                if (carSsid != null) {
                    addUpdateButton("WLAN öffnen", false, this::openWifiSettings);
                }
                break;
            case ANDROID_RUNNING:
                setUpdateResult(
                        R.drawable.ill_warning,
                        "Android Auto läuft noch",
                        "Beende Android Auto zuerst im Auto: Media → Android Auto → Android Auto beenden. Tippe dann "
                                + "auf „Nochmal versuchen“.");
                addUpdateButton("Nochmal versuchen", true, this::startUpdateFlow);
                break;
            case RESTART_NEEDED:
                setUpdateResult(
                        R.drawable.ill_warning,
                        "Auto neu starten",
                        "Starte das Auto einmal neu: Halte den Ein-/Aus-Knopf am Radio etwa 30 Sekunden gedrückt, bis "
                                + "der Bildschirm schwarz wird. Tippe danach auf „Nochmal versuchen“.");
                addUpdateButton("Nochmal versuchen", true, this::startUpdateFlow);
                break;
            case DOWNLOAD:
                setUpdateResult(
                        R.drawable.ill_warning,
                        "Update nicht geladen",
                        "Mini-AA konnte das Update nicht aus dem Internet laden. Prüfe, ob mobile Daten an sind, und "
                                + "tippe auf „Nochmal versuchen“.");
                addUpdateButton("Nochmal versuchen", true, this::startUpdateFlow);
                break;
            case STORAGE:
                setUpdateResult(
                        R.drawable.ill_warning,
                        "Nicht genug Speicher",
                        "Im Auto ist nicht genug Speicher frei. Frag die Person, die Android Auto installiert hat.");
                addUpdateButton("Fertig", true, () -> showStep(STEP_WELCOME));
                break;
            default:
                setUpdateResult(
                        R.drawable.ill_warning,
                        "Update nicht geklappt",
                        "Etwas hat nicht funktioniert. Tippe auf „Nochmal versuchen“. Wenn es weiter nicht geht, "
                                + "tippe auf „Technische Details“.");
                addUpdateButton("Nochmal versuchen", true, this::startUpdateFlow);
                addUpdateButton("Fertig", false, () -> showStep(STEP_WELCOME));
                break;
        }
        applyUpdateDetails(raw, warning);
    }

    private void startUpdateFlow() {
        if (busy) {
            return;
        }
        if (host == null || host.trim().isEmpty()) {
            showStep(STEP_SCAN);
            return;
        }
        busy = true;
        installedVersionNow = null;
        final int run = ++runId;
        final String useHost = host.trim();
        final int usePort = port;
        final String usePassword = password;
        final boolean save = savePassword;
        final String requiredSsid = carSsid;
        final byte[] builtIn = bundledArchive;
        final String builtInVersion = bundledVersion;
        final Context app = getApplicationContext();
        final String[] warning = {null};
        setUpdateState(
                R.drawable.ill_download,
                "Verbinde mit dem Auto",
                "Mini-AA stellt die Verbindung zum Auto her.",
                "Verbindung wird hergestellt …",
                true,
                -1,
                Ui.MUTED);
        io.execute(() -> {
            try {
                final Network network = CarNetwork.awaitOnLink(app, useHost, requiredSsid != null ? 15000 : 0);
                if (isStale(run)) {
                    return;
                }
                if (network == null && requiredSsid != null) {
                    post(run, () -> showUpdateError(Err.WIFI, requiredSsid, warning[0], null));
                    return;
                }
                post(run, () -> setUpdateState(
                        R.drawable.ill_download,
                        "Version wird geprüft",
                        "Mini-AA schaut nach, welche Version im Auto ist.",
                        "Bitte warte einen Moment …",
                        true,
                        -1,
                        Ui.MUTED));

                UpdateClient.Release release = null;
                try {
                    release = new UpdateClient().latest();
                } catch (Exception ignored) {
                    // No internet or no release yet: the archive built into the app is used.
                }
                final UpdateClient.Release found = release;
                post(run, () -> {
                    latestRelease = found;
                    releaseCheckDone = true;
                    renderWelcomeVersion();
                });

                String targetVersion = builtInVersion;
                if (found != null
                        && (builtInVersion == null
                                || !ReleaseVersion.isValid(builtInVersion)
                                || ReleaseVersion.compare(found.version, builtInVersion) > 0)) {
                    targetVersion = found.version;
                }
                if (targetVersion == null) {
                    post(run, () -> showUpdateError(Err.DOWNLOAD, requiredSsid, warning[0], "No update archive"));
                    return;
                }

                final HeadUnit.Result status =
                        new HeadUnit(CarNetwork.binder(network)).status(useHost, usePort, usePassword);
                if (isStale(run)) {
                    return;
                }
                if (status.exitCode != 0) {
                    post(run, () -> showUpdateError(Err.fromOutput(status.output), requiredSsid, warning[0], status.output));
                    return;
                }
                if (status.output.contains("was not installed by")) {
                    post(run, () -> showUpdateError(Err.OTHER, requiredSsid, warning[0], status.output));
                    return;
                }
                warning[0] = rememberPassword(save, usePassword);
                final String installed = HeadUnit.installedVersion(status.output);
                if (installed != null
                        && ReleaseVersion.isValid(installed)
                        && ReleaseVersion.isValid(targetVersion)
                        && ReleaseVersion.compare(installed, targetVersion) >= 0) {
                    post(run, () -> {
                        busy = false;
                        showUpdateUpToDate(installed);
                    });
                    return;
                }

                byte[] archive = null;
                String archiveVersion = null;
                if (found != null && targetVersion.equals(found.version)) {
                    final String version = found.version;
                    post(run, () -> setUpdateState(
                            R.drawable.ill_download,
                            "Update wird geladen",
                            "Mini-AA lädt Version " + version
                                    + " aus dem Internet. Das kann mit mobilen Daten etwas dauern.",
                            "0 %",
                            false,
                            0,
                            Ui.MUTED));
                    try {
                        final int[] last = {-1};
                        archive = new UpdateClient().download(found, percent -> {
                            if (percent == 100 || last[0] < 0 || percent - last[0] >= 5) {
                                last[0] = percent;
                                post(run, () -> showDownloadPercent(percent));
                            }
                        });
                        archiveVersion = version;
                    } catch (Exception e) {
                        final String detail = e.getMessage() == null ? e.toString() : e.getMessage();
                        post(run, () -> showUpdateError(Err.DOWNLOAD, requiredSsid, warning[0], detail));
                        return;
                    }
                } else {
                    if (builtIn == null || builtInVersion == null) {
                        post(run, () -> showUpdateError(Err.DOWNLOAD, requiredSsid, warning[0], "No update archive"));
                        return;
                    }
                    archive = builtIn;
                    archiveVersion = builtInVersion;
                }
                if (isStale(run)) {
                    return;
                }
                final byte[] bytes = archive;
                final String installVersion = archiveVersion;
                post(run, () -> setUpdateState(
                        R.drawable.ill_download,
                        "Update wird installiert",
                        "Mini-AA spielt Version " + installVersion
                                + " ins Auto. Schalte das Auto dabei nicht aus.",
                        "Bitte warte, das dauert etwa eine Minute …",
                        true,
                        -1,
                        Ui.MUTED));
                final HeadUnit.Result result =
                        new HeadUnit(CarNetwork.binder(network)).install(useHost, usePort, usePassword, bytes);
                if (isStale(run)) {
                    return;
                }
                if (result.exitCode == 0) {
                    post(run, () -> {
                        busy = false;
                        installedVersionNow = installVersion;
                        showStep(STEP_RESTART);
                    });
                } else {
                    post(run, () -> showUpdateError(
                            Err.fromOutput(result.output), requiredSsid, warning[0], result.output));
                }
            } catch (Exception e) {
                if (isStale(run)) {
                    return;
                }
                final Err kind = Err.fromException(e);
                final String detail = e.getMessage() == null ? e.toString() : e.getMessage();
                post(run, () -> showUpdateError(kind, requiredSsid, warning[0], detail));
            }
        });
    }

    private boolean isStale(int run) {
        return run != runId;
    }

    private void post(int run, Runnable task) {
        handler.post(() -> {
            if (run != runId || isFinishing() || isDestroyed()) {
                return;
            }
            task.run();
        });
    }

    private String rememberPassword(boolean save, String value) {
        try {
            if (save && value != null && !value.isEmpty()) {
                return SavedPassword.save(prefs, value)
                        ? null
                        : "Das Passwort konnte nicht gespeichert werden.";
            }
            if (!save) {
                SavedPassword.clear(prefs);
            }
            return null;
        } catch (RuntimeException e) {
            return "Das Passwort konnte nicht gespeichert werden.";
        }
    }

    // ---- optional: sound over Wi-Fi ---------------------------------------------------------------------------------

    private void buildSound() {
        addBack();
        addIllustration(R.drawable.ill_car);
        addTitle("Ton über WLAN");
        addBody("Hier schaltest du um, ob Musik und Ansagen über Android Auto oder über Bluetooth laufen.");

        soundSwitch = new Switch(this);
        soundSwitch.setText("Sound über WLAN");
        soundSwitch.setTextSize(17);
        soundSwitch.setTextColor(Ui.TEXT);
        soundSwitch.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        soundSwitch.setBackground(ui.rounded(Ui.CARD, Ui.BORDER, 14));
        soundSwitch.setEnabled(false);
        soundSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> updateSoundControls());
        ui.add(content, soundSwitch, 16);

        final TextView explanation = ui.text(
                "An: Musik und Ansagen laufen über Android Auto. Aus: sie laufen über Bluetooth.", 14, Ui.MUTED, false);
        ui.add(content, explanation, 8);

        soundStatus = messageCard("Bitte warte einen Moment …", Ui.MUTED, Ui.SOFT_GRAY, Ui.BORDER);
        ui.add(content, soundStatus, 14);

        soundButtons = ui.column();
        ui.add(content, soundButtons, 6);

        final TextView note = messageCard(
                "Nach dem Speichern das Auto einmal neu starten, damit die Änderung wirkt. Halte dazu den Ein-/Aus-Knopf "
                        + "am Radio etwa 30 Sekunden gedrückt, bis der Bildschirm schwarz wird.",
                Ui.MUTED,
                Ui.SOFT_GRAY,
                Ui.BORDER);
        note.setTextSize(14);
        ui.add(content, note, 18);
    }

    private void startSoundFlow() {
        if (busy) {
            return;
        }
        if (host == null || host.trim().isEmpty()) {
            showStep(STEP_SCAN);
            return;
        }
        busy = true;
        soundReady = false;
        currentSound = null;
        clearSoundButtons();
        setSoundStatus("Verbindung wird hergestellt …", Ui.MUTED);
        updateSoundControls();
        final int run = ++runId;
        final String useHost = host.trim();
        final int usePort = port;
        final String usePassword = password;
        final boolean save = savePassword;
        final String requiredSsid = carSsid;
        final Context app = getApplicationContext();
        io.execute(() -> {
            try {
                final Network network = CarNetwork.awaitOnLink(app, useHost, requiredSsid != null ? 15000 : 0);
                if (isStale(run)) {
                    return;
                }
                if (network == null && requiredSsid != null) {
                    post(run, () -> showSoundError(Err.WIFI, requiredSsid));
                    return;
                }
                final HeadUnit.SoundState state =
                        new HeadUnit(CarNetwork.binder(network)).readSound(useHost, usePort, usePassword);
                if (isStale(run)) {
                    return;
                }
                final String warning = rememberPassword(save, usePassword);
                post(run, () -> onSoundRead(state, warning));
            } catch (Exception e) {
                if (isStale(run)) {
                    return;
                }
                final Err kind = Err.fromException(e);
                post(run, () -> showSoundError(kind == Err.DOWNLOAD ? Err.OTHER : kind, requiredSsid));
            }
        });
    }

    private void onSoundRead(HeadUnit.SoundState state, String warning) {
        busy = false;
        soundReady = true;
        currentSound = state;
        final boolean supportsOff = AudioWifiSetting.supportsOff(state.installedVersion);
        soundCanTurnOff = supportsOff;
        if (soundSwitch != null) {
            soundSwitch.setChecked(state.enabled);
        }
        final String base = state.enabled ? "Verbunden. Sound über WLAN ist an." : "Verbunden. Sound über WLAN ist aus.";
        final String extra = !state.fileExists && state.selectBtExists
                ? "\nDie Datei select-bt-audio wählt Bluetooth."
                : "";
        final String text = warning == null || warning.isEmpty() ? base + extra : base + extra + "\n" + warning;
        clearSoundButtons();
        if (state.enabled && !supportsOff) {
            final String version = ReleaseVersion.isValid(state.installedVersion)
                    ? "Version " + state.installedVersion
                    : "eine alte Version";
            final String old = "Verbunden. Dein Auto hat " + version
                    + ". Mini-AA kann den Ton erst nach dem Update ausschalten.";
            setSoundStatus(warning == null || warning.isEmpty() ? old : old + "\n" + warning, Ui.MUTED);
            addSoundButton("Update prüfen", true, this::startSoundUpdate);
            addSoundButton("Nochmal prüfen", false, this::startSoundFlow);
        } else {
            setSoundStatus(text, Ui.OK);
            soundSave = addSoundButton("Einstellung speichern", true, this::saveSoundSetting);
        }
        updateSoundControls();
    }

    private void startSoundUpdate() {
        if (busy) {
            return;
        }
        afterSetup = ACTION_UPDATE;
        showStep(STEP_UPDATE);
        startUpdateFlow();
    }

    private void saveSoundSetting() {
        if (busy || !soundReady || currentSound == null || soundSwitch == null) {
            return;
        }
        final boolean wanted = soundSwitch.isChecked();
        if (wanted == currentSound.enabled) {
            return;
        }
        if (host == null || host.trim().isEmpty()) {
            showStep(STEP_SCAN);
            return;
        }
        busy = true;
        clearSoundButtons();
        setSoundStatus("Einstellung wird gespeichert …", Ui.MUTED);
        updateSoundControls();
        final int run = ++runId;
        final String useHost = host.trim();
        final int usePort = port;
        final String usePassword = password;
        final String requiredSsid = carSsid;
        final Context app = getApplicationContext();
        io.execute(() -> {
            try {
                final Network network = CarNetwork.awaitOnLink(app, useHost, requiredSsid != null ? 15000 : 0);
                if (isStale(run)) {
                    return;
                }
                if (network == null && requiredSsid != null) {
                    post(run, () -> showSoundError(Err.WIFI, requiredSsid));
                    return;
                }
                final HeadUnit unit = new HeadUnit(CarNetwork.binder(network));
                final HeadUnit.SoundState fresh = unit.readSound(useHost, usePort, usePassword);
                if (!wanted && !AudioWifiSetting.supportsOff(fresh.installedVersion)) {
                    if (isStale(run)) {
                        return;
                    }
                    post(run, () -> showSoundError(Err.OLD_VERSION, requiredSsid));
                    return;
                }
                final String content = AudioWifiSetting.withEnabled(fresh.content, wanted);
                unit.writeSound(useHost, usePort, usePassword, content);
                if (isStale(run)) {
                    return;
                }
                final HeadUnit.SoundState updated =
                        new HeadUnit.SoundState(true, content, fresh.selectBtExists, wanted, fresh.installedVersion);
                post(run, () -> {
                    busy = false;
                    soundReady = true;
                    currentSound = updated;
                    soundCanTurnOff = AudioWifiSetting.supportsOff(fresh.installedVersion);
                    if (soundSwitch != null) {
                        soundSwitch.setChecked(wanted);
                    }
                    setSoundStatus("Gespeichert. Starte das Auto neu, damit die Änderung wirkt.", Ui.OK);
                    clearSoundButtons();
                    addSoundButton("Auto neu starten", true, () -> startReboot(REBOOT_AFTER_SOUND));
                    addSoundButton("Fertig", false, () -> {
                        afterSetup = ACTION_UPDATE;
                        showStep(STEP_WELCOME);
                    });
                    updateSoundControls();
                });
            } catch (Exception e) {
                if (isStale(run)) {
                    return;
                }
                final Err kind = Err.fromException(e);
                post(run, () -> showSoundError(kind == Err.DOWNLOAD ? Err.OTHER : kind, requiredSsid));
            }
        });
    }

    private void showSoundError(Err kind, String ssid) {
        busy = false;
        soundReady = false;
        soundCanTurnOff = false;
        currentSound = null;
        if (soundSwitch != null) {
            soundSwitch.setEnabled(false);
        }
        clearSoundButtons();
        switch (kind) {
            case OLD_VERSION:
                setSoundStatus(
                        "Dein Auto hat eine zu alte Version. Tippe auf „Update prüfen“ und schalte den Ton danach aus.",
                        Ui.ERROR);
                addSoundButton("Update prüfen", true, this::startSoundUpdate);
                addSoundButton("Nochmal prüfen", false, this::startSoundFlow);
                break;
            case PASSWORD:
                setSoundStatus("Das Auto-Passwort ist nicht richtig.", Ui.ERROR);
                addSoundButton("Nochmal versuchen", true, this::startSoundFlow);
                addSoundButton("Passwort ändern", false, () -> {
                    afterSetup = ACTION_SOUND;
                    showStep(STEP_PASSWORD);
                });
                break;
            case WIFI:
                setSoundStatus(
                        "Dein Handy ist nicht mit dem WLAN vom Auto verbunden. Öffne die WLAN-Einstellungen, verbinde dich mit „"
                                + (ssid == null ? "dem Auto" : ssid) + "“ und tippe dann auf „Nochmal versuchen“.",
                        Ui.ERROR);
                addSoundButton("Nochmal versuchen", true, this::startSoundFlow);
                addSoundButton("WLAN öffnen", false, this::openWifiSettings);
                break;
            case CONNECT:
                setSoundStatus(
                        "Mini-AA erreicht dein Auto nicht. Prüfe, ob das Auto an ist und ob dein Handy im WLAN vom Auto ist.",
                        Ui.ERROR);
                addSoundButton("Nochmal versuchen", true, this::startSoundFlow);
                if (carSsid != null) {
                    addSoundButton("WLAN öffnen", false, this::openWifiSettings);
                }
                break;
            default:
                setSoundStatus("Das hat nicht geklappt. Tippe auf „Nochmal versuchen“.", Ui.ERROR);
                addSoundButton("Nochmal versuchen", true, this::startSoundFlow);
                break;
        }
        updateSoundControls();
    }

    private void setSoundStatus(String text, int color) {
        if (soundStatus == null) {
            return;
        }
        soundStatus.setText(text);
        soundStatus.setTextColor(color);
    }

    private void clearSoundButtons() {
        if (soundButtons != null) {
            soundButtons.removeAllViews();
        }
        soundSave = null;
    }

    private Button addSoundButton(String label, boolean primary, Runnable action) {
        if (soundButtons == null) {
            return null;
        }
        final Button button = primary ? ui.primary(label) : ui.secondary(label);
        button.setOnClickListener(v -> action.run());
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = ui.dp(10);
        soundButtons.addView(button, params);
        return button;
    }

    private void updateSoundControls() {
        if (soundSwitch == null) {
            return;
        }
        final boolean ready = !busy && soundReady && currentSound != null;
        final boolean canChange = ready && (soundCanTurnOff || !currentSound.enabled);
        soundSwitch.setEnabled(canChange);
        final boolean changed = canChange && soundSave != null && soundSwitch.isChecked() != currentSound.enabled;
        if (soundSave != null) {
            soundSave.setEnabled(changed);
            soundSave.setAlpha(changed ? 1f : 0.4f);
        }
    }

    // ---- step 4: restart the head unit -------------------------------------------------------------------------------

    private void buildRestart() {
        addProgress(3, progressTotal());
        addIllustration(R.drawable.ill_restart);
        addTitle("Fast fertig");
        addBody("Das Update ist im Auto. Jetzt muss das Auto einmal neu starten.");
        if (installedVersionNow != null) {
            final TextView done = messageCard(
                    "Version " + installedVersionNow + " ist installiert.", Ui.OK, Ui.SOFT_GREEN, Color.rgb(190, 226, 201));
            ui.add(content, done, 14);
        }
        final TextView how = ui.text("So startest du das Auto neu:", 16, Ui.TEXT, true);
        ui.add(content, how, 20);
        addStepsCard(
                "Tippe unten auf „Auto neu starten“. Mini-AA sendet den Befehl an das Auto.",
                "Warte, bis der Bildschirm schwarz wird und wieder an ist. Dann ist das Update fertig.",
                "Wenn das nicht klappt: Halte den Ein-/Aus-Knopf am Radio etwa 30 Sekunden gedrückt, bis der "
                        + "Bildschirm schwarz wird.");
        restartStatus = messageCard("", Ui.MUTED, Ui.SOFT_GRAY, Ui.BORDER);
        restartStatus.setVisibility(View.GONE);
        ui.add(content, restartStatus, 14);
        restartButtons = ui.column();
        ui.add(content, restartButtons, 6);
        setRestartButtons(false);
        final TextView note = messageCard(
                "Du kannst das Handy danach vom Auto trennen.", Ui.MUTED, Ui.SOFT_GRAY, Ui.BORDER);
        note.setTextSize(14);
        ui.add(content, note, 14);
    }

    private void setRestartButtons(boolean retry) {
        if (restartButtons == null) {
            return;
        }
        restartButtons.removeAllViews();
        final Button auto = ui.primary(retry ? "Nochmal versuchen" : "Auto neu starten");
        auto.setOnClickListener(v -> startReboot(REBOOT_AFTER_UPDATE));
        addRestartButton(auto);
        final Button done = ui.secondary("Fertig");
        done.setOnClickListener(v -> {
            busy = false;
            showStep(STEP_WELCOME);
        });
        addRestartButton(done);
    }

    private void addRestartButton(Button button) {
        if (restartButtons == null) {
            return;
        }
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = ui.dp(10);
        restartButtons.addView(button, params);
    }

    private void setRestartStatus(String text, int color) {
        if (restartStatus == null) {
            return;
        }
        restartStatus.setText(text);
        restartStatus.setTextColor(color);
        restartStatus.setVisibility(View.VISIBLE);
    }

    private void startReboot(int target) {
        if (busy) {
            return;
        }
        if (host == null || host.trim().isEmpty()) {
            showStep(STEP_SCAN);
            return;
        }
        busy = true;
        final int run = ++runId;
        final String useHost = host.trim();
        final int usePort = port;
        final String usePassword = password;
        final String requiredSsid = carSsid;
        final Context app = getApplicationContext();
        if (target == REBOOT_AFTER_SOUND) {
            setSoundStatus("Neustart wird gesendet …", Ui.MUTED);
            clearSoundButtons();
            updateSoundControls();
        } else {
            setRestartStatus("Neustart wird gesendet …", Ui.MUTED);
            if (restartButtons != null) {
                restartButtons.removeAllViews();
            }
        }
        io.execute(() -> {
            try {
                final Network network = CarNetwork.awaitOnLink(app, useHost, requiredSsid != null ? 15000 : 0);
                if (isStale(run)) {
                    return;
                }
                if (network == null && requiredSsid != null) {
                    post(run, () -> onRebootFailed(target));
                    return;
                }
                new HeadUnit(CarNetwork.binder(network)).reboot(useHost, usePort, usePassword);
                if (isStale(run)) {
                    return;
                }
                post(run, () -> onRebootDone(target));
            } catch (Exception e) {
                if (isStale(run)) {
                    return;
                }
                post(run, () -> onRebootFailed(target));
            }
        });
    }

    private void onRebootDone(int target) {
        busy = false;
        if (target == REBOOT_AFTER_SOUND) {
            setSoundStatus(
                    "Gespeichert. Das Auto startet neu. Warte, bis der Bildschirm wieder an ist.", Ui.OK);
            clearSoundButtons();
            addSoundButton("Fertig", true, () -> {
                afterSetup = ACTION_UPDATE;
                showStep(STEP_WELCOME);
            });
            updateSoundControls();
            return;
        }
        if (currentStep != STEP_RESTART || restartButtons == null) {
            return;
        }
        setRestartStatus("Das Auto startet neu. Warte, bis der Bildschirm wieder an ist.", Ui.OK);
        restartButtons.removeAllViews();
        final Button done = ui.primary("Fertig");
        done.setOnClickListener(v -> {
            busy = false;
            showStep(STEP_WELCOME);
        });
        addRestartButton(done);
    }

    private void onRebootFailed(int target) {
        busy = false;
        final String message = "Neustart hat nicht geklappt. Halte den Ein-/Aus-Knopf am Radio etwa 30 Sekunden "
                + "gedrückt, bis der Bildschirm schwarz wird.";
        if (target == REBOOT_AFTER_SOUND) {
            setSoundStatus(message, Ui.ERROR);
            clearSoundButtons();
            addSoundButton("Nochmal versuchen", true, () -> startReboot(REBOOT_AFTER_SOUND));
            addSoundButton("Fertig", false, () -> {
                afterSetup = ACTION_UPDATE;
                showStep(STEP_WELCOME);
            });
            updateSoundControls();
            return;
        }
        setRestartStatus(message, Ui.ERROR);
        setRestartButtons(true);
    }

    // ---- GitHub release check and bundled archive ---------------------------------------------------------------------

    private void loadBundledUpdate() {
        io.execute(() -> {
            String version = null;
            byte[] bytes = null;
            try {
                version = readAsset(VERSION_ASSET).trim();
                bytes = readAssetBytes(ARCHIVE_ASSET);
            } catch (IOException ignored) {
                // The app still works with a downloaded release when it has internet.
            }
            bundledVersion = version == null || version.isEmpty() ? null : version;
            bundledArchive = bytes != null && bytes.length > 0 ? bytes : null;
            handler.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    renderWelcomeVersion();
                }
            });
        });
    }

    private void refreshLatestRelease() {
        if (releaseCheckStarted) {
            return;
        }
        releaseCheckStarted = true;
        net.execute(() -> {
            UpdateClient.Release found = null;
            try {
                found = new UpdateClient().latest();
            } catch (Exception ignored) {
                // Offline: the welcome screen shows the version built into the app.
            }
            final UpdateClient.Release release = found;
            handler.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                latestRelease = release;
                releaseCheckDone = true;
                renderWelcomeVersion();
            });
        });
    }

    private String readAsset(String name) throws IOException {
        return new String(readAssetBytes(name), StandardCharsets.UTF_8);
    }

    private byte[] readAssetBytes(String name) throws IOException {
        try (InputStream in = getAssets().open(name)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            while (true) {
                final int n = in.read(buffer);
                if (n < 0) {
                    break;
                }
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    private void openWifiSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
        } catch (ActivityNotFoundException ignored) {
            // The message on screen tells the driver what to do.
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_SCAN) {
            if (resultCode != RESULT_OK || data == null) {
                return;
            }
            final CarLink link = CarLink.parse(data.getStringExtra(QrScanActivity.EXTRA_TEXT));
            if (link == null) {
                if (currentStep == STEP_SCAN) {
                    showScanMessage(
                            "Das ist kein Code von deinem Auto. Halte die Kamera auf den QR-Code im Display.",
                            Ui.ERROR,
                            true);
                }
                return;
            }
            useScannedLink(link);
        } else if (requestCode == REQUEST_ADD_WIFI) {
            final CarLink link = pendingLink;
            pendingLink = null;
            manualWifiFallback = false;
            if (currentStep != STEP_SCAN) {
                return;
            }
            if (link == null) {
                showStep(STEP_SCAN);
                showScanMessage("Tippe auf „Code scannen“ und scanne den Code noch einmal.", Ui.ERROR, true);
                return;
            }
            if (resultCode == RESULT_OK && WifiJoin.wasSaved(data)) {
                applyCarLink(link);
                advanceAfterLink();
            } else {
                showStep(STEP_SCAN);
                showScanMessage(
                        "Das WLAN vom Auto wurde nicht gespeichert. Tippe auf „Code scannen“ und im nächsten Fenster "
                                + "auf „Speichern“.",
                        Ui.ERROR,
                        true);
            }
        }
    }

    private enum Err {
        WIFI,
        PASSWORD,
        CONNECT,
        ANDROID_RUNNING,
        RESTART_NEEDED,
        DOWNLOAD,
        STORAGE,
        OLD_VERSION,
        OTHER;

        static Err fromOutput(String output) {
            final String lower = output == null ? "" : output.toLowerCase(Locale.US);
            if (lower.contains("android auto is running")) {
                return ANDROID_RUNNING;
            }
            if (lower.contains("still in use")
                    || lower.contains("restart the unit")
                    || lower.contains("after a restart")
                    || lower.contains("system partition is writable")) {
                return RESTART_NEEDED;
            }
            if (lower.contains("not enough free space")) {
                return STORAGE;
            }
            return OTHER;
        }

        static Err fromException(Exception e) {
            final String message = e.getMessage() == null ? e.toString() : e.getMessage();
            final String lower = message.toLowerCase(Locale.US);
            if (lower.contains("auth fail") || lower.contains("auth cancel")) {
                return PASSWORD;
            }
            if (lower.contains("timeout")
                    || lower.contains("timed out")
                    || lower.contains("connection refused")
                    || lower.contains("no route to host")
                    || lower.contains("network is unreachable")
                    || lower.contains("failed to connect")
                    || lower.contains("unknownhost")
                    || lower.contains("resolve host")
                    || lower.contains("socket is not established")
                    || lower.contains("closed the connection")
                    || lower.contains("did not answer in time")) {
                return CONNECT;
            }
            if (lower.contains("update upload")
                    || lower.contains("did not store")
                    || lower.contains("no update archive")
                    || lower.contains("unexpected reply")) {
                return DOWNLOAD;
            }
            return OTHER;
        }
    }
}
