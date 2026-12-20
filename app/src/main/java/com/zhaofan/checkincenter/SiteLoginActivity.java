package com.zhaofan.checkincenter;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Map;

/** Login WebView that captures the New-API user token and probes check-in support. */
public class SiteLoginActivity extends Activity {
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_RESULT = "site_result";
    private static final String TAG_HINT = "登录后会自动识别签到，不需要抓包";
    private static final String HOOK_JS = String.join("\n",
            "(function(){",
            "  if (window.__ccHook) return; window.__ccHook = true;",
            "  function sub2Token(){",
            "    try { return String(localStorage.getItem('auth_token') || ''); } catch(e){ return ''; }",
            "  }",
            "  function reportSub2(){",
            "    var t = sub2Token();",
            "    if (!t || window.__ccSub2 === t) return;",
            "    window.__ccSub2 = t;",
            "    var r = '', u = '';",
            "    try {",
            "      r = String(localStorage.getItem('refresh_token') || '');",
            "      u = String(localStorage.getItem('auth_user') || '');",
            "    } catch(e){}",
            "    try { AndroidSite.onSub2Token(t, r, u, location.href); } catch(e){}",
            "  }",
            "  function report(token, uid, name){",
            "    if (!token) return;",
            "    token = String(token).replace(/^Bearer\\s+/i, '');",
            "    if (!token) return;",
            "    if (token === sub2Token()) { reportSub2(); return; }",
            "    if (window.__ccToken === token) return;",
            "    window.__ccToken = token;",
            "    try { AndroidSite.onLoginToken(token, String(uid||''), String(name||''), location.href); } catch(e){}",
            "  }",
            "  function grab(){",
            "    try {",
            "      var raw = localStorage.getItem('user');",
            "      if (raw) {",
            "        var u = JSON.parse(raw);",
            "        var d = u.data || {};",
            "        report(u.token || u.access_token || d.token || d.access_token, u.id || d.id, u.username || d.username);",
            "      }",
            "      var t = localStorage.getItem('token') || localStorage.getItem('access_token');",
            "      if (t) report(t, localStorage.getItem('user_id') || '', '');",
            "    } catch(e){}",
            "  }",
            "  setInterval(grab, 700); grab();",
            "  setInterval(reportSub2, 700); reportSub2();",
            "  function grabSession(){",
            "    try {",
            "      var raw = localStorage.getItem('user');",
            "      var u = raw ? JSON.parse(raw) : {};",
            "      var d = (u && u.data) || u || {};",
            "      var uid = localStorage.getItem('uid') || u.id || d.id || '';",
            "      var name = u.username || d.username || '';",
            "      if (uid) {",
            "        try { AndroidSite.onSession(String(uid), String(name || ''), location.href); } catch(e){}",
            "      }",
            "    } catch(e){}",
            "  }",
            "  setInterval(grabSession, 1200); grabSession();",
            "  var origOpen = XMLHttpRequest.prototype.open;",
            "  XMLHttpRequest.prototype.open = function(method, url){",
            "    this.__ccUrl = String(url||''); return origOpen.apply(this, arguments);",
            "  };",
            "  var origSet = XMLHttpRequest.prototype.setRequestHeader;",
            "  XMLHttpRequest.prototype.setRequestHeader = function(key, value){",
            "    try {",
            "      if (String(key).toLowerCase() === 'authorization' && /\\/api\\//.test(String(this.__ccUrl||''))) {",
            "        var uid = '';",
            "        try {",
            "          var raw = localStorage.getItem('user');",
            "          if (raw) { var u = JSON.parse(raw); var d = u.data || {}; uid = String(u.id || d.id || ''); }",
            "        } catch(e){}",
            "        report(String(value||'').replace(/^Bearer\\s+/i, ''), uid, '');",
            "      }",
            "    } catch(e){}",
            "    return origSet.apply(this, arguments);",
            "  };",
            "})();");

