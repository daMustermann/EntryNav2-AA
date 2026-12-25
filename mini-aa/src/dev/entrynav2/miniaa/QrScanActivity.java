package dev.entrynav2.miniaa;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Camera preview that returns the text of the QR code from the car's Mini-AA page. */
public final class QrScanActivity extends Activity implements SurfaceHolder.Callback {
    static final String EXTRA_TEXT = "dev.entrynav2.miniaa.SCAN_TEXT";

    private static final int REQUEST_CAMERA = 1;
    private static final int PREVIEW_WIDTH = 1280;
    private static final int PREVIEW_HEIGHT = 720;
    private static final String HINT =
            "Halte die Kamera auf den QR-Code im Auto.\nIm Auto: Media > Android Auto > Mini-AA";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final AtomicBoolean decoding = new AtomicBoolean(false);

    private SurfaceView previewView;
    private TextView hintView;
    private Camera camera;
    private int previewWidth;
    private int previewHeight;
    private boolean surfaceReady;
    private boolean paused;
    private boolean finished;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildContent());
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.CAMERA}, REQUEST_CAMERA);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_CAMERA) {
            return;
        }
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (surfaceReady && !paused) {
                openCamera();
            }
        } else {
            hintView.setText(
                    "Mini-AA darf nicht auf die Kamera zugreifen. Erlaube den Zugriff in den Einstellungen oder "
                            + "gib die Adresse von Hand ein.");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        paused = false;
        if (surfaceReady && hasCameraPermission()) {
            openCamera();
        }
    }

    @Override
    protected void onPause() {
        paused = true;
        closeCamera();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        closeCamera();
        decoder.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        if (!paused && hasCameraPermission()) {
            openCamera();
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        closeCamera();
    }

    private View buildContent() {
        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        previewView = new SurfaceView(this);
        previewView.getHolder().addCallback(this);
        root.addView(
                previewView,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(24));
        panel.setBackgroundColor(0xB0000000);

        hintView = new TextView(this);
        hintView.setText(HINT);
        hintView.setTextColor(Color.WHITE);
        hintView.setTextSize(17);
        hintView.setGravity(Gravity.CENTER);
        hintView.setLineSpacing(0f, 1.15f);
        panel.addView(hintView);

        final Button cancel = new Button(this);
        cancel.setText("Abbrechen");
        cancel.setAllCaps(false);
        cancel.setTextSize(17);
        cancel.setOnClickListener(v -> {
            finished = true;
            finish();
        });
        final LinearLayout.LayoutParams cancelParams =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cancelParams.topMargin = dp(14);
        panel.addView(cancel, cancelParams);

        root.addView(
                panel,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        return root;
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void openCamera() {
        if (camera != null || finished || isFinishing()) {
            return;
        }
        final Camera opened;
        try {
            opened = Camera.open();
        } catch (RuntimeException e) {
            hintView.setText("Die Kamera konnte nicht geöffnet werden. Gehe zurück und gib die Adresse von Hand ein.");
            return;
        }
        if (opened == null) {
            hintView.setText("Dieses Handy hat keine Kamera. Gehe zurück und gib die Adresse von Hand ein.");
            return;
        }
        camera = opened;
        try {
            final Camera.Parameters parameters = opened.getParameters();
            final Camera.Size best = bestPreviewSize(parameters.getSupportedPreviewSizes());
            if (best != null) {
                parameters.setPreviewSize(best.width, best.height);
                previewWidth = best.width;
                previewHeight = best.height;
            } else {
                final Camera.Size current = parameters.getPreviewSize();
                if (current != null) {
                    previewWidth = current.width;
                    previewHeight = current.height;
                }
            }
            final List<String> focusModes = parameters.getSupportedFocusModes();
            if (focusModes != null) {
                if (focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                    parameters.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                } else if (focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO)) {
                    parameters.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
                } else if (focusModes.contains(Camera.Parameters.FOCUS_MODE_AUTO)) {
                    parameters.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
                }
            }
            opened.setParameters(parameters);
            final Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(0, info);
            opened.setDisplayOrientation(displayOrientation(info));
            opened.setPreviewDisplay(previewView.getHolder());
            opened.setPreviewCallback(new Camera.PreviewCallback() {
                @Override
                public void onPreviewFrame(byte[] data, Camera source) {
                    if (data == null || previewWidth <= 0 || previewHeight <= 0 || finished || isFinishing()) {
                        return;
                    }
                    if (!decoding.compareAndSet(false, true)) {
                        return;
                    }
                    final int width = previewWidth;
                    final int height = previewHeight;
                    if (data.length < width * height) {
                        decoding.set(false);
                        return;
                    }
                    final byte[] luminance = Arrays.copyOf(data, width * height);
                    try {
                        decoder.execute(() -> {
                            final String text = QrDecoder.decode(luminance, width, height);
                            decoding.set(false);
                            if (text != null) {
                                ui.post(() -> onCode(text));
                            }
                        });
                    } catch (RejectedExecutionException e) {
                        decoding.set(false);
                    }
                }
            });
            opened.startPreview();
        } catch (IOException | RuntimeException e) {
            closeCamera();
            hintView.setText("Die Kamera konnte nicht geöffnet werden. Gehe zurück und gib die Adresse von Hand ein.");
        }
    }

    private void closeCamera() {
        final Camera current = camera;
        camera = null;
        if (current == null) {
            return;
        }
        try {
            current.setPreviewCallback(null);
        } catch (RuntimeException ignored) {
            // The camera may already be closing.
        }
        try {
            current.stopPreview();
        } catch (RuntimeException ignored) {
            // The camera may already be closed.
        }
        try {
            current.release();
        } catch (RuntimeException ignored) {
            // Nothing more to release.
        }
    }

    private void onCode(String text) {
        if (finished || isFinishing()) {
            return;
        }
        if (CarLink.parse(text) == null) {
            hintView.setText(
                    "Das ist kein Code von deinem Auto. Halte die Kamera auf den QR-Code im Display.");
            return;
        }
        finished = true;
        closeCamera();
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_TEXT, text));
        finish();
    }

    private int displayOrientation(Camera.CameraInfo info) {
        final int rotation = getWindowManager().getDefaultDisplay().getRotation();
        final int degrees;
        switch (rotation) {
            case Surface.ROTATION_90:
                degrees = 90;
                break;
            case Surface.ROTATION_180:
                degrees = 180;
                break;
            case Surface.ROTATION_270:
                degrees = 270;
                break;
            default:
                degrees = 0;
                break;
        }
        return (info.orientation - degrees + 360) % 360;
    }

    private static Camera.Size bestPreviewSize(List<Camera.Size> sizes) {
        if (sizes == null || sizes.isEmpty()) {
            return null;
        }
        final long wanted = (long) PREVIEW_WIDTH * PREVIEW_HEIGHT;
        Camera.Size best = null;
        long bestDifference = Long.MAX_VALUE;
        for (Camera.Size size : sizes) {
            final long area = (long) size.width * size.height;
            if (area > 1920L * 1080L) {
                continue;
            }
            final long difference = Math.abs(area - wanted);
            if (difference < bestDifference) {
                best = size;
                bestDifference = difference;
            }
        }
        return best;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
