package com.zhaofan.checkincenter;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public class MainActivity extends Activity {
    private static final String PREFS = "config";
    private static final String DEFAULT_REPO = "zhaofan128/auto-checkin";
    private static final int REQ_SITE_LOGIN = 1001;

    private WebView webView;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.parseColor("#070D18"));
        getWindow().setNavigationBarColor(Color.parseColor("#070D18"));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#070D18"));
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setUserAgentString(settings.getUserAgentString() + " CheckinCenter/1.0");

        webView.addJavascriptInterface(new Bridge(), "Bridge");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient());
        webView.loadUrl("file:///android_asset/index.html");
    }

    private String getRepo() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString("repo", DEFAULT_REPO);
    }

    private String getPat() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString("pat", "");
    }

    public class Bridge {
        @JavascriptInterface
        public String getConfig() {
            JSONObject out = new JSONObject();
            try {
                out.put("repo", getRepo());
                out.put("hasPat", !getPat().isEmpty());
                out.put("filesDir", getFilesDir().getAbsolutePath());
            } catch (JSONException ignored) {
            }
            return out.toString();
        }

        @JavascriptInterface
        public String saveConfig(String repo, String pat) {
            String cleanRepo = repo == null ? "" : repo.trim();
            if (cleanRepo.isEmpty()) {
                cleanRepo = DEFAULT_REPO;
            }
            SharedPreferences.Editor editor = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
            editor.putString("repo", cleanRepo);
            if (pat != null && !pat.trim().isEmpty()) {
                editor.putString("pat", pat.trim());
            }
            editor.apply();
            return getConfig();
        }

        @JavascriptInterface
        public String clearPat() {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("pat").apply();
            return getConfig();
        }

        @JavascriptInterface
        public void httpGetAsync(String url, String headersJson, String callbackId) {
            dispatchAsync("GET", url, headersJson, null, callbackId);
        }

        @JavascriptInterface
        public void httpPostAsync(String url, String headersJson, String body, String callbackId) {
            dispatchAsync("POST", url, headersJson, body, callbackId);
        }

        @JavascriptInterface
        public void httpPutAsync(String url, String headersJson, String body, String callbackId) {
            dispatchAsync("PUT", url, headersJson, body, callbackId);
        }

        @JavascriptInterface
        public void httpPatchAsync(String url, String headersJson, String body, String callbackId) {
            dispatchAsync("PATCH", url, headersJson, body, callbackId);
        }

        @JavascriptInterface
        public String decryptDeviceBundle(String bundleJson, String key) {
            JSONObject out = new JSONObject();
            try {
                JSONObject bundle = new JSONObject(bundleJson);
                byte[] salt = Base64.decode(bundle.getString("salt"), Base64.DEFAULT);
                byte[] iv = Base64.decode(bundle.getString("iv"), Base64.DEFAULT);
                byte[] tag = Base64.decode(bundle.getString("tag"), Base64.DEFAULT);
                byte[] data = Base64.decode(bundle.getString("data"), Base64.DEFAULT);
                byte[] cipherText = new byte[data.length + tag.length];
                System.arraycopy(data, 0, cipherText, 0, data.length);
                System.arraycopy(tag, 0, cipherText, data.length, tag.length);

                PBEKeySpec spec = new PBEKeySpec(key.toCharArray(), salt, 150000, 256);
                SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
                byte[] derived = factory.generateSecret(spec).getEncoded();
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(derived, "AES"),
                        new GCMParameterSpec(128, iv));
                byte[] plain = cipher.doFinal(cipherText);

                out.put("ok", true);
                out.put("data", new String(plain, StandardCharsets.UTF_8));
            } catch (Exception exc) {
                try {
                    out.put("ok", false);
                    out.put("error", exc.getClass().getSimpleName() + ": " + exc.getMessage());
                } catch (JSONException ignored) {
                }
            }
            return out.toString();
        }

        @JavascriptInterface
        public void runPhoneCheckin(String configJson, String callbackId) {
            new Thread(() -> {
                String result;
                try {
                    synchronized (MainActivity.class) {
                        if (!Python.isStarted()) {
                            Python.start(new AndroidPlatform(getApplicationContext()));
                        }
                    }
                    PyObject module = Python.getInstance().getModule("mobile_entry");
                    result = module.callAttr("run", configJson).toString();
                } catch (Throwable exc) {
                    try {
                        JSONObject out = new JSONObject();
                        out.put("ok", false);
                        out.put("error", exc.getClass().getSimpleName() + ": " + exc.getMessage());
                        result = out.toString();
                    } catch (JSONException ignored) {
                        result = "{\"ok\":false,\"error\":\"phone checkin failed\"}";
                    }
                }
                final String output = result;
                runOnUiThread(() -> {
                    if (webView != null) {
                        String js = "window.__bridgeDone(" + JSONObject.quote(callbackId) + ","
                                + JSONObject.quote(output) + ");";
                        webView.evaluateJavascript(js, null);
                    }
                });
            }, "phone-checkin").start();
        }

        @JavascriptInterface
        public void openSiteLogin(String url) {
            runOnUiThread(() -> {
                Intent intent = new Intent(MainActivity.this, SiteLoginActivity.class);
                intent.putExtra(SiteLoginActivity.EXTRA_URL, url);
                startActivityForResult(intent, REQ_SITE_LOGIN);
            });
        }

        @JavascriptInterface
        public void toast(String message) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public void openUrl(String url) {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "无法打开链接", Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    private void dispatchAsync(String method, String url, String headersJson, String body, String callbackId) {
        new Thread(() -> {
            String result = request(method, url, headersJson, body);
            String js = "window.__bridgeDone(" + JSONObject.quote(callbackId) + ","
                    + JSONObject.quote(result) + ");";
            runOnUiThread(() -> {
                if (webView != null) {
                    webView.evaluateJavascript(js, null);
                }
            });
        }, "checkin-http").start();
    }

    private String request(String method, String url, String headersJson, String body) {
        HttpURLConnection conn = null;
        try {
            URL target = new URL(url);
            conn = (HttpURLConnection) target.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "CheckinCenter/1.0 (Android)");
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");

            if (headersJson != null && !headersJson.isEmpty()) {
                JSONObject headers = new JSONObject(headersJson);
                Iterator<String> keys = headers.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    conn.setRequestProperty(key, headers.optString(key, ""));
                }
            }

            if (url.startsWith("https://api.github.com/")) {
                String pat = getPat();
                if (!pat.isEmpty()) {
                    conn.setRequestProperty("Authorization", "Bearer " + pat);
                }
            }

            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(bytes.length);
                if (conn.getRequestProperty("Content-Type") == null) {
                    conn.setRequestProperty("Content-Type", "application/json");
                }
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
            }

            int status = conn.getResponseCode();
            InputStream stream = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String text = readAll(stream);

            JSONObject out = new JSONObject();
            out.put("status", status);
            out.put("body", text == null ? "" : text);
            return out.toString();
        } catch (Exception e) {
            JSONObject out = new JSONObject();
            try {
                out.put("status", 0);
                out.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            } catch (JSONException ignored) {
            }
            return out.toString();
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readAll(InputStream stream) throws Exception {
        if (stream == null) {
            return "";
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int read;
        while ((read = stream.read(chunk)) != -1) {
            buffer.write(chunk, 0, read);
        }
        return buffer.toString("UTF-8");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SITE_LOGIN && resultCode == RESULT_OK && data != null) {
            String json = data.getStringExtra(SiteLoginActivity.EXTRA_RESULT);
            if (json != null && webView != null) {
                String js = "window.__siteLoginDone(" + JSONObject.quote(json) + ");";
                webView.evaluateJavascript(js, null);
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
