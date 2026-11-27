package com.filmviewer.scpanel;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final String PREFS_NAME = "sc_panel_prefs";
    private static final String KEY_SERVER_URL = "server_url";
    private static final String DEFAULT_URL = "http://192.168.1.50:9876";

    private FrameLayout rootLayout;
    private WebView webView;
    private LinearLayout setupOverlay;
    private LinearLayout errorOverlay;
    private TextView errorDetailText;
    private EditText urlInput;

    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.parseColor("#070A12"));
        window.setNavigationBarColor(Color.parseColor("#070A12"));

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.parseColor("#070A12"));
        rootLayout.setFitsSystemWindows(true);

        buildWebView();
        buildSetupOverlay();
        buildErrorOverlay();

        rootLayout.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootLayout.addView(setupOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootLayout.addView(errorOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(rootLayout);

        String savedUrl = getPrefs().getString(KEY_SERVER_URL, "");
        if (savedUrl == null || savedUrl.trim().isEmpty()) {
            showSetup(DEFAULT_URL);
        } else {
            loadServer(savedUrl);
        }
    }

    private SharedPreferences getPrefs() {
        return getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void buildWebView() {
        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#070A12"));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setAllowFileAccess(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        }

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cm.setAcceptThirdPartyCookies(webView, true);
        }

        webView.addJavascriptInterface(new NativeBridge(), "SCPanelApp");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                CookieManager.getInstance().flush();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && request.isForMainFrame()) {
                    String desc = (error != null && error.getDescription() != null)
                            ? error.getDescription().toString()
                            : "Server non raggiungibile";
                    showError("Impossibile connettersi a " + getSavedUrl() + "\n(" + desc + ")");
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    onHideCustomView();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                customView.setBackgroundColor(Color.BLACK);
                rootLayout.addView(customView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                webView.setVisibility(View.GONE);
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                enterImmersiveMode();
            }

            @Override
            public void onHideCustomView() {
                if (customView == null) return;
                rootLayout.removeView(customView);
                customView = null;
                if (customViewCallback != null) {
                    customViewCallback.onCustomViewHidden();
                    customViewCallback = null;
                }
                webView.setVisibility(View.VISIBLE);
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                exitImmersiveMode();
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimetype, long contentLength) {
                try {
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                    req.setMimeType(mimetype);
                    String cookies = CookieManager.getInstance().getCookie(url);
                    if (cookies != null) req.addRequestHeader("Cookie", cookies);
                    req.addRequestHeader("User-Agent", userAgent);
                    req.setTitle(URLUtil.guessFileName(url, contentDisposition, mimetype));
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                            URLUtil.guessFileName(url, contentDisposition, mimetype));
                    DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    if (dm != null) {
                        dm.enqueue(req);
                        Toast.makeText(MainActivity.this, "Download avviato...", Toast.LENGTH_SHORT).show();
                    }
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Errore download", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void buildSetupOverlay() {
        setupOverlay = new LinearLayout(this);
        setupOverlay.setOrientation(LinearLayout.VERTICAL);
        setupOverlay.setGravity(Gravity.CENTER);
        setupOverlay.setBackgroundColor(Color.parseColor("#070A12"));
        setupOverlay.setPadding(dp(24), dp(24), dp(24), dp(24));
        setupOverlay.setVisibility(View.GONE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(24), dp(22), dp(24));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#10151F"));
        cardBg.setCornerRadius(dp(16));
        cardBg.setStroke(dp(1), Color.parseColor("#253047"));
        card.setBackground(cardBg);

        TextView title = new TextView(this);
        title.setText("SC PANEL");
        title.setTextColor(Color.parseColor("#E8ECF5"));
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Inserisci l'indirizzo IP o URL del tuo server FilmViewer nella rete locale:");
        sub.setTextColor(Color.parseColor("#A3ADC2"));
        sub.setTextSize(13.5f);
        sub.setPadding(0, dp(8), 0, dp(16));
        card.addView(sub);

        urlInput = new EditText(this);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setTextColor(Color.parseColor("#FFFFFF"));
        urlInput.setHintTextColor(Color.parseColor("#94A3C4"));
        urlInput.setHighlightColor(Color.parseColor("#663D6BF5"));
        urlInput.setTextSize(16f);
        urlInput.setHint(DEFAULT_URL);
        urlInput.setSingleLine(true);
        urlInput.setPadding(dp(14), dp(13), dp(14), dp(13));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            GradientDrawable cursor = new GradientDrawable();
            cursor.setColor(Color.WHITE);
            cursor.setSize(dp(2), dp(22));
            urlInput.setTextCursorDrawable(cursor);
        }
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.parseColor("#131B2B"));
        inputBg.setCornerRadius(dp(10));
        inputBg.setStroke(dp(1), Color.parseColor("#4B5E86"));
        urlInput.setBackground(inputBg);
        card.addView(urlInput);

        Button connectBtn = createStyledButton("Connetti", "#3D6BF5", "#FFFFFF");
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = dp(16);
        connectBtn.setLayoutParams(btnLp);
        connectBtn.setOnClickListener(v -> {
            String raw = urlInput.getText().toString().trim();
            if (raw.isEmpty()) raw = DEFAULT_URL;
            if (!raw.startsWith("http://") && !raw.startsWith("https://")) {
                raw = "http://" + raw;
            }
            while (raw.endsWith("/")) raw = raw.substring(0, raw.length() - 1);
            getPrefs().edit().putString(KEY_SERVER_URL, raw).apply();
            loadServer(raw);
        });
        card.addView(connectBtn);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        setupOverlay.addView(card, cardLp);
    }

    private void buildErrorOverlay() {
        errorOverlay = new LinearLayout(this);
        errorOverlay.setOrientation(LinearLayout.VERTICAL);
        errorOverlay.setGravity(Gravity.CENTER);
        errorOverlay.setBackgroundColor(Color.parseColor("#070A12"));
        errorOverlay.setPadding(dp(24), dp(24), dp(24), dp(24));
        errorOverlay.setVisibility(View.GONE);

        TextView title = new TextView(this);
        title.setText("Connessione non riuscita");
        title.setTextColor(Color.parseColor("#E8ECF5"));
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        errorOverlay.addView(title);

        errorDetailText = new TextView(this);
        errorDetailText.setTextColor(Color.parseColor("#A3ADC2"));
        errorDetailText.setTextSize(13);
        errorDetailText.setGravity(Gravity.CENTER);
        errorDetailText.setPadding(0, dp(10), 0, dp(20));
        errorOverlay.addView(errorDetailText);

        Button retryBtn = createStyledButton("Riprova", "#3D6BF5", "#FFFFFF");
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        retryBtn.setLayoutParams(lp1);
        retryBtn.setOnClickListener(v -> loadServer(getSavedUrl()));
        errorOverlay.addView(retryBtn);

        Button changeBtn = createStyledButton("Cambia indirizzo server", "#171D2B", "#E8ECF5");
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(10);
        changeBtn.setLayoutParams(lp2);
        changeBtn.setOnClickListener(v -> showSetup(getSavedUrl()));
        errorOverlay.addView(changeBtn);
    }

    private Button createStyledButton(String label, String bgHex, String textHex) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextSize(15);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setTextColor(Color.parseColor(textHex));
        btn.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(10));
        btn.setBackground(bg);
        return btn;
    }

    private String getSavedUrl() {
        String u = getPrefs().getString(KEY_SERVER_URL, DEFAULT_URL);
        return (u == null || u.trim().isEmpty()) ? DEFAULT_URL : u;
    }

    private void showSetup(String prefill) {
        errorOverlay.setVisibility(View.GONE);
        webView.setVisibility(View.GONE);
        setupOverlay.setVisibility(View.VISIBLE);
        urlInput.setText(prefill != null && !prefill.isEmpty() ? prefill : DEFAULT_URL);
        urlInput.setSelection(urlInput.getText().length());
    }

    private void showError(String message) {
        setupOverlay.setVisibility(View.GONE);
        webView.setVisibility(View.GONE);
        errorDetailText.setText(message);
        errorOverlay.setVisibility(View.VISIBLE);
    }

    private void loadServer(String url) {
        setupOverlay.setVisibility(View.GONE);
        errorOverlay.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        webView.loadUrl(url);
    }

    private void enterImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        );
    }

    private void exitImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            webView.getWebChromeClient().onHideCustomView();
            return;
        }
        if (webView.getVisibility() == View.VISIBLE && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }

    private class NativeBridge {
        @JavascriptInterface
        public void changeServer() {
            runOnUiThread(() -> showSetup(getSavedUrl()));
        }
    }
}
