package com.trazo.app;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewClientCompat;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Contenedor nativo de Trazo. La interfaz completa vive en assets/www/index.html y
 * funciona sin conexión. Este código añade lo que un WebView no hace por sí solo:
 * elegir imágenes, guardar archivos en Descargas, compartir e imprimir el PDF.
 */
public class MainActivity extends AppCompatActivity {
    private static final String START_URL = "https://appassets.androidplatform.net/assets/www/index.html";
    private WebView web;
    private ValueCallback<Uri[]> pendingChooser;
    private Uri pendingShared;

    private final ActivityResultLauncher<Intent> chooser = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (pendingChooser == null) return;
                Uri[] uris = WebChromeClient.FileChooserParams.parseResult(result.getResultCode(), result.getData());
                pendingChooser.onReceiveValue(uris);
                pendingChooser = null;
            });

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setTextZoom(100); // las medidas de la interfaz no dependen del tamaño de letra del sistema

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();
        web.setWebViewClient(new WebViewClientCompat() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }
            @Override
            public void onPageFinished(WebView view, String url) {
                if (pendingShared != null) { deliverSharedImage(pendingShared); pendingShared = null; }
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (pendingChooser != null) pendingChooser.onReceiveValue(null);
                pendingChooser = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("image/*");
                try { chooser.launch(Intent.createChooser(i, "Elegir imagen")); }
                catch (Exception e) { pendingChooser = null; return false; }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "TrazoAndroid");

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                web.evaluateJavascript("window.__trazoBack ? window.__trazoBack() : false", value -> {
                    if (!"true".equals(value)) finish();
                });
            }
        });

        handleIntent(getIntent());
        if (savedInstanceState == null) web.loadUrl(START_URL); else web.restoreState(savedInstanceState);
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); handleIntent(intent); }

    private void handleIntent(Intent intent) {
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())) {
            Uri u = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) { if (web.getUrl() != null) deliverSharedImage(u); else pendingShared = u; }
        }
    }

    /** Envía a la interfaz una imagen compartida desde otra app. */
    private void deliverSharedImage(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            String b64 = Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
            String mime = getContentResolver().getType(uri);
            web.evaluateJavascript("window.__trazoOpenImage && window.__trazoOpenImage('" + b64 + "','" + (mime == null ? "image/jpeg" : mime) + "')", null);
        } catch (Exception ignored) { }
    }

    private File writeCache(String name, byte[] data) throws Exception {
        File dir = new File(getCacheDir(), "exports");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File f = new File(dir, name);
        try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(data); }
        return f;
    }

    private class Bridge {
        /** Guarda en Descargas/Trazo. Devuelve el mensaje que verá el usuario. */
        @JavascriptInterface
        public String saveFile(String name, String mime, String b64) {
            byte[] data = Base64.decode(b64, Base64.DEFAULT);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentResolver cr = getContentResolver();
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Trazo");
                    Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) throw new Exception("MediaStore");
                    try (OutputStream o = cr.openOutputStream(uri)) { o.write(data); }
                    return "Guardado en Descargas/Trazo: " + name;
                } else {
                    File dir = new File(getExternalFilesDir(null), "Trazo");
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                    File f = new File(dir, name);
                    try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(data); }
                    runOnUiThread(() -> share(f, mime));
                    return "Archivo listo: " + name;
                }
            } catch (Exception e) {
                return "No se pudo guardar: " + e.getMessage();
            }
        }

        @JavascriptInterface
        public void shareFile(String name, String mime, String b64) {
            try {
                File f = writeCache(name, Base64.decode(b64, Base64.DEFAULT));
                runOnUiThread(() -> share(f, mime));
            } catch (Exception ignored) { }
        }

        /** Imprime el PDF tal cual (con su tamaño físico) mediante el sistema de impresión de Android. */
        @JavascriptInterface
        public void printPdf(String name, String b64) {
            try {
                final File f = writeCache("imprimir.pdf", Base64.decode(b64, Base64.DEFAULT));
                runOnUiThread(() -> {
                    PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                    PrintAttributes attrs = new PrintAttributes.Builder()
                            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                            .setColorMode(PrintAttributes.COLOR_MODE_COLOR).build();
                    pm.print(name, new PdfAdapter(f, name), attrs);
                });
            } catch (Exception ignored) { }
        }
    }

    private void share(File f, String mime) {
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Compartir"));
    }

    private static class PdfAdapter extends PrintDocumentAdapter {
        private final File file; private final String name;
        PdfAdapter(File f, String n) { file = f; name = n; }
        @Override
        public void onLayout(PrintAttributes o, PrintAttributes n, CancellationSignal c, LayoutResultCallback cb, Bundle extras) {
            if (c.isCanceled()) { cb.onLayoutCancelled(); return; }
            cb.onLayoutFinished(new PrintDocumentInfo.Builder(name + ".pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true);
        }
        @Override
        public void onWrite(PageRange[] pages, ParcelFileDescriptor dest, CancellationSignal c, WriteResultCallback cb) {
            try (InputStream in = new FileInputStream(file); OutputStream out = new FileOutputStream(dest.getFileDescriptor())) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) { if (c.isCanceled()) { cb.onWriteCancelled(); return; } out.write(buf, 0, n); }
                cb.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
            } catch (Exception e) { cb.onWriteFailed(e.getMessage()); }
        }
    }
}
