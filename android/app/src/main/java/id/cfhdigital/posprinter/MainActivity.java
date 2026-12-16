package id.cfhdigital.posprinter;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.net.Uri;
import androidx.core.content.FileProvider;
import java.io.File;
import android.content.pm.ActivityInfo;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.ValueCallback;
import android.webkit.WebSettings;
import android.webkit.CookieManager;
import android.widget.Toast;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int REQUEST_BT = 41;
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private WebView web;
    private ValueCallback<Uri[]> filePathCallback;
    private static final int REQUEST_FILE_CHOOSER = 42;
    private Uri cameraPhotoUri;
    private BluetoothAdapter adapter;
    private BluetoothSocket socket;
    private OutputStream output;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                try {
                    Intent galleryIntent = new Intent(Intent.ACTION_GET_CONTENT);
                    galleryIntent.addCategory(Intent.CATEGORY_OPENABLE);
                    galleryIntent.setType("image/*");

                    File cameraDir = new File(getCacheDir(), "camera");
                    if (!cameraDir.exists()) cameraDir.mkdirs();
                    File photoFile = new File(cameraDir, "cfh-photo-" + System.currentTimeMillis() + ".jpg");
                    cameraPhotoUri = FileProvider.getUriForFile(MainActivity.this,
                            getPackageName() + ".fileprovider", photoFile);

                    Intent cameraIntent = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
                    cameraIntent.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, cameraPhotoUri);
                    cameraIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

                    Intent chooser = Intent.createChooser(galleryIntent, "Pilih foto produk");
                    chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cameraIntent});
                    startActivityForResult(chooser, REQUEST_FILE_CHOOSER);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    cameraPhotoUri = null;
                    Toast.makeText(MainActivity.this, "Tidak dapat membuka kamera/galeri: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    return false;
                }
            }
        });
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new PrinterBridge(), "AndroidPrinter");
        adapter = BluetoothAdapter.getDefaultAdapter();
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQUEST_BT);
        }
        web.loadUrl("https://cfh-digital-pos.cfhdigitalind.workers.dev/");
    }

    private void callback(String js) {
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }
    private boolean connected() { return socket != null && socket.isConnected() && output != null; }

    private class PrinterBridge {
        @JavascriptInterface public void setLandscape(boolean enabled) {
            runOnUiThread(() -> setRequestedOrientation(enabled ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED));
        }
        @JavascriptInterface public boolean isConnected() { return connected(); }
        @JavascriptInterface public void choosePrinter() {
            runOnUiThread(() -> {
                if (adapter == null) { toast("Perangkat tidak mendukung Bluetooth"); return; }
                if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQUEST_BT);
                    callback("window.onPrinterConnectionResult&&window.onPrinterConnectionResult(false,'Izin Bluetooth diperlukan')");
                    return;
                }
                if (!adapter.isEnabled()) { toast("Aktifkan Bluetooth smartphone terlebih dahulu"); return; }
                try {
                    Set<BluetoothDevice> paired = adapter.getBondedDevices();
                    ArrayList<BluetoothDevice> devices = new ArrayList<>(paired);
                    if (devices.isEmpty()) { toast("Pairing printer terlebih dahulu melalui Pengaturan Bluetooth Android"); return; }
                    String[] labels = new String[devices.size()];
                    for (int i=0;i<devices.size();i++) labels[i] = devices.get(i).getName() + " (" + devices.get(i).getAddress() + ")";
                    new AlertDialog.Builder(MainActivity.this).setTitle("Pilih Printer Bluetooth").setItems(labels, (d, which) -> connect(devices.get(which))).setNegativeButton("Batal", null).show();
                } catch (SecurityException e) { toast("Izin Bluetooth belum diberikan"); }
            });
        }
        @JavascriptInterface public void printBase64(String data) {
            worker.execute(() -> {
                try {
                    if (!connected()) throw new Exception("Printer belum terhubung");
                    byte[] bytes = android.util.Base64.decode(data, android.util.Base64.DEFAULT);
                    output.write(bytes); output.flush();
                    callback("window.onPrinterPrintResult&&window.onPrinterPrintResult(true,'Struk terkirim ke printer')");
                } catch (Exception e) {
                    callback("window.onPrinterPrintResult&&window.onPrinterPrintResult(false,'Gagal mencetak: " + e.getMessage().replace("'","") + "')");
                }
            });
        }
    }

    private void connect(BluetoothDevice device) {
        worker.execute(() -> {
            try {
                if (socket != null) try { socket.close(); } catch (Exception ignored) {}
                socket = device.createRfcommSocketToServiceRecord(SPP);
                adapter.cancelDiscovery();
                socket.connect();
                output = socket.getOutputStream();
                callback("window.onPrinterConnectionResult&&window.onPrinterConnectionResult(true,'Printer tersambung: " + device.getName().replace("'","") + "')");
            } catch (Exception e) {
                try { if (socket != null) socket.close(); } catch (Exception ignored) {}
                socket = null; output = null;
                callback("window.onPrinterConnectionResult&&window.onPrinterConnectionResult(false,'Tidak dapat terhubung. Pastikan printer mendukung Bluetooth Classic SPP dan sudah dipasangkan.')");
            }
        });
    }
    private void toast(String msg) { Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); }
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_FILE_CHOOSER) {
            if (filePathCallback != null) {
                Uri[] results = null;
                if (resultCode == RESULT_OK && cameraPhotoUri != null) {
                    File photo = new File(getCacheDir(), "camera");
                    // The camera writes the full-resolution image to the FileProvider URI.
                    String path = cameraPhotoUri.toString();
                    if (path.startsWith("content://")) results = new Uri[]{cameraPhotoUri};
                }
                if (results == null && resultCode == RESULT_OK) {
                    results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
                cameraPhotoUri = null;
            }
        }
    }
    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
    @Override protected void onDestroy() { super.onDestroy(); try { if (socket != null) socket.close(); } catch (Exception ignored) {} worker.shutdown(); }
}
