package com.apkforge.stub;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class StubWebActivity extends Activity {

    private static final String LOCAL_HOST = "xdaistudio.local";

    private WebView webView;
    private ProgressBar progressBar;
    private LinearLayout splashView;
    private ValueCallback<Uri[]> fileUploadCallback;
    private final Map<String, String> assetPathIndex = new HashMap<>();
    private final Set<String> exactAssetPaths = new HashSet<>();

    private String sourceType = "WEB_URL";
    private String entryUrl = "https://example.com";
    private String appName = "XD AI App";
    private String accentHex = "#00D084";
    private String splashBgHex = "#0B111E";
    private String splashTagline = "Powered by XD AI Studio";
    private int splashDurationMs = 900;
    private boolean enableSplash = true;
    private boolean enableOffline = true;
    private String offlineMessage = "You appear to be offline.";
    private boolean jsEnabled = true;
    private boolean domStorageEnabled = true;
    private boolean zoomEnabled = false;
    private boolean allowFileAccess = true;
    private boolean openExternalInBrowser = true;
    private boolean fullscreenMode = false;
    private boolean showProgressBar = true;
    private boolean permLocation = false;
    private boolean permCamera = false;
    private boolean permMicrophone = false;
    private boolean permNotifications = false;
    private String customUserAgent = "";
    private String customJs = "";
    private boolean pullToRefresh = false;
    private String deepLinkScheme = "";
    private boolean enableShareTarget = false;
    private String pendingSharedText = null;
    private float pullStartY = -1f;
    private boolean pullArmed = false;

    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final int RUNTIME_PERM_REQUEST = 1002;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        loadConfig();
        requestConfiguredPermissions();

        if (fullscreenMode) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                getWindow().setDecorFitsSystemWindows(false);
                WindowInsetsController controller = getWindow().getInsetsController();
                if (controller != null) {
                    controller.hide(WindowInsets.Type.systemBars());
                    controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    );
                }
            } else {
                getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN |
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                );
            }
        }

        if (!"WEB_URL".equals(sourceType)) {
            indexAssets("www");
            entryUrl = "https://" + LOCAL_HOST + "/index.html";
        }

        FrameLayout container = new FrameLayout(this);
        try {
            container.setBackgroundColor(Color.parseColor(splashBgHex));
        } catch (Exception e) {
            container.setBackgroundColor(Color.parseColor("#0B111E"));
        }

        if (!fullscreenMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
            container.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                        v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
                    } else {
                        v.setPadding(
                            insets.getSystemWindowInsetLeft(),
                            insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight(),
                            insets.getSystemWindowInsetBottom()
                        );
                    }
                    return insets;
                }
            });
        }

        LinearLayout rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        rootLayout.addView(
            progressBar,
            new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 6)
        );

        webView = new WebView(this);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(jsEnabled);
        ws.setDomStorageEnabled(domStorageEnabled);
        ws.setDatabaseEnabled(true);
        ws.setSupportZoom(zoomEnabled);
        ws.setBuiltInZoomControls(zoomEnabled);
        ws.setDisplayZoomControls(false);
        ws.setAllowFileAccess(allowFileAccess);
        ws.setAllowContentAccess(true);
        ws.setAllowFileAccessFromFileURLs(true);
        ws.setAllowUniversalAccessFromFileURLs(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setGeolocationEnabled(permLocation);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        if (customUserAgent != null && !customUserAgent.isEmpty()) {
            ws.setUserAgentString(customUserAgent);
        }

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri url = request != null ? request.getUrl() : null;
                if (url == null || !LOCAL_HOST.equalsIgnoreCase(url.getHost())) {
                    return null;
                }
                return serveLocalAsset(url);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri target = request.getUrl();
                if (target == null) return false;
                if (LOCAL_HOST.equalsIgnoreCase(target.getHost())) {
                    return false;
                }
                String scheme = target.getScheme() == null ? "" : target.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme) || "file".equals(scheme) || "blob".equals(scheme) || "data".equals(scheme)) {
                    if (openExternalInBrowser && "WEB_URL".equals(sourceType)) {
                        String homeHost = Uri.parse(entryUrl).getHost();
                        if (homeHost != null && target.getHost() != null && !target.getHost().equals(homeHost)) {
                            startActivity(new Intent(Intent.ACTION_VIEW, target));
                            return true;
                        }
                    }
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, target));
                } catch (Exception ignored) {}
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (progressBar != null) progressBar.setVisibility(View.GONE);
                if (customJs != null && !customJs.isEmpty()) {
                    view.evaluateJavascript(customJs, null);
                }
                injectSharedText();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame() && enableOffline && "WEB_URL".equals(sourceType)) {
                    String html = "<html><body style='background:#0b111e;color:#f1f5f9;font-family:sans-serif;display:flex;height:100vh;align-items:center;justify-content:center;text-align:center;padding:24px;'><div><h2 style='color:" + accentHex + "'>Offline</h2><p>" + escapeHtml(offlineMessage) + "</p><button onclick='location.reload()' style='background:" + accentHex + ";color:#002114;border:none;padding:12px 24px;border-radius:10px;font-weight:bold;margin-top:12px;'>Retry</button></div></body></html>";
                    view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (progressBar != null && showProgressBar) {
                    progressBar.setProgress(newProgress);
                    progressBar.setVisibility(newProgress > 0 && newProgress < 100 ? View.VISIBLE : View.GONE);
                }
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                callback.invoke(origin, permLocation, false);
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                if (request == null) return;
                List<String> granted = new ArrayList<>();
                for (String resource : request.getResources()) {
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                            && permCamera
                            && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        granted.add(resource);
                    } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                            && permMicrophone
                            && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        granted.add(resource);
                    }
                }
                if (granted.isEmpty()) {
                    request.deny();
                } else {
                    request.grant(granted.toArray(new String[0]));
                }
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (fileUploadCallback != null) fileUploadCallback.onReceiveValue(null);
                fileUploadCallback = filePathCallback;
                try {
                    Intent intent = fileChooserParams.createIntent();
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                    return true;
                } catch (Exception e) {
                    fileUploadCallback = null;
                    return false;
                }
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimeType, long contentLength) {
                try {
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                    req.setMimeType(mimeType);
                    req.addRequestHeader("User-Agent", userAgent);
                    String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
                    req.setTitle(fileName);
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                    DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    if (dm != null) dm.enqueue(req);
                    Toast.makeText(StubWebActivity.this, "Downloading " + fileName, Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Exception ignored) {}
                }
            }
        });

        rootLayout.addView(
            webView,
            new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        );
        container.addView(rootLayout);

        if (enableSplash) {
            splashView = new LinearLayout(this);
            splashView.setOrientation(LinearLayout.VERTICAL);
            splashView.setGravity(Gravity.CENTER);
            try {
                splashView.setBackgroundColor(Color.parseColor(splashBgHex));
            } catch (Exception e) {
                splashView.setBackgroundColor(Color.parseColor("#0B111E"));
            }

            TextView titleTv = new TextView(this);
            titleTv.setText(appName);
            titleTv.setTextSize(26f);
            titleTv.setTextColor(Color.WHITE);
            titleTv.setGravity(Gravity.CENTER);
            splashView.addView(titleTv);

            TextView tagTv = new TextView(this);
            tagTv.setText(splashTagline);
            tagTv.setTextSize(14f);
            try {
                tagTv.setTextColor(Color.parseColor(accentHex));
            } catch (Exception e) {
                tagTv.setTextColor(Color.parseColor("#00D084"));
            }
            tagTv.setGravity(Gravity.CENTER);
            tagTv.setPadding(0, 16, 0, 0);
            splashView.addView(tagTv);

            container.addView(splashView);
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (splashView != null) {
                        splashView.animate().alpha(0f).setDuration(250).withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                splashView.setVisibility(View.GONE);
                            }
                        }).start();
                    }
                }
            }, splashDurationMs);
        }

        if (pullToRefresh) {
            setupPullToRefresh();
        }

        setContentView(container);
        handleIncomingIntent(getIntent(), true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent, false);
    }

    /**
     * Deep link (scheme://open?url=<encoded>) and share-target handling,
     * matching the cloud-generated shell. On the initial launch this also
     * performs the first page load.
     */
    private void handleIncomingIntent(Intent incoming, boolean initial) {
        if (incoming != null && enableShareTarget
                && Intent.ACTION_SEND.equals(incoming.getAction())
                && "text/plain".equals(incoming.getType())) {
            String shared = incoming.getStringExtra(Intent.EXTRA_TEXT);
            shared = shared == null ? "" : shared.trim();
            if (shared.startsWith("http://") || shared.startsWith("https://")) {
                webView.loadUrl(shared);
                return;
            }
            if (!shared.isEmpty()) {
                pendingSharedText = shared;
                if (initial) {
                    webView.loadUrl(entryUrl);
                } else {
                    injectSharedText();
                }
                return;
            }
        }
        Uri data = incoming == null ? null : incoming.getData();
        if (data != null && !deepLinkScheme.isEmpty()
                && deepLinkScheme.equals(data.getScheme())) {
            String target = data.getQueryParameter("url");
            if (target != null && isSafeTargetUrl(target.trim())) {
                webView.loadUrl(target.trim());
                return;
            }
            String path = data.getPath() == null ? "" : data.getPath().replaceAll("^/+|/+$", "");
            if (!path.isEmpty() && !"open".equals(path)) {
                String base = "WEB_URL".equals(sourceType)
                    ? entryUrl.replaceAll("/+$", "")
                    : "https://" + LOCAL_HOST;
                String query = data.getQuery() == null ? "" : "?" + data.getQuery();
                webView.loadUrl(base + "/" + path + query);
                return;
            }
        }
        if (initial) {
            webView.loadUrl(entryUrl);
        }
    }

    private boolean isSafeTargetUrl(String url) {
        return url.startsWith("http://") || url.startsWith("https://")
            || url.startsWith("file://");
    }

    private void injectSharedText() {
        if (pendingSharedText == null || webView == null) return;
        String quoted = JSONObject.quote(pendingSharedText);
        webView.evaluateJavascript(
            "window.__xdSharedText=" + quoted
                + ";window.dispatchEvent(new CustomEvent('xd-shared-text',{detail:" + quoted + "}));",
            null
        );
        pendingSharedText = null;
    }

    /**
     * Minimal pull-to-refresh without external dependencies: a downward
     * pull starting at the top of the page arms a reload on release, with
     * the top progress bar as the visual cue. Touches are never consumed,
     * so normal scrolling/clicking is unaffected.
     */
    private void setupPullToRefresh() {
        final float thresholdPx = 72f * getResources().getDisplayMetrics().density;
        webView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        pullStartY = webView.getScrollY() == 0 ? event.getY() : -1f;
                        pullArmed = false;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (pullStartY >= 0f && webView.getScrollY() == 0) {
                            float dy = event.getY() - pullStartY;
                            if (dy > thresholdPx / 2f && progressBar != null) {
                                progressBar.setProgress(
                                    (int) Math.min(100f, dy / thresholdPx * 100f));
                                progressBar.setVisibility(View.VISIBLE);
                            }
                            pullArmed = dy > thresholdPx;
                        } else {
                            pullArmed = false;
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (pullArmed && event.getActionMasked() == MotionEvent.ACTION_UP) {
                            if (progressBar != null) {
                                progressBar.setProgress(100);
                            }
                            webView.reload();
                        } else if (progressBar != null && !showProgressBar) {
                            progressBar.setVisibility(View.GONE);
                        }
                        pullStartY = -1f;
                        pullArmed = false;
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    private void indexAssets(String dir) {
        try {
            String[] children = getAssets().list(dir);
            if (children == null || children.length == 0) {
                if (dir.startsWith("www/")) {
                    String rel = dir.substring(4);
                    exactAssetPaths.add(rel);
                    assetPathIndex.put(rel.toLowerCase(Locale.US), rel);
                }
                return;
            }
            for (String child : children) {
                indexAssets(dir + "/" + child);
            }
        } catch (IOException ignored) {}
    }

    private WebResourceResponse serveLocalAsset(Uri url) {
        String rawPath = url.getPath();
        if (rawPath == null) rawPath = "/";
        try {
            rawPath = URLDecoder.decode(rawPath, "UTF-8");
        } catch (Exception ignored) {}
        while (rawPath.startsWith("/")) rawPath = rawPath.substring(1);
        if (rawPath.isEmpty()) rawPath = "index.html";

        String resolved = null;
        if (exactAssetPaths.contains(rawPath)) {
            resolved = rawPath;
        } else {
            String lowerMatch = assetPathIndex.get(rawPath.toLowerCase(Locale.US));
            if (lowerMatch != null) {
                resolved = lowerMatch;
            } else {
                String lastSeg = rawPath.contains("/") ? rawPath.substring(rawPath.lastIndexOf('/') + 1) : rawPath;
                if (!lastSeg.contains(".")) {
                    resolved = "index.html";
                }
            }
        }

        Map<String, String> headers = new HashMap<>();
        headers.put("Access-Control-Allow-Origin", "*");
        headers.put("Cache-Control", "no-cache");

        if (resolved == null) {
            return new WebResourceResponse(
                "text/plain",
                "UTF-8",
                404,
                "Not Found",
                headers,
                new ByteArrayInputStream(new byte[0])
            );
        }

        byte[] data = readAssetBytes("www/" + resolved);
        if (data == null) {
            return new WebResourceResponse(
                "text/plain",
                "UTF-8",
                404,
                "Not Found",
                headers,
                new ByteArrayInputStream(new byte[0])
            );
        }

        String mime = guessMime(resolved);
        String encoding = isTextMime(mime) ? "UTF-8" : null;
        return new WebResourceResponse(
            mime,
            encoding,
            200,
            "OK",
            headers,
            new ByteArrayInputStream(data)
        );
    }

    private byte[] readAssetBytes(String path) {
        try (InputStream is = getAssets().open(path)) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
            return baos.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    private String guessMime(String path) {
        String lower = path.toLowerCase(Locale.US);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html";
        if (lower.endsWith(".js") || lower.endsWith(".mjs") || lower.endsWith(".cjs")) return "application/javascript";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".json") || lower.endsWith(".webmanifest")) return "application/json";
        if (lower.endsWith(".ts") || lower.endsWith(".tsx") || lower.endsWith(".jsx")) return "text/plain";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".ico")) return "image/x-icon";
        if (lower.endsWith(".woff2")) return "font/woff2";
        if (lower.endsWith(".woff")) return "font/woff";
        if (lower.endsWith(".ttf")) return "font/ttf";
        if (lower.endsWith(".wasm")) return "application/wasm";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".wav")) return "audio/wav";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".txt")) return "text/plain";
        return "application/octet-stream";
    }

    private boolean isTextMime(String mime) {
        return mime.startsWith("text/") ||
            "application/javascript".equals(mime) ||
            "application/json".equals(mime) ||
            "image/svg+xml".equals(mime);
    }

    private void requestConfiguredPermissions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        List<String> needed = new ArrayList<>();
        if (permLocation) needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (permCamera) needed.add(Manifest.permission.CAMERA);
        if (permMicrophone) needed.add(Manifest.permission.RECORD_AUDIO);
        if (permNotifications && Build.VERSION.SDK_INT >= 33) {
            needed.add("android.permission.POST_NOTIFICATIONS");
        }
        List<String> missing = new ArrayList<>();
        for (String perm : needed) {
            if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
                missing.add(perm);
            }
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), RUNTIME_PERM_REQUEST);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQUEST && fileUploadCallback != null) {
            Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            fileUploadCallback.onReceiveValue(results);
            fileUploadCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    private void loadConfig() {
        try {
            InputStream is = getAssets().open("apkforge_config.json");
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
            is.close();
            JSONObject obj = new JSONObject(baos.toString("UTF-8"));
            appName = obj.optString("appName", appName);
            sourceType = obj.optString("sourceType", sourceType);
            entryUrl = obj.optString("websiteUrl", entryUrl);
            if ("WEB_URL".equals(sourceType) && !entryUrl.startsWith("http://") && !entryUrl.startsWith("https://")) {
                entryUrl = "https://" + entryUrl;
            }
            accentHex = obj.optString("accentHex", accentHex);
            splashBgHex = obj.optString("splashBgHex", splashBgHex);
            splashTagline = obj.optString("splashTagline", splashTagline);
            splashDurationMs = obj.optInt("splashDurationMs", splashDurationMs);
            enableSplash = obj.optBoolean("enableSplashScreen", enableSplash);
            enableOffline = obj.optBoolean("enableOfflinePage", enableOffline);
            offlineMessage = obj.optString("offlineMessage", offlineMessage);
            jsEnabled = obj.optBoolean("jsEnabled", jsEnabled);
            domStorageEnabled = obj.optBoolean("domStorageEnabled", domStorageEnabled);
            zoomEnabled = obj.optBoolean("zoomEnabled", zoomEnabled);
            allowFileAccess = obj.optBoolean("allowFileAccess", allowFileAccess);
            openExternalInBrowser = obj.optBoolean("openExternalInBrowser", openExternalInBrowser);
            fullscreenMode = obj.optBoolean("fullscreenMode", fullscreenMode);
            showProgressBar = obj.optBoolean("showProgressBar", showProgressBar);
            permLocation = obj.optBoolean("permLocation", permLocation);
            permCamera = obj.optBoolean("permCamera", permCamera);
            permMicrophone = obj.optBoolean("permMicrophone", permMicrophone);
            permNotifications = obj.optBoolean("permNotifications", permNotifications);
            customUserAgent = obj.optString("customUserAgent", "");
            customJs = obj.optString("customJsInjection", "");
            pullToRefresh = obj.optBoolean("pullToRefresh", pullToRefresh);
            deepLinkScheme = sanitizeScheme(obj.optString("deepLinkScheme", ""));
            enableShareTarget = obj.optBoolean("enableShareTarget", enableShareTarget);

            String orientation = obj.optString("orientation", "AUTO");
            if ("PORTRAIT".equals(orientation)) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            } else if ("LANDSCAPE".equals(orientation)) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            }
        } catch (Exception ignored) {}
    }

    private static String sanitizeScheme(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim().toLowerCase(Locale.US);
        if (cleaned.endsWith("://")) cleaned = cleaned.substring(0, cleaned.length() - 3);
        if (cleaned.endsWith(":")) cleaned = cleaned.substring(0, cleaned.length() - 1);
        return cleaned.matches("[a-z][a-z0-9+.-]*") ? cleaned : "";
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