    private WebView webView;
    private TextView hint;
    private String baseUrl = "";
    private String lastTriedToken = "";
    private String lastTriedSub2 = "";
    private String lastCookieUid = "";
    private long lastCookieProbeAt = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        baseUrl = normaliseBase(getIntent().getStringExtra(EXTRA_URL));
        if (baseUrl.isEmpty()) {
            finish();
            return;
        }
        getWindow().setStatusBarColor(Color.parseColor("#070D18"));
        getWindow().setNavigationBarColor(Color.parseColor("#070D18"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#070D18"));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(10), dp(8), dp(10));
        bar.setBackgroundColor(Color.parseColor("#0D1626"));

        hint = new TextView(this);
        hint.setText(TAG_HINT);
        hint.setTextColor(Color.parseColor("#9FB0C9"));
        hint.setTextSize(12);
        hint.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(hint);

        Button close = new Button(this);
        close.setText("关闭");
        close.setTextSize(12);
        close.setOnClickListener(v -> finish());
        bar.addView(close);
        root.addView(bar);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#070D18"));
        webView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(webView);
        setContentView(root);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setUserAgentString(settings.getUserAgentString() + " CheckinCenter/1.4");

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new SiteBridge(), "AndroidSite");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(HOOK_JS, null);
            }
        });
        webView.loadUrl(baseUrl + "/login");
    }

    public class SiteBridge {
        @JavascriptInterface
        public void onLoginToken(String token, String userId, String username, String pageUrl) {
            if (token == null || token.isEmpty() || token.equals(lastTriedToken)) {
                return;
            }
            lastTriedToken = token;
            handler.post(() -> hint.setText("已抓取登录信息，正在识别签到…"));
            new Thread(() -> probe(token, userId, username), "site-login-probe").start();
        }

        @JavascriptInterface
        public void onSub2Token(String token, String refreshToken, String userJson, String pageUrl) {
            if (token == null || token.isEmpty() || token.equals(lastTriedSub2)) {
                return;
            }
            lastTriedSub2 = token;
            handler.post(() -> hint.setText("已抓取 Sub2API 登录信息，正在识别签到…"));
            new Thread(() -> probeSub2(token, refreshToken, userJson), "site-sub2-probe").start();
        }

        @JavascriptInterface
        public void onSession(String userId, String username, String pageUrl) {
            if (userId == null || userId.trim().isEmpty()) {
                return;
            }
            String clean = userId.trim();
            long now = System.currentTimeMillis();
            if (clean.equals(lastCookieUid) && now - lastCookieProbeAt < 4000) {
                return;
            }
            lastCookieUid = clean;
            lastCookieProbeAt = now;
            handler.post(() -> hint.setText("已检测到登录会话，正在识别签到…"));
            new Thread(() -> probeCookie(clean, username), "site-cookie-probe").start();
        }
    }

    private void probe(String token, String userId, String username) {
        try {
            JSONObject status = call("GET", baseUrl + "/api/status", null, null);
            JSONObject self = call("GET", baseUrl + "/api/user/self",
                    authHeaders(token, userId), null);
            JSONObject checkin = call("GET", baseUrl + "/api/user/checkin",
                    authHeaders(token, userId), null);

            JSONObject statusBody = parse(status.optString("body", ""));
            JSONObject selfBody = parse(self.optString("body", ""));
            JSONObject checkinBody = parse(checkin.optString("body", ""));

            boolean newApi = statusBody.optBoolean("success")
                    || selfBody.optBoolean("success");
            JSONObject selfData = selfBody.optJSONObject("data");
            JSONObject statusData = statusBody.optJSONObject("data");
            String name = "";
            if (statusData != null) {
                name = statusData.optString("system_name", "");
            }
            if (name.isEmpty()) {
                name = hostOf(baseUrl);
            }
            if (username == null || username.isEmpty()) {
                username = selfData == null ? "" : selfData.optString("username", "");
            }
            String resolvedUserId = userId == null ? "" : userId;
            if (resolvedUserId.isEmpty() && selfData != null) {
                resolvedUserId = String.valueOf(selfData.optLong("id", 0));
                if ("0".equals(resolvedUserId)) {
                    resolvedUserId = "";
                }
            }

            JSONObject checkinData = checkinBody.optJSONObject("data");
            JSONObject stats = checkinData == null ? null : checkinData.optJSONObject("stats");
            String message = checkinBody.optString("message", "");
            boolean checkinDisabled = message.contains("未启用")
                    || message.toLowerCase().contains("not enabled");
            boolean supported = newApi && (checkin.optInt("status", 0) == 200) && !checkinDisabled;
            boolean checkedIn = stats != null && stats.optBoolean("checked_in_today");

            JSONObject out = new JSONObject();
            out.put("ok", newApi && !token.isEmpty());
            out.put("newapi", newApi);
            out.put("base_url", baseUrl);
            out.put("name", name);
            out.put("username", username);
            out.put("token", token);
            out.put("user_id", resolvedUserId);
            String cookie = CookieManager.getInstance().getCookie(baseUrl);
            out.put("cookies", cookie == null ? "" : cookie);
            out.put("checkin_supported", supported);
            out.put("checked_in", checkedIn);
            out.put("message", message);
            if (!newApi) {
                out.put("reason", "not_newapi");
            } else if (checkinDisabled) {
                out.put("reason", "checkin_disabled");
            }
            deliver(out);
        } catch (Exception exc) {
            try {
                JSONObject out = new JSONObject();
                out.put("ok", false);
                out.put("reason", "probe_failed");
                out.put("message", exc.getClass().getSimpleName() + ": " + exc.getMessage());
                deliver(out);
            } catch (Exception ignored) {
            }
        }
    }

    private void probeSub2(String token, String refreshToken, String userJson) {
        try {
            String access = token;
            String refresh = refreshToken == null ? "" : refreshToken;
            JSONObject me = call("GET", baseUrl + "/api/v1/auth/me", bearer(access), null);
            JSONObject meBody = parse(me.optString("body", ""));
            if (me.optInt("status", 0) == 401 && !refresh.isEmpty()) {
                JSONObject refreshed = call("POST", baseUrl + "/api/v1/auth/refresh", null,
                        "{\"refresh_token\":" + JSONObject.quote(refresh) + "}");
                JSONObject refreshBody = parse(refreshed.optString("body", ""));
                JSONObject refreshData = apiData(refreshBody);
                String freshToken = refreshData == null ? "" : refreshData.optString("access_token", "");
                if (!freshToken.isEmpty()) {
                    access = freshToken;
                    String freshRefresh = refreshData.optString("refresh_token", "");
                    if (!freshRefresh.isEmpty()) {
                        refresh = freshRefresh;
                    }
                    me = call("GET", baseUrl + "/api/v1/auth/me", bearer(access), null);
                    meBody = parse(me.optString("body", ""));
                }
            }
            if (me.optInt("status", 0) == 404) {
                return; // 不是 Sub2API，交给 New-API 探测
            }
            JSONObject meData = apiData(meBody);
            JSONObject user = meData == null ? null : meData.optJSONObject("user");
            if (user == null) {
                user = meData;
            }
            JSONObject status = call("GET", baseUrl + "/api/v1/ext/checkin/status", bearer(access), null);
            if (status.optInt("status", 0) == 404) {
                return;
            }
            JSONObject statusBody = parse(status.optString("body", ""));
            JSONObject data = apiData(statusBody);
            boolean meOk = apiOk(meBody);
            boolean statusOk = apiOk(statusBody);
            boolean enabled = data == null || data.optBoolean("enabled", true);
            boolean checkedIn = data != null && data.optBoolean("checked_in");
            double reward = data == null ? 0 : data.optDouble("reward_amount", 0);

            String email = user == null ? "" : user.optString("email", "");
            String displayName = user == null ? ""
                    : firstNonEmpty(user.optString("username", ""), user.optString("display_name", ""), email);
            String resolvedUserId = user == null ? "" : String.valueOf(user.optLong("id", 0));
            if ("0".equals(resolvedUserId)) {
                resolvedUserId = "";
            }
            if (email.isEmpty() && userJson != null && !userJson.isEmpty()) {
                JSONObject cached = parse(userJson);
                email = cached.optString("email", "");
                if (resolvedUserId.isEmpty()) {
                    resolvedUserId = String.valueOf(cached.optLong("id", 0));
                    if ("0".equals(resolvedUserId)) {
                        resolvedUserId = "";
                    }
                }
                if (displayName.isEmpty()) {
                    displayName = firstNonEmpty(cached.optString("username", ""), email);
                }
            }

            JSONObject out = new JSONObject();
            out.put("ok", meOk && statusOk);
            out.put("vendor", "sub2api");
            out.put("base_url", baseUrl);
            String name = sub2SiteName();
            out.put("name", name);
            out.put("username", email.isEmpty() ? displayName : email);
            out.put("token", access);
            out.put("refresh_token", refresh);
            out.put("user_id", resolvedUserId);
            out.put("cookies", "");
            out.put("checkin_supported", statusOk && enabled);
            out.put("checked_in", checkedIn);
            out.put("reward_amount", reward);
            String message = "";
            if (!meOk) {
                message = "Sub2API 登录已失效，请重新登录";
            } else if (!enabled) {
                message = "该站签到功能未启用";
            } else if (checkedIn && reward > 0) {
                message = "今日已签到，获得 " + trimNumber(reward);
            }
            out.put("message", message);
            if (!meOk) {
                out.put("reason", "auth_expired");
            } else if (!enabled) {
                out.put("reason", "checkin_disabled");
            }
            deliver(out);
        } catch (Exception ignored) {
            // 等下一次轮询重试
        }
    }

    private String sub2SiteName() {
        try {
            JSONObject res = call("GET", baseUrl + "/api/v1/settings/public", null, null);
            JSONObject body = parse(res.optString("body", ""));
            JSONObject data = apiData(body);
            String name = data == null ? "" : data.optString("site_name", "");
            if (!name.isEmpty()) {
                return name;
            }
        } catch (Exception ignored) {
        }
        return hostOf(baseUrl);
    }

    private Map<String, String> bearer(String token) {
        java.util.LinkedHashMap<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + token);
        headers.put("Accept", "application/json");
        headers.put("User-Agent", "CheckinCenter/1.4 (Android)");
        return headers;
    }

    private static JSONObject apiData(JSONObject body) {
        if (body == null) {
            return null;
        }
        JSONObject data = body.optJSONObject("data");
        return data == null ? body : data;
    }

    private static boolean apiOk(JSONObject body) {
        if (body == null || body.length() == 0 || !body.has("code")) {
            return false;
        }
        return "0".equals(String.valueOf(body.opt("code")));
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return "";
    }

    private static String trimNumber(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.valueOf(Math.round(value * 100) / 100.0);
    }

    private void probeCookie(String userId, String username) {
        try {
            String cookie = CookieManager.getInstance().getCookie(baseUrl);
            if (cookie == null || cookie.isEmpty()) {
                return;
            }
            JSONObject status = call("GET", baseUrl + "/api/status", null, null);
            JSONObject self = call("GET", baseUrl + "/api/user/self",
                    cookieHeaders(cookie, userId), null);
            JSONObject checkin = call("GET", baseUrl + "/api/user/checkin",
                    cookieHeaders(cookie, userId), null);

            JSONObject statusBody = parse(status.optString("body", ""));
            JSONObject selfBody = parse(self.optString("body", ""));
            JSONObject checkinBody = parse(checkin.optString("body", ""));

            boolean newApi = statusBody.optBoolean("success")
                    || selfBody.optBoolean("success");
            if (!newApi) {
                return;
            }
            JSONObject selfData = selfBody.optJSONObject("data");
            JSONObject statusData = statusBody.optJSONObject("data");
            String name = statusData == null ? "" : statusData.optString("system_name", "");
            if (name.isEmpty()) {
                name = hostOf(baseUrl);
            }
            if (username == null || username.isEmpty()) {
                username = selfData == null ? "" : selfData.optString("username", "");
            }
            String resolvedUserId = userId == null ? "" : userId;
            if (resolvedUserId.isEmpty() && selfData != null) {
                resolvedUserId = String.valueOf(selfData.optLong("id", 0));
                if ("0".equals(resolvedUserId)) {
                    resolvedUserId = "";
                }
            }

            JSONObject checkinData = checkinBody.optJSONObject("data");
            JSONObject stats = checkinData == null ? null : checkinData.optJSONObject("stats");
            String message = checkinBody.optString("message", "");
            boolean checkinDisabled = message.contains("未启用")
                    || message.toLowerCase().contains("not enabled");
            boolean supported = checkin.optInt("status", 0) == 200 && !checkinDisabled;
            boolean checkedIn = stats != null && stats.optBoolean("checked_in_today");

            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("newapi", true);
            out.put("auth_mode", "cookie");
            out.put("base_url", baseUrl);
            out.put("name", name);
            out.put("username", username);
            out.put("token", "");
            out.put("user_id", resolvedUserId);
            out.put("cookies", cookie);
            out.put("checkin_supported", supported);
            out.put("checked_in", checkedIn);
            out.put("message", message);
            deliver(out);
        } catch (Exception ignored) {
            // 登录后的 Cookie 可能还没写入，等下一次轮询重试
        }
    }

    private Map<String, String> cookieHeaders(String cookie, String userId) {
        java.util.LinkedHashMap<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("Cookie", cookie);
        headers.put("Accept", "application/json");
        headers.put("User-Agent", "CheckinCenter/1.4 (Android)");
        if (userId != null && !userId.isEmpty()) {
            headers.put("New-Api-User", userId);
        }
        return headers;
    }

    private void deliver(JSONObject out) {
        handler.post(() -> {
            boolean ok = out.optBoolean("ok");
            if (ok) {
                Toast.makeText(this, "识别成功：" + out.optString("name"), Toast.LENGTH_SHORT).show();
                Intent data = new Intent();
                data.putExtra(EXTRA_RESULT, out.toString());
                setResult(RESULT_OK, data);
                finish();
            } else {
                String reason = out.optString("message");
                if ("not_newapi".equals(out.optString("reason"))) {
                    reason = "未识别到签到接口（支持 New-API / Sub2API），请确认网址是否正确";
                } else if ("checkin_disabled".equals(out.optString("reason"))) {
                    reason = "该站签到功能未启用";
                }
                hint.setText("识别失败：" + reason + "（可重新登录重试）");
                if (out.optBoolean("newapi")) {
                    Intent data = new Intent();
                    data.putExtra(EXTRA_RESULT, out.toString());
                    setResult(RESULT_OK, data);
                    finish();
                }
            }
        });
    }

    private Map<String, String> authHeaders(String token, String userId) {
        java.util.LinkedHashMap<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + token);
        headers.put("Accept", "application/json");
        headers.put("User-Agent", "CheckinCenter/1.4 (Android)");
        if (userId != null && !userId.isEmpty()) {
            headers.put("New-Api-User", userId);
        }
        return headers;
    }

    private JSONObject call(String method, String url, Map<String, String> headers, String body) {
        HttpURLConnection conn = null;
        JSONObject out = new JSONObject();
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            conn.setRequestProperty("User-Agent", "CheckinCenter/1.4 (Android)");
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    conn.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(bytes.length);
                conn.setRequestProperty("Content-Type", "application/json");
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
            }
            int status = conn.getResponseCode();
            InputStream stream = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            out.put("status", status);
            out.put("body", readAll(stream));
        } catch (Exception exc) {
            try {
                out.put("status", 0);
                out.put("body", "");
                out.put("error", exc.getClass().getSimpleName());
            } catch (Exception ignored) {
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return out;
    }

    private static JSONObject parse(String raw) {
        try {
            return new JSONObject(raw);
        } catch (Exception exc) {
            return new JSONObject();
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

    private static String normaliseBase(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            return "";
        }
        if (!value.startsWith("http://") && !value.startsWith("https://")) {
            value = "https://" + value;
        }
        try {
            URL url = new URL(value);
            int port = url.getPort();
            return url.getProtocol() + "://" + url.getHost()
                    + (port > 0 ? ":" + port : "");
        } catch (Exception exc) {
            return "";
        }
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception exc) {
            return url;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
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
