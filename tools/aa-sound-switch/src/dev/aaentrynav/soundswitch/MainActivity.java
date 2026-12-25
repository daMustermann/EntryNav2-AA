package dev.aaentrynav.soundswitch;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int COLOR_BG = Color.rgb(244, 246, 250);
    private static final int COLOR_CARD = Color.WHITE;
    private static final int COLOR_BORDER = Color.rgb(214, 222, 234);
    private static final int COLOR_TEXT = Color.rgb(21, 34, 56);
    private static final int COLOR_MUTED = Color.rgb(86, 103, 128);
    private static final int COLOR_HINT = Color.rgb(140, 152, 172);
    private static final int COLOR_ACCENT = Color.rgb(30, 99, 214);
    private static final int COLOR_OK = Color.rgb(22, 128, 61);
    private static final int COLOR_ERROR = Color.rgb(190, 45, 45);

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private EditText hostInput;
    private EditText portInput;
    private EditText passwordInput;
    private Button connectButton;
    private Button applyButton;
    private Switch wifiSwitch;
    private TextView statusView;
    private SharedPreferences prefs;

    private HeadUnit.ReadResult current;
    private boolean connected;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("aa_sound_switch", MODE_PRIVATE);
        setContentView(buildContent());
        hostInput.setText(prefs.getString("host", "192.168.43.1"));
        portInput.setText(String.valueOf(prefs.getInt("port", HeadUnit.DEFAULT_PORT)));
        updateControls();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private View buildContent() {
        final ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(COLOR_BG);

        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(32));
        scroll.addView(root);

        addText(root, "Sound through Android Auto", 25, COLOR_TEXT, true, 0);
        addText(
                root,
                "Turn sound over Wi-Fi on or off on an EntryNav2 head unit. The app connects over SSH and changes only "
                        + "this setting.",
                15,
                COLOR_MUTED,
                false,
                8);

        addText(root, "HEAD UNIT", 12, COLOR_ACCENT, true, 26).setLetterSpacing(0.08f);

        addText(root, "Address", 14, COLOR_TEXT, true, 14);
        hostInput = addField(root, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, "192.168.43.1");
        addText(
                root,
                "Car Wi-Fi: usually 192.168.43.1. ENET cable: usually 169.254.1.0.",
                13,
                COLOR_MUTED,
                false,
                6);

        addText(root, "Port", 14, COLOR_TEXT, true, 14);
        portInput = addField(root, InputType.TYPE_CLASS_NUMBER, "22");

        addText(root, "Root password", 14, COLOR_TEXT, true, 14);
        passwordInput =
                addField(root, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                        "Head unit root password");
        passwordInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        passwordInput.setSaveEnabled(false);
        addText(root, "The password is not saved on this phone.", 13, COLOR_MUTED, false, 6);

        connectButton = addButton(root, "Connect and read setting");
        connectButton.setOnClickListener(v -> onConnectClicked());

        statusView = new TextView(this);
        statusView.setTextSize(14);
        statusView.setTextColor(COLOR_MUTED);
        statusView.setPadding(dp(14), dp(14), dp(14), dp(14));
        statusView.setBackground(rounded(Color.rgb(238, 242, 249), COLOR_BORDER));
        statusView.setText("Not connected.");
        final LinearLayout.LayoutParams statusParams =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusParams.topMargin = dp(16);
        root.addView(statusView, statusParams);

        addText(root, "SOUND OVER WI-FI", 12, COLOR_ACCENT, true, 28).setLetterSpacing(0.08f);

        wifiSwitch = new Switch(this);
        wifiSwitch.setText("Sound through Android Auto");
        wifiSwitch.setTextSize(17);
        wifiSwitch.setTextColor(COLOR_TEXT);
        wifiSwitch.setPadding(dp(14), dp(14), dp(14), dp(14));
        wifiSwitch.setBackground(rounded(COLOR_CARD, COLOR_BORDER));
        wifiSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> updateControls());
        final LinearLayout.LayoutParams switchParams =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        switchParams.topMargin = dp(10);
        root.addView(wifiSwitch, switchParams);

        addText(
                root,
                "On plays music and announcements through Android Auto. Off writes 'off' to the audio-wifi setting "
                        + "and uses Bluetooth audio instead.",
                14,
                COLOR_MUTED,
                false,
                10);

        applyButton = addButton(root, "Save setting");
        applyButton.setOnClickListener(v -> onApplyClicked());

        addText(
                root,
                "After saving, restart the head unit to apply the change. The app connects as root over SSH. It "
                        + "does not check the head unit's host key.",
                13,
                COLOR_MUTED,
                false,
                20);

        return scroll;
    }

    private void onConnectClicked() {
        if (!checkInputs()) {
            return;
        }
        final String host = host();
        final int port = port();
        final String password = passwordInput.getText().toString();
        setBusy(true, "Connecting to " + host + ":" + port + "...");
        io.execute(() -> {
            try {
                final HeadUnit.ReadResult result = new HeadUnit().read(host, port, password);
                postToUi(() -> onReadResult(result, host, port));
            } catch (Exception e) {
                postToUi(() -> onFailure(e));
            }
        });
    }

    private void onApplyClicked() {
        if (!connected || !checkInputs()) {
            return;
        }
        final String host = host();
        final int port = port();
        final String password = passwordInput.getText().toString();
        final boolean wanted = wifiSwitch.isChecked();
        setBusy(true, "Saving...");
        io.execute(() -> {
            try {
                final HeadUnit unit = new HeadUnit();
                final HeadUnit.ReadResult fresh = unit.read(host, port, password);
                final String content = AudioWifiSetting.withEnabled(fresh.content, wanted);
                unit.write(host, port, password, content);
                final HeadUnit.ReadResult updated =
                        new HeadUnit.ReadResult(true, content, fresh.selectBtExists, wanted);
                postToUi(() -> onSaved(updated, host, port));
            } catch (Exception e) {
                postToUi(() -> onFailure(e));
            }
        });
    }

    private void onReadResult(HeadUnit.ReadResult result, String host, int port) {
        connected = true;
        busy = false;
        current = result;
        prefs.edit().putString("host", host).putInt("port", port).apply();
        wifiSwitch.setChecked(result.enabled);
        String state = result.enabled ? "on" : "off";
        String extra = "";
        if (!result.fileExists && result.selectBtExists) {
            extra = " The select-bt-audio file selects Bluetooth audio.";
        }
        setStatus("Connected. Sound over Wi-Fi is " + state + "." + extra, COLOR_OK);
        updateControls();
    }

    private void onSaved(HeadUnit.ReadResult updated, String host, int port) {
        connected = true;
        busy = false;
        current = updated;
        prefs.edit().putString("host", host).putInt("port", port).apply();
        wifiSwitch.setChecked(updated.enabled);
        setStatus("Saved. Restart the head unit to apply the change.", COLOR_OK);
        updateControls();
    }

    private void onFailure(Exception e) {
        connected = false;
        busy = false;
        current = null;
        setStatus(friendlyError(e), COLOR_ERROR);
        updateControls();
    }

    private void setBusy(boolean value, String message) {
        busy = value;
        if (message != null) {
            setStatus(message, COLOR_MUTED);
        }
        updateControls();
    }

    private void updateControls() {
        if (hostInput == null) {
            return;
        }
        hostInput.setEnabled(!busy);
        portInput.setEnabled(!busy);
        passwordInput.setEnabled(!busy);
        connectButton.setEnabled(!busy);
        connectButton.setAlpha(busy ? 0.5f : 1f);
        wifiSwitch.setEnabled(!busy && connected);
        final boolean canApply = !busy && connected && current != null && wifiSwitch.isChecked() != current.enabled;
        applyButton.setEnabled(canApply);
        applyButton.setAlpha(canApply ? 1f : 0.4f);
    }

    private boolean checkInputs() {
        if (host().isEmpty()) {
            setStatus("Enter the head unit's address.", COLOR_ERROR);
            return false;
        }
        final String portText = portInput.getText().toString().trim();
        try {
            final int parsed = Integer.parseInt(portText);
            if (parsed < 1 || parsed > 65535) {
                setStatus("Enter a port from 1 to 65535 (usually 22).", COLOR_ERROR);
                return false;
            }
        } catch (NumberFormatException e) {
            setStatus("Enter a port from 1 to 65535 (usually 22).", COLOR_ERROR);
            return false;
        }
        if (passwordInput.getText().toString().isEmpty()) {
            setStatus("Enter the head unit's root password.", COLOR_ERROR);
            return false;
        }
        return true;
    }

    private String host() {
        return hostInput.getText().toString().trim();
    }

    private int port() {
        return Integer.parseInt(portInput.getText().toString().trim());
    }

    private void postToUi(Runnable task) {
        ui.post(() -> {
            if (!isFinishing() && !isDestroyed()) {
                task.run();
            }
        });
    }

    private void setStatus(String text, int color) {
        if (statusView == null) {
            return;
        }
        statusView.setText(text);
        statusView.setTextColor(color);
    }

    private static String friendlyError(Exception e) {
        final String message = e.getMessage() == null ? e.toString() : e.getMessage();
        final String lower = message.toLowerCase(Locale.US);
        if (lower.contains("auth fail") || lower.contains("auth cancel")) {
            return "Wrong root password.";
        }
        if (lower.contains("timeout")
                || lower.contains("timed out")
                || lower.contains("connection refused")
                || lower.contains("no route to host")
                || lower.contains("unknownhost")
                || lower.contains("resolve host")
                || lower.contains("socket is not established")) {
            return "Could not connect. Check the address, Wi-Fi or cable, and that SSH is on.";
        }
        if (message.startsWith("Unexpected reply")
                || message.startsWith("Head unit command failed")
                || message.startsWith("The head unit did not confirm")
                || message.startsWith("The head unit did not answer")
                || message.startsWith("The head unit closed")) {
            return message;
        }
        return "Failed: " + message;
    }

    private EditText addField(LinearLayout parent, int inputType, String hint) {
        final EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setInputType(inputType);  // after setSingleLine, which would replace the password transformation
        field.setTypeface(Typeface.DEFAULT);
        field.setTextSize(16);
        field.setTextColor(COLOR_TEXT);
        field.setHintTextColor(COLOR_HINT);
        field.setHint(hint);
        field.setPadding(dp(14), dp(12), dp(14), dp(12));
        field.setBackground(rounded(COLOR_CARD, COLOR_BORDER));
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        parent.addView(field, params);
        return field;
    }

    private TextView addText(
            LinearLayout parent, String text, float sizeSp, int color, boolean bold, int topMarginDp) {
        final TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(topMarginDp);
        parent.addView(view, params);
        return view;
    }

    private Button addButton(LinearLayout parent, String text) {
        final Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setTextColor(Color.WHITE);
        button.setBackground(rounded(COLOR_ACCENT, COLOR_ACCENT));
        button.setPadding(dp(16), dp(14), dp(16), dp(14));
        final LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(18);
        parent.addView(button, params);
        return button;
    }

    private GradientDrawable rounded(int fill, int stroke) {
        final GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(12));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
