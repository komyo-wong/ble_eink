package com.komyo.ble_eink;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.komyo.ble_eink.ble.AndroidGattTransport;
import com.komyo.ble_eink.ble.DeviceFuzzyFilter;
import com.komyo.ble_eink.ble.GeoTagBleScanner;
import com.komyo.ble_eink.eink.EinkTemplates;
import com.komyo.ble_eink.eink.GeoTagEink;
import com.komyo.ble_eink.ui.EinkCanvasView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private TextView tvStatus;
    private TextView tvLog;
    private View panelScan;
    private View panelEditor;
    private ProgressBar progress;
    private ListView listDevices;
    private MaterialButton btnScan;
    private MaterialButton btnStopScan;
    private MaterialButton btnUnlock;
    private MaterialButton btnUpload;
    private MaterialButton btnDisconnect;
    private MaterialButton btnColorBlack;
    private MaterialButton btnColorWhite;
    private MaterialButton btnColorRed;
    private MaterialButton btnFill;
    private MaterialButton btnBars;
    private MaterialButton btnClear;
    private MaterialButton btnPickImage;
    private MaterialButton btnTemplate;
    private TextInputEditText etPin;
    private TextInputEditText etSearch;
    private TextView tvFilterHint;
    private EinkCanvasView einkCanvas;

    /** 扫描到的全部设备 */
    private final List<GeoTagBleScanner.DeviceItem> allDevices = new ArrayList<>();
    /** 模糊过滤后展示 */
    private final List<GeoTagBleScanner.DeviceItem> deviceItems = new ArrayList<>();
    private ArrayAdapter<GeoTagBleScanner.DeviceItem> deviceAdapter;

    private BluetoothAdapter bluetoothAdapter;
    private GeoTagBleScanner scanner;
    private AndroidGattTransport transport;
    private GeoTagEink.EinkHostClient client;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private boolean unlocked;
    private boolean busy;

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> {
                        boolean all = true;
                        for (Boolean ok : result.values()) {
                            if (ok == null || !ok) {
                                all = false;
                                break;
                            }
                        }
                        if (all) {
                            startScan();
                        } else {
                            toast(getString(R.string.toast_need_bt_permission));
                        }
                    });

    private final ActivityResultLauncher<Intent> enableBtLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (bluetoothAdapter != null && bluetoothAdapter.isEnabled()) {
                            startScan();
                        } else {
                            toast(getString(R.string.toast_enable_bt));
                        }
                    });

    private final ActivityResultLauncher<String> pickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    showScaleModeDialog(uri);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top + 8, systemBars.right, systemBars.bottom);
            return insets;
        });

        bindViews();
        setupBluetooth();
        setupUi();
        findViewById(R.id.btnLanguage).setOnClickListener(v -> {
            LocaleHelper.toggle(this);
            toast(getString(R.string.toast_lang_switched));
            recreate();
        });
    }

    private void bindViews() {
        tvStatus = findViewById(R.id.tvStatus);
        tvLog = findViewById(R.id.tvLog);
        panelScan = findViewById(R.id.panelScan);
        panelEditor = findViewById(R.id.panelEditor);
        progress = findViewById(R.id.progress);
        listDevices = findViewById(R.id.listDevices);
        btnScan = findViewById(R.id.btnScan);
        btnStopScan = findViewById(R.id.btnStopScan);
        btnUnlock = findViewById(R.id.btnUnlock);
        btnUpload = findViewById(R.id.btnUpload);
        btnDisconnect = findViewById(R.id.btnDisconnect);
        btnColorBlack = findViewById(R.id.btnColorBlack);
        btnColorWhite = findViewById(R.id.btnColorWhite);
        btnColorRed = findViewById(R.id.btnColorRed);
        btnFill = findViewById(R.id.btnFill);
        btnBars = findViewById(R.id.btnBars);
        btnClear = findViewById(R.id.btnClear);
        btnPickImage = findViewById(R.id.btnPickImage);
        btnTemplate = findViewById(R.id.btnTemplate);
        etPin = findViewById(R.id.etPin);
        etSearch = findViewById(R.id.etSearch);
        tvFilterHint = findViewById(R.id.tvFilterHint);
        einkCanvas = findViewById(R.id.einkCanvas);
    }

    private void setupBluetooth() {
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        bluetoothAdapter = bm != null ? bm.getAdapter() : null;
        scanner = new GeoTagBleScanner(bluetoothAdapter);
        transport = new AndroidGattTransport(this);

        scanner.setListener(new GeoTagBleScanner.Listener() {
            @Override
            public void onDevicesUpdated(List<GeoTagBleScanner.DeviceItem> devices) {
                allDevices.clear();
                allDevices.addAll(devices);
                applyDeviceFilter();
                setStatus(getString(R.string.status_scanning_found, allDevices.size()));
            }

            @Override
            public void onScanFailed(String message) {
                setBusy(false);
                setStatus(message);
                toast(message);
            }
        });

        transport.setConnectionListener(new AndroidGattTransport.ConnectionListener() {
            @Override
            public void onConnected() {
                setStatus(getString(R.string.status_connected_discover));
            }

            @Override
            public void onDisconnected(String reason) {
                unlocked = false;
                client = null;
                showScanPanel();
                setBusy(false);
                setStatus(getString(R.string.status_disconnected_reason, reason));
            }

            @Override
            public void onServicesReady() {
                client = new GeoTagEink.EinkHostClient(transport, transport.suggestedPayload());
                client.setProgressListener(msg -> runOnUiThread(() -> appendLog(msg)));
                showEditorPanel();
                setBusy(false);
                setStatus(getString(R.string.status_connected_ready));
                appendLog(getString(R.string.log_services_ready));
                worker.execute(() -> {
                    try {
                        Thread.sleep(300);
                        transport.requestMtu(128);
                    } catch (Exception ignored) {
                    }
                    runOnUiThread(() -> appendLog(getString(R.string.log_mtu,
                            transport.getNegotiatedMtu(), transport.suggestedPayload())));
                });
            }

            @Override
            public void onError(String message) {
                setBusy(false);
                setStatus(message);
                toast(message);
            }
        });
    }

    private void setupUi() {
        deviceAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, deviceItems);
        listDevices.setAdapter(deviceAdapter);

        btnScan.setOnClickListener(v -> ensurePermissionsAndScan());
        btnStopScan.setOnClickListener(v -> {
            scanner.stop();
            setBusy(false);
            setStatus(getString(R.string.status_scan_stopped, allDevices.size()));
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                applyDeviceFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        listDevices.setOnItemClickListener((parent, view, position, id) -> {
            if (busy) {
                return;
            }
            GeoTagBleScanner.DeviceItem item = deviceItems.get(position);
            connectDevice(item);
        });

        btnDisconnect.setOnClickListener(v -> {
            scanner.stop();
            transport.disconnect();
            unlocked = false;
            client = null;
            showScanPanel();
            setStatus(getString(R.string.status_link_down));
        });

        btnUnlock.setOnClickListener(v -> doUnlock());
        btnUpload.setOnClickListener(v -> doUpload());

        btnColorBlack.setOnClickListener(v -> selectColor(GeoTagEink.PIX_BLACK));
        btnColorWhite.setOnClickListener(v -> selectColor(GeoTagEink.PIX_WHITE));
        btnColorRed.setOnClickListener(v -> selectColor(GeoTagEink.PIX_RED));
        btnFill.setOnClickListener(v -> einkCanvas.fill(einkCanvas.getBrushColor()));
        btnBars.setOnClickListener(v -> einkCanvas.loadThreeColorBars());
        btnClear.setOnClickListener(v -> {
            einkCanvas.clearCanvas();
            toast(getString(R.string.toast_cleared));
        });
        btnPickImage.setOnClickListener(v -> pickImageLauncher.launch("image/*"));
        btnTemplate.setOnClickListener(v -> showTemplatePicker());

        selectColor(GeoTagEink.PIX_BLACK);
        einkCanvas.loadThreeColorBars();
    }

    private void showScaleModeDialog(Uri uri) {
        String[] items = {
                getString(R.string.scale_cover),
                getString(R.string.scale_stretch)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_scale_title)
                .setItems(items, (d, which) -> {
                    GeoTagEink.ScaleMode mode = which == 1
                            ? GeoTagEink.ScaleMode.STRETCH
                            : GeoTagEink.ScaleMode.COVER;
                    importImage(uri, mode);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void importImage(Uri uri, GeoTagEink.ScaleMode mode) {
        setBusy(true);
        String modeLabel = mode == GeoTagEink.ScaleMode.STRETCH
                ? getString(R.string.scale_label_stretch)
                : getString(R.string.scale_label_cover);
        appendLog(getString(R.string.log_import_image, modeLabel));
        worker.execute(() -> {
            Bitmap decoded = null;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    decoded = ImageDecoder.decodeBitmap(
                            ImageDecoder.createSource(getContentResolver(), uri),
                            (decoder, info, src) -> {
                                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                                decoder.setMutableRequired(true);
                            });
                } else {
                    decoded = MediaStore.Images.Media.getBitmap(getContentResolver(), uri);
                }
                if (decoded == null) {
                    throw new IllegalStateException(getString(R.string.log_decode_fail));
                }
                final int[] pixels = GeoTagEink.quantizeBitmap(decoded, mode);
                runOnUiThread(() -> {
                    einkCanvas.loadPixels(pixels);
                    setBusy(false);
                    appendLog(getString(R.string.log_image_done, modeLabel));
                    toast(getString(R.string.toast_image_done));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    appendLog(getString(R.string.log_image_fail, String.valueOf(e.getMessage())));
                    toast(getString(R.string.toast_image_fail));
                });
            } finally {
                if (decoded != null && !decoded.isRecycled()) {
                    decoded.recycle();
                }
            }
        });
    }

    private void showTemplatePicker() {
        List<EinkTemplates.Template> templates = EinkTemplates.all();
        String[] names = new String[templates.size()];
        for (int i = 0; i < templates.size(); i++) {
            names[i] = localizedTemplateName(templates.get(i).id);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_template_title)
                .setItems(names, (d, which) -> showTemplateEditor(templates.get(which)))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showTemplateEditor(EinkTemplates.Template template) {
        View root = LayoutInflater.from(this).inflate(R.layout.dialog_template_fields, null);
        LinearLayout container = root.findViewById(R.id.fieldContainer);
        Map<String, TextInputEditText> editors = new LinkedHashMap<>();
        Map<String, String> defaults = template.defaultValues();
        String tplName = localizedTemplateName(template.id);

        for (EinkTemplates.Field field : template.fields) {
            TextInputLayout til = new TextInputLayout(this);
            til.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            til.setHint(localizedFieldLabel(template.id, field.key, field.label));
            til.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);

            TextInputEditText et = new TextInputEditText(til.getContext());
            et.setText(defaults.get(field.key));
            if ("body".equals(field.key)) {
                et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                et.setMinLines(2);
            } else {
                et.setInputType(InputType.TYPE_CLASS_TEXT);
                et.setMaxLines(2);
            }
            til.addView(et);
            container.addView(til);
            editors.put(field.key, et);
        }

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.dialog_edit_template, tplName))
                .setView(root)
                .setPositiveButton(R.string.ok_apply, (d, w) -> {
                    Map<String, String> values = new LinkedHashMap<>();
                    for (Map.Entry<String, TextInputEditText> e : editors.entrySet()) {
                        Editable ed = e.getValue().getText();
                        values.put(e.getKey(), ed == null ? "" : ed.toString());
                    }
                    applyTemplate(template, values, tplName);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void applyTemplate(EinkTemplates.Template template, Map<String, String> values,
                               String tplName) {
        setBusy(true);
        appendLog(getString(R.string.log_render_template, tplName));
        worker.execute(() -> {
            try {
                final int[] pixels = template.render(values);
                runOnUiThread(() -> {
                    einkCanvas.loadPixels(pixels);
                    setBusy(false);
                    appendLog(getString(R.string.log_template_done));
                    toast(getString(R.string.toast_template_done));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    appendLog(getString(R.string.log_template_fail, String.valueOf(e.getMessage())));
                    toast(getString(R.string.toast_template_fail));
                });
            }
        });
    }

    private String localizedTemplateName(String id) {
        switch (id) {
            case "desk":
                return getString(R.string.tpl_desk);
            case "meeting":
                return getString(R.string.tpl_meeting);
            case "price":
                return getString(R.string.tpl_price);
            case "notice":
                return getString(R.string.tpl_notice);
            case "title":
                return getString(R.string.tpl_title);
            case "welcome":
                return getString(R.string.tpl_welcome);
            default:
                return id;
        }
    }

    private String localizedFieldLabel(String templateId, String key, String fallback) {
        if ("title".equals(key)) {
            if ("notice".equals(templateId)) {
                return getString(R.string.field_notice_title);
            }
            if ("title".equals(templateId)) {
                return getString(R.string.field_main_title);
            }
            return getString(R.string.field_title);
        }
        if ("name".equals(key)) {
            return "welcome".equals(templateId)
                    ? getString(R.string.field_guest)
                    : getString(R.string.field_name);
        }
        switch (key) {
            case "dept":
                return getString(R.string.field_dept);
            case "room":
                return getString(R.string.field_room);
            case "status":
                return getString(R.string.field_status);
            case "time":
                return getString(R.string.field_time);
            case "product":
                return getString(R.string.field_product);
            case "price":
                return getString(R.string.field_price);
            case "unit":
                return getString(R.string.field_unit);
            case "body":
                return getString(R.string.field_body);
            case "sub":
                return getString(R.string.field_sub);
            case "hello":
                return getString(R.string.field_hello);
            case "note":
                return getString(R.string.field_note);
            default:
                return fallback;
        }
    }

    private void selectColor(int color) {
        einkCanvas.setBrushColor(color);
        styleColorButtons(color);
    }

    private void styleColorButtons(int selected) {
        styleSelected(btnColorBlack, selected == GeoTagEink.PIX_BLACK);
        styleSelected(btnColorWhite, selected == GeoTagEink.PIX_WHITE);
        styleSelected(btnColorRed, selected == GeoTagEink.PIX_RED);
    }

    private void styleSelected(MaterialButton btn, boolean selected) {
        btn.setAlpha(selected ? 1f : 0.55f);
    }

    private void ensurePermissionsAndScan() {
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            toast(getString(R.string.toast_no_ble));
            return;
        }
        if (bluetoothAdapter == null) {
            toast(getString(R.string.toast_no_adapter));
            return;
        }
        String[] needed = requiredPermissions();
        List<String> missing = new ArrayList<>();
        for (String p : needed) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                missing.add(p);
            }
        }
        if (!missing.isEmpty()) {
            permissionLauncher.launch(missing.toArray(new String[0]));
            return;
        }
        if (!bluetoothAdapter.isEnabled()) {
            enableBtLauncher.launch(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            return;
        }
        startScan();
    }

    @NonNull
    private String[] requiredPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return new String[]{
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
            };
        }
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    private void startScan() {
        showScanPanel();
        setBusy(true);
        setStatus(getString(R.string.status_scanning));
        scanner.start(12_000L);
        listDevices.postDelayed(() -> {
            if (!scanner.isScanning()) {
                setBusy(false);
                if (panelScan.getVisibility() == View.VISIBLE) {
                    setStatus(getString(R.string.status_scan_done, allDevices.size()));
                }
            }
        }, 12_500L);
    }

    private void applyDeviceFilter() {
        CharSequence q = etSearch != null ? etSearch.getText() : null;
        String query = q != null ? q.toString() : "";
        List<GeoTagBleScanner.DeviceItem> filtered = DeviceFuzzyFilter.filter(allDevices, query);
        deviceItems.clear();
        deviceItems.addAll(filtered);
        if (deviceAdapter != null) {
            deviceAdapter.notifyDataSetChanged();
        }
        if (tvFilterHint != null) {
            if (query.trim().isEmpty()) {
                tvFilterHint.setText(getString(R.string.filter_hint_all, allDevices.size()));
            } else {
                tvFilterHint.setText(getString(R.string.filter_hint_matched,
                        filtered.size(), allDevices.size(), query.trim()));
            }
        }
    }

    @SuppressLint("MissingPermission")
    private void connectDevice(GeoTagBleScanner.DeviceItem item) {
        scanner.stop();
        unlocked = false;
        setBusy(true);
        setStatus(getString(R.string.status_connecting, item.name));
        appendLog(getString(R.string.log_connect, item.address));
        transport.connect(item.device);
    }

    private void doUnlock() {
        if (client == null || !transport.isConnected()) {
            toast(getString(R.string.toast_not_connected));
            return;
        }
        if (busy) {
            return;
        }
        CharSequence pinCs = etPin.getText();
        String pin = pinCs != null ? pinCs.toString().trim() : "";
        setBusy(true);
        appendLog(getString(R.string.log_unlock));
        worker.execute(() -> {
            try {
                client.unlock(pin);
                unlocked = true;
                runOnUiThread(() -> {
                    setBusy(false);
                    setStatus(getString(R.string.status_unlocked));
                    toast(getString(R.string.toast_unlock_ok));
                });
            } catch (Exception e) {
                unlocked = false;
                runOnUiThread(() -> {
                    setBusy(false);
                    setStatus(getString(R.string.status_unlock_fail, String.valueOf(e.getMessage())));
                    appendLog(getString(R.string.log_err, String.valueOf(e.getMessage())));
                    toast(getString(R.string.toast_unlock_fail));
                });
            }
        });
    }

    private void doUpload() {
        if (client == null || !transport.isConnected()) {
            toast(getString(R.string.toast_not_connected));
            return;
        }
        if (busy) {
            return;
        }
        if (!unlocked) {
            toast(getString(R.string.toast_need_unlock));
            return;
        }
        byte[] frame = einkCanvas.encodeFrame();
        setBusy(true);
        appendLog(getString(R.string.log_upload_start, frame.length));
        worker.execute(() -> {
            try {
                try {
                    transport.requestMtu(128);
                } catch (Exception ignored) {
                }
                GeoTagEink.EinkHostClient uploader =
                        new GeoTagEink.EinkHostClient(transport, transport.suggestedPayload());
                uploader.setProgressListener(msg -> runOnUiThread(() -> appendLog(msg)));
                client = uploader;
                uploader.uploadAndWaitRefresh(frame);
                runOnUiThread(() -> {
                    setBusy(false);
                    setStatus(getString(R.string.status_upload_ok));
                    toast(getString(R.string.toast_upload_ok));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    setStatus(getString(R.string.status_upload_fail, String.valueOf(e.getMessage())));
                    appendLog(getString(R.string.log_err, String.valueOf(e.getMessage())));
                    toast(getString(R.string.toast_upload_fail));
                });
            }
        });
    }

    private void showScanPanel() {
        panelScan.setVisibility(View.VISIBLE);
        panelEditor.setVisibility(View.GONE);
    }

    private void showEditorPanel() {
        panelScan.setVisibility(View.GONE);
        panelEditor.setVisibility(View.VISIBLE);
        tvLog.setText("");
    }

    private void setBusy(boolean value) {
        busy = value;
        progress.setVisibility(value ? View.VISIBLE : View.GONE);
        btnScan.setEnabled(!value);
        btnUnlock.setEnabled(!value);
        btnUpload.setEnabled(!value);
        listDevices.setEnabled(!value);
    }

    private void setStatus(String s) {
        tvStatus.setText(s);
    }

    private void appendLog(String line) {
        CharSequence old = tvLog.getText();
        String next = (old == null || old.length() == 0) ? line : old + "\n" + line;
        // 限制长度
        if (next.length() > 4000) {
            next = next.substring(next.length() - 3500);
        }
        tvLog.setText(next);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        scanner.stop();
        transport.disconnect();
        worker.shutdownNow();
        super.onDestroy();
    }
}
