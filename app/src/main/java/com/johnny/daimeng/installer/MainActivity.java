package com.johnny.daimeng.installer;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

/**
 * 呆萌定制安装器：卡密验证 -> 下载安全版/全功能版微信包 -> 系统安装。
 * 纯 Android 框架 API，不依赖 AndroidX，不写“官方微信/官方应用”。
 */
public class MainActivity extends Activity {

    private static final String BASE_URL = "https://www.yixiaodian.top";
    private static final String ACTIVATE_URL = BASE_URL + "/wx/activate";
    private static final String VALIDATE_URL = BASE_URL + "/wx/validate";
    private static final String VERSION_URL = BASE_URL + "/dl/version.json";
    private static final String INSTALLER_URL = BASE_URL + "/dl/daimeng-installer.apk";
    private static final String SAFE_URL = BASE_URL + "/dl/daimeng-wechat-8.0.79-safe.apk";
    private static final String FULL_URL = BASE_URL + "/dl/daimeng-wechat-8.0.79-full.apk";
    private static final String AUTHOR_URL = "https://111.bito.li/";

    private static final String PREFS = "daimeng_installer";
    private static final String KEY_CARD = "card_key";
    private static final String KEY_PRODUCT = "card_product";
    private static final String KEY_EXPIRES = "card_expires_at";
    private static final String KEY_DEVICE = "device_id";
    private static final String KEY_SAFE_VER = "safe_version";
    private static final String KEY_FULL_VER = "full_version";

    private static final int REQ_UNKNOWN_SOURCES = 1001;

    private static final int COLOR_BG = 0xFFFFF5F8;
    private static final int COLOR_PRIMARY = 0xFFE91E63;
    private static final int COLOR_PRIMARY_DARK = 0xFFC2185B;
    private static final int COLOR_CARD_BORDER = 0xFFF8BBD0;
    private static final int COLOR_TEXT = 0xFF333333;
    private static final int COLOR_MUTED = 0xFF888888;

    private static final String SAFE_DESC =
            "安全版（风险最低）\n\n"
            + "只包含本地只读功能：消息防撤回、朋友圈防撤回、消息时间增强、自定义气泡与主题、界面美化、聊天记录导出等。\n\n"
            + "不含群发、定时发送、自动回复、自动抢红包等一切碰网络的功能。\n\n"
            + "适合：新号、怕封号的用户。功能最少，风险最低。";

    private static final String FULL_DESC =
            "全功能版（功能最全，风险较高）\n\n"
            + "在安全版全部功能基础上，另含群发消息、定时发送、自动回复、自动抢红包（以上功能默认关闭，需手动开启；已做限频与随机延迟）。\n\n"
            + "适合：老号、能接受一定风险的用户。";

    private FrameLayout root;
    private File pendingInstallFile;

    // 服务端版本信息（version.json），启动后后台拉取
    private String serverSafeVer;
    private String serverFullVer;
    private long serverSafeReleasedAt;
    private long serverFullReleasedAt;
    private TextView safeBadge;
    private TextView safeReleased;
    private TextView fullBadge;
    private TextView fullReleased;
    private LinearLayout updateBox;
    private TextView updateDesc;
    private Button updateBtn;
    private TextView updateProgress;
    private Button safeDlBtn;
    private Button fullDlBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        root = new FrameLayout(this);
        root.setBackgroundColor(COLOR_BG);
        setContentView(root);
        handleInstallResult(getIntent());
        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String card = prefs.getString(KEY_CARD, null);
        if (card != null && !card.isEmpty()) {
            showMain(card, prefs.getString(KEY_PRODUCT, ""),
                    prefs.getLong(KEY_EXPIRES, 0));
            revalidateSavedCard();
        } else {
            showVerify();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleInstallResult(intent);
    }

    private void handleInstallResult(Intent intent) {
        if (intent == null) return;
        if (!"com.johnny.daimeng.installer.INSTALL_RESULT".equals(intent.getAction())) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE);
        String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Toast.makeText(this, "安装成功，打开微信后在设置里完成激活", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "安装失败" + (msg != null ? "：" + msg : "，请重试"),
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_UNKNOWN_SOURCES) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && getPackageManager().canRequestPackageInstalls()
                    && pendingInstallFile != null) {
                installApk(pendingInstallFile);
            } else {
                Toast.makeText(this, "需要允许安装未知应用才能继续安装",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    // ---------- 界面小工具 ----------

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private GradientDrawable cardBg() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.WHITE);
        d.setCornerRadius(dp(14));
        d.setStroke(dp(1), COLOR_CARD_BORDER);
        return d;
    }

    private Button pinkButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.WHITE);
        GradientDrawable d = new GradientDrawable();
        d.setColor(COLOR_PRIMARY);
        d.setCornerRadius(dp(12));
        b.setBackground(d);
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        return b;
    }

    private TextView titleView(String text, int sp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(COLOR_TEXT);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private TextView bodyView(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTextColor(COLOR_TEXT);
        t.setLineSpacing(dp(4), 1.0f);
        return t;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    // ---------- 卡密验证界面（参考图1：头像 + 卡密框 + 黑色登录按钮） ----------

    private String savedCardInput = "";

    private void showVerify() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(24), dp(72), dp(24), dp(24));
        scroll.addView(layout);

        ImageView avatar = new ImageView(this);
        avatar.setImageResource(R.drawable.avatar);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(120), dp(120));
        avLp.gravity = Gravity.CENTER;
        layout.addView(avatar, avLp);

        TextView title = titleView("呆萌定制", 28);
        LinearLayout.LayoutParams tLp = matchWrap();
        tLp.topMargin = dp(18);
        layout.addView(title, tLp);
        TextView sub = titleView("安卓定制，安卓焕新", 15);
        sub.setTextColor(COLOR_MUTED);
        LinearLayout.LayoutParams sLp = matchWrap();
        sLp.topMargin = dp(6);
        layout.addView(sub, sLp);

        final EditText input = new EditText(this);
        input.setHint("请输入卡密");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        input.setFilters(new InputFilter[]{new InputFilter.AllCaps(), new InputFilter.LengthFilter(20)});
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        input.setPadding(dp(16), dp(16), dp(16), dp(16));
        input.setText(savedCardInput);
        android.graphics.drawable.Drawable editIcon =
                getResources().getDrawable(android.R.drawable.ic_menu_edit);
        input.setCompoundDrawablesWithIntrinsicBounds(editIcon, null, null, null);
        input.setCompoundDrawablePadding(dp(12));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.WHITE);
        inputBg.setCornerRadius(dp(16));
        inputBg.setStroke(dp(1), 0xFFE0E0E0);
        input.setBackground(inputBg);
        LinearLayout.LayoutParams inputLp = matchWrap();
        inputLp.topMargin = dp(44);
        layout.addView(input, inputLp);

        final TextView error = bodyView("");
        error.setTextColor(0xFFD32F2F);
        error.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams errLp = matchWrap();
        errLp.topMargin = dp(8);
        layout.addView(error, errLp);

        final ProgressBar progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        progLp.gravity = Gravity.CENTER;
        progLp.topMargin = dp(8);
        layout.addView(progress, progLp);

        final Button loginBtn = new Button(this);
        loginBtn.setText("登录");
        loginBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        loginBtn.setTypeface(Typeface.DEFAULT_BOLD);
        loginBtn.setTextColor(Color.WHITE);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(0xFF111111);
        btnBg.setCornerRadius(dp(16));
        loginBtn.setBackground(btnBg);
        loginBtn.setPadding(dp(16), dp(16), dp(16), dp(16));
        loginBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String code = input.getText().toString().trim().toUpperCase();
                if (code.isEmpty()) {
                    error.setText("请先输入卡密");
                    return;
                }
                error.setText("");
                progress.setVisibility(View.VISIBLE);
                loginBtn.setEnabled(false);
                verifyCard(code, new VerifyCallback() {
                    @Override
                    public void onDone(final boolean ok, final String product,
                                       final long expiresAt, final String errMsg) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                progress.setVisibility(View.GONE);
                                loginBtn.setEnabled(true);
                                if (ok) {
                                    showSuccessDialog(product, expiresAt);
                                } else {
                                    error.setText(errMsg);
                                }
                            }
                        });
                    }
                });
            }
        });
        LinearLayout.LayoutParams btnLp = matchWrap();
        btnLp.topMargin = dp(28);
        layout.addView(loginBtn, btnLp);

        TextView agreeLine = new TextView(this);
        agreeLine.setGravity(Gravity.CENTER);
        agreeLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        agreeLine.setTextColor(COLOR_TEXT);
        SpannableString ss = new SpannableString("登录及代表您以阅读并同意《用户协议》");
        int linkStart = ss.toString().indexOf("《用户协议》");
        ss.setSpan(new ForegroundColorSpan(0xFF2196F3), linkStart, linkStart + 6,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ss.setSpan(new ClickableSpan() {
            @Override
            public void onClick(View widget) {
                savedCardInput = input.getText().toString();
                showAgreement();
            }
        }, linkStart, linkStart + 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        agreeLine.setText(ss);
        agreeLine.setMovementMethod(LinkMovementMethod.getInstance());
        LinearLayout.LayoutParams agreeLp = matchWrap();
        agreeLp.topMargin = dp(20);
        layout.addView(agreeLine, agreeLp);

        root.removeAllViews();
        root.addView(scroll);
    }

    // ---------- 用户协议界面（参考图2：顶栏 + 圆角卡片分节） ----------

    private Button squareButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(COLOR_TEXT);
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.WHITE);
        d.setCornerRadius(dp(12));
        d.setStroke(dp(1), 0xFFE0E0E0);
        b.setBackground(d);
        b.setPadding(0, 0, 0, 0);
        return b;
    }

    private LinearLayout agreementCard(String title, String body) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg());
        GradientDrawable bg = cardBg();
        bg.setCornerRadius(dp(16));
        card.setBackground(bg);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        LinearLayout.LayoutParams cardLp = matchWrap();
        cardLp.topMargin = dp(14);
        card.setLayoutParams(cardLp);

        TextView t = titleView(title, 16);
        t.setGravity(Gravity.LEFT);
        card.addView(t, matchWrap());
        TextView b = bodyView(body);
        LinearLayout.LayoutParams bLp = matchWrap();
        bLp.topMargin = dp(8);
        card.addView(b, bLp);
        return card;
    }

    private void showAgreement() {
        LinearLayout rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(COLOR_BG);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(16), dp(14), dp(16), dp(14));
        Button backBtn = squareButton("‹");
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showVerify();
            }
        });
        TextView title = titleView("用户协议", 20);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        Button checkBtn = squareButton("✓");
        checkBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showVerify();
            }
        });
        topBar.addView(backBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        topBar.addView(title, titleLp);
        topBar.addView(checkBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        rootLayout.addView(topBar, matchWrap());

        View divider = new View(this);
        divider.setBackgroundColor(0xFFEEEEEE);
        rootLayout.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16), dp(24));
        scroll.addView(content);
        content.addView(agreementCard("阅读首看",
                "在使用《呆萌定制》前，请仔细阅读以下用户服务协议并同意。以下将《呆萌定制》简称为“本软件”，部分重要内容以加粗显示。"));
        content.addView(agreementCard("1、账号封禁与责任",
                "使用定制版微信存在封号风险。账号一旦被封号、被限制功能，与卖家无关，卖家不承担任何责任。"));
        content.addView(agreementCard("2、不承诺不封号",
                "本店不承诺使用后不被封号，介意者请慎买。"));
        content.addView(agreementCard("3、退款与解绑",
                "卡密一经激活，不退不换；未激活的卡密，7 天内可退。每张卡密最多解绑 2 次（换手机），超出请联系客服处理。一张卡密只能绑一台手机（一机一码），不要把卡密发给别人。"));
        content.addView(agreementCard("4、安装须知",
                "安装前必须先备份聊天记录，再卸载原版微信；未备份的聊天记录丢失，本店不负责恢复。支付、小程序、跨应用调起微信登录/分享不保证正常。部分功能可能随微信更新失效，以实际可用为准；功能缺失是个别情况，属正常现象。"));
        rootLayout.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.removeAllViews();
        root.addView(rootLayout);
    }

    // ---------- 底部“谢谢您的配合”小 pill，验证成功后短暂显示 ----------

    private void showThanksPill() {
        final LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFE8F5E9);
        bg.setCornerRadius(dp(24));
        pill.setBackground(bg);
        pill.setPadding(dp(18), dp(10), dp(18), dp(10));

        TextView check = new TextView(this);
        check.setText("✓");
        check.setTextColor(Color.WHITE);
        check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        check.setTypeface(Typeface.DEFAULT_BOLD);
        check.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0xFF43A047);
        check.setBackground(circle);
        LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        checkLp.rightMargin = dp(8);
        pill.addView(check, checkLp);

        TextView text = new TextView(this);
        text.setText("谢谢您的配合");
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextColor(COLOR_TEXT);
        pill.addView(text);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(48);
        root.addView(pill, lp);
        pill.postDelayed(new Runnable() {
            @Override
            public void run() {
                root.removeView(pill);
            }
        }, 2500);
    }

    private interface VerifyCallback {
        void onDone(boolean ok, String product, long expiresAt, String errMsg);
    }

    private String getInstallerDeviceId() {
        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String id = prefs.getString(KEY_DEVICE, null);
        if (id == null || id.isEmpty()) {
            try {
                id = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
            } catch (Exception ignored) {
            }
            if (id == null || id.isEmpty() || "9774d56d682e549c".equals(id)) {
                id = UUID.randomUUID().toString();
            }
            prefs.edit().putString(KEY_DEVICE, id).apply();
        }
        return id;
    }

    private void verifyCard(final String code, final VerifyCallback cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(ACTIVATE_URL);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(20000);
                    conn.setDoOutput(true);
                    JSONObject body = new JSONObject();
                    body.put("card_key", code);
                    body.put("device_id", getInstallerDeviceId());
                    OutputStream os = conn.getOutputStream();
                    os.write(body.toString().getBytes("UTF-8"));
                    os.flush();
                    os.close();
                    int status = conn.getResponseCode();
                    InputStream is = (status >= 200 && status < 300)
                            ? conn.getInputStream() : conn.getErrorStream();
                    String resp = readAll(is);
                    JSONObject json = new JSONObject(resp);
                    if (json.optBoolean("ok", false)) {
                        String product = json.optString("product", "");
                        long expiresAt = json.optLong("card_expires_at", 0);
                        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        prefs.edit().putString(KEY_CARD, code)
                                .putString(KEY_PRODUCT, product)
                                .putLong(KEY_EXPIRES, expiresAt).apply();
                        cb.onDone(true, product, expiresAt, null);
                    } else {
                        cb.onDone(false, null, 0, errorMessage(json.optString("error", "")));
                    }
                } catch (Exception e) {
                    cb.onDone(false, null, 0, "网络连接失败，请检查网络后重试");
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        }).start();
    }

    // ---------- 检查更新：安装器自更新 + 两个微信包的新版本与上线时间 ----------
    private int currentVersionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private void checkForUpdates() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(VERSION_URL).openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(20000);
                    conn.connect();
                    if (conn.getResponseCode() != 200) return;
                    String resp = readAll(conn.getInputStream());
                    JSONObject json = new JSONObject(resp);
                    final int instCode = json.optInt("installer_version_code", 0);
                    final String instName = json.optString("installer_version_name", "");
                    final String instDesc = json.optString("installer_desc", "");
                    final long instReleasedAt = json.optLong("installer_released_at", 0);
                    serverSafeVer = json.optString("safe_version", "");
                    serverFullVer = json.optString("full_version", "");
                    serverSafeReleasedAt = json.optLong("safe_released_at", 0);
                    serverFullReleasedAt = json.optLong("full_released_at", 0);
                    // 敬请期待兜底：version.json 有版本号还不够，还要确认 APK 文件真能拿到。
                    // 版本号缺失直接判为未上线；有版本号就对 APK 地址做一次 Range 探查
                    //（200/206 才算能下，404 或探查失败都算未上线）。
                    // 注意：version.json 本身拉不到时不会走到这里，两张卡保持原样。
                    final boolean safeAvailable = serverSafeVer != null
                            && !serverSafeVer.isEmpty() && probeUrl(SAFE_URL);
                    final boolean fullAvailable = serverFullVer != null
                            && !serverFullVer.isEmpty() && probeUrl(FULL_URL);
                    final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                    final String downloadedSafe = prefs.getString(KEY_SAFE_VER, null);
                    final String downloadedFull = prefs.getString(KEY_FULL_VER, null);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (safeDlBtn != null) setCardAvailable(safeDlBtn, safeAvailable);
                            if (fullDlBtn != null) setCardAvailable(fullDlBtn, fullAvailable);
                            if (instCode > currentVersionCode() && updateBox != null) {
                                String desc = "最新版本 v" + instName;
                                if (instReleasedAt > 0) {
                                    desc += "，上线时间：" + formatExpiry(instReleasedAt);
                                }
                                if (!instDesc.isEmpty()) desc += "\n" + instDesc;
                                updateDesc.setText(desc);
                                updateBox.setVisibility(View.VISIBLE);
                            }
                            if (safeBadge != null && downloadedSafe != null
                                    && !downloadedSafe.isEmpty()
                                    && serverSafeVer != null && !serverSafeVer.isEmpty()
                                    && !downloadedSafe.equals(serverSafeVer)) {
                                safeBadge.setVisibility(View.VISIBLE);
                            }
                            if (fullBadge != null && downloadedFull != null
                                    && !downloadedFull.isEmpty()
                                    && serverFullVer != null && !serverFullVer.isEmpty()
                                    && !downloadedFull.equals(serverFullVer)) {
                                fullBadge.setVisibility(View.VISIBLE);
                            }
                            if (safeReleased != null && serverSafeReleasedAt > 0) {
                                safeReleased.setText("上线时间：" + formatExpiry(serverSafeReleasedAt));
                                safeReleased.setVisibility(View.VISIBLE);
                            }
                            if (fullReleased != null && serverFullReleasedAt > 0) {
                                fullReleased.setText("上线时间：" + formatExpiry(serverFullReleasedAt));
                                fullReleased.setVisibility(View.VISIBLE);
                            }
                        }
                    });
                } catch (Exception ignored) {
                    // 查不到版本信息就不提示，不打扰用户
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        }).start();
    }

    // 对 APK 地址做一次 Range 探查（只取第 0 个字节）：200/206 说明文件真在，
    // 404 或任何异常都说明拿不到。服务端 /dl/ 支持 Range，HEAD 不一定支持，所以用 Range。
    private boolean probeUrl(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Range", "bytes=0-0");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.connect();
            int status = conn.getResponseCode();
            return status == 200 || status == 206;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // 敬请期待兜底：能下就恢复粉色“下载安装”，未上线就置灰显示“敬请期待”，点不了。
    // 只在 UI 线程里调。
    private void setCardAvailable(Button btn, boolean available) {
        if (btn == null) return;
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(12));
        if (available) {
            btn.setEnabled(true);
            btn.setText("下载安装");
            d.setColor(COLOR_PRIMARY);
        } else {
            btn.setEnabled(false);
            btn.setText("敬请期待");
            d.setColor(0xFFBDBDBD);
        }
        btn.setBackground(d);
        btn.setTextColor(Color.WHITE);
    }

    // ---------- 启动时后台复核已保存的卡密 ----------
    // 已登录时直接进主界面（不挡用户）；后台悄悄问一次服务器：
    // 卡还有效就刷新本地到期时间；明确过期/作废/换了设备就清掉本地卡密、退回登录页。
    // 没网时不处理，离线也能照常进。
    private void revalidateSavedCard() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(VALIDATE_URL);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(20000);
                    conn.setDoOutput(true);
                    JSONObject body = new JSONObject();
                    body.put("device_id", getInstallerDeviceId());
                    OutputStream os = conn.getOutputStream();
                    os.write(body.toString().getBytes("UTF-8"));
                    os.flush();
                    os.close();
                    int status = conn.getResponseCode();
                    InputStream is = (status >= 200 && status < 300)
                            ? conn.getInputStream() : conn.getErrorStream();
                    String resp = readAll(is);
                    JSONObject json = new JSONObject(resp);
                    if (json.optBoolean("ok", false) && json.optBoolean("valid", false)) {
                        long expiresAt = json.optLong("card_expires_at", 0);
                        String product = json.optString("product", "");
                        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        SharedPreferences.Editor e = prefs.edit();
                        if (expiresAt > 0) e.putLong(KEY_EXPIRES, expiresAt);
                        if (product != null && !product.isEmpty()) e.putString(KEY_PRODUCT, product);
                        e.apply();
                        return;
                    }
                    final String err = json.optString("error", "");
                    if ("not_bound".equals(err) || "card_expired".equals(err)
                            || "card_revoked".equals(err) || "device_mismatch".equals(err)) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                                prefs.edit().remove(KEY_CARD).remove(KEY_PRODUCT).remove(KEY_EXPIRES).apply();
                                Toast.makeText(MainActivity.this, errorMessage(err), Toast.LENGTH_LONG).show();
                                showVerify();
                            }
                        });
                    }
                } catch (Exception ignored) {
                    // 离线/网络失败：保持已登录，不打扰用户
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        }).start();
    }

    private String readAll(InputStream is) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
        return baos.toString("UTF-8");
    }

    private String errorMessage(String error) {
        if ("card_not_found".equals(error)) return "卡密不存在，请检查是否输错";
        if ("invalid_code".equals(error)) return "卡密格式不正确，应为 WX-XXXX-XXXX-XXXX";
        if ("not_bound".equals(error)) return "该设备未绑定卡密，请重新验证";
        if ("invalid_device".equals(error)) return "设备信息无效，请重试";
        if ("device_mismatch".equals(error)) return "该卡密已绑定其他手机，如需换机请联系客服解绑";
        if ("card_expired".equals(error)) return "该卡密已过期";
        if ("card_revoked".equals(error)) return "该卡密已被作废";
        if ("sign_failed".equals(error)) return "服务器签名失败，请稍后重试";
        return "验证失败，请稍后重试";
    }

    private String productName(String product) {
        if ("monthly".equals(product)) return "月卡";
        if ("quarterly".equals(product)) return "季卡";
        if ("yearly".equals(product)) return "年卡";
        if ("lifetime".equals(product)) return "永久卡";
        return product;
    }

    private String formatExpiry(long expiresAt) {
        if (expiresAt <= 0) return "永久有效";
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy年MM月dd日 HH:mm", Locale.CHINA);
        fmt.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        return fmt.format(new Date(expiresAt * 1000L));
    }

    private void showSuccessDialog(final String product, final long expiresAt) {
        String msg = "卡密验证成功！\n\n套餐：" + productName(product)
                + "\n到期时间：" + formatExpiry(expiresAt)
                + "\n\n欢迎进入呆萌定制！";
        new AlertDialog.Builder(this)
                .setTitle("验证成功")
                .setMessage(msg)
                .setCancelable(false)
                .setPositiveButton("进入", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        showMain(prefs.getString(KEY_CARD, ""), product, expiresAt);
                        showThanksPill();
                    }
                })
                .show();
    }

    // ---------- 主界面（两个下载按钮 + 关于我） ----------

    private void showMain(final String card, final String product, final long expiresAt) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(28), dp(20), dp(28));
        scroll.addView(layout);

        TextView title = titleView("呆萌定制", 26);
        layout.addView(title, matchWrap());
        TextView sub = titleView("欢迎进入", 16);
        sub.setTextColor(COLOR_PRIMARY);
        layout.addView(sub, matchWrap());

        TextView status = bodyView("已验证卡密：" + card
                + "\n套餐：" + productName(product)
                + "，到期时间：" + formatExpiry(expiresAt));
        status.setGravity(Gravity.CENTER);
        status.setTextColor(COLOR_MUTED);
        LinearLayout.LayoutParams stLp = matchWrap();
        stLp.topMargin = dp(12);
        layout.addView(status, stLp);

        // 安装器自更新提示区（有新版时才显示）
        updateBox = new LinearLayout(this);
        updateBox.setOrientation(LinearLayout.VERTICAL);
        updateBox.setBackground(cardBg());
        updateBox.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams uLp = matchWrap();
        uLp.topMargin = dp(16);
        updateBox.setLayoutParams(uLp);
        updateBox.setVisibility(View.GONE);
        TextView uTitle = titleView("安装器有新版本", 18);
        uTitle.setGravity(Gravity.LEFT);
        uTitle.setTextColor(COLOR_PRIMARY_DARK);
        updateBox.addView(uTitle, matchWrap());
        updateDesc = bodyView("");
        LinearLayout.LayoutParams udLp = matchWrap();
        udLp.topMargin = dp(8);
        updateBox.addView(updateDesc, udLp);
        updateProgress = bodyView("");
        updateProgress.setTextColor(COLOR_MUTED);
        updateProgress.setGravity(Gravity.CENTER);
        updateProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams upLp = matchWrap();
        upLp.topMargin = dp(8);
        updateBox.addView(updateProgress, upLp);
        updateBtn = pinkButton("立即更新");
        updateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                updateBtn.setEnabled(false);
                updateProgress.setVisibility(View.VISIBLE);
                updateProgress.setText("正在下载…");
                downloadApk(INSTALLER_URL, "daimeng-installer.apk", updateBtn, updateProgress, null);
            }
        });
        LinearLayout.LayoutParams ubLp = matchWrap();
        ubLp.topMargin = dp(12);
        updateBox.addView(updateBtn, ubLp);
        layout.addView(updateBox);

        layout.addView(downloadCard("安全版", SAFE_DESC, SAFE_URL,
                "daimeng-wechat-8.0.79-safe.apk", KEY_SAFE_VER, true));
        layout.addView(downloadCard("全功能版", FULL_DESC, FULL_URL,
                "daimeng-wechat-8.0.79-full.apk", KEY_FULL_VER, false));

        TextView tip = bodyView("安装前请先备份聊天记录，再卸载原版微信，否则聊天记录会丢失。");
        tip.setGravity(Gravity.CENTER);
        tip.setTextColor(COLOR_MUTED);
        LinearLayout.LayoutParams tipLp = matchWrap();
        tipLp.topMargin = dp(18);
        layout.addView(tip, tipLp);

        Button aboutBtn = new Button(this);
        aboutBtn.setText("关于我 / 了解作者");
        aboutBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        aboutBtn.setTextColor(COLOR_PRIMARY_DARK);
        GradientDrawable aboutBg = new GradientDrawable();
        aboutBg.setColor(Color.WHITE);
        aboutBg.setCornerRadius(dp(12));
        aboutBg.setStroke(dp(1), COLOR_CARD_BORDER);
        aboutBtn.setBackground(aboutBg);
        aboutBtn.setPadding(dp(16), dp(14), dp(16), dp(14));
        aboutBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(AUTHOR_URL));
                startActivity(intent);
            }
        });
        LinearLayout.LayoutParams aboutLp = matchWrap();
        aboutLp.topMargin = dp(14);
        layout.addView(aboutBtn, aboutLp);

        Button changeBtn = new Button(this);
        changeBtn.setText("更换卡密");
        changeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        changeBtn.setTextColor(COLOR_MUTED);
        changeBtn.setBackgroundColor(Color.TRANSPARENT);
        changeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .remove(KEY_CARD).remove(KEY_PRODUCT).remove(KEY_EXPIRES).apply();
                showVerify();
            }
        });
        LinearLayout.LayoutParams changeLp = matchWrap();
        changeLp.topMargin = dp(6);
        layout.addView(changeBtn, changeLp);

        root.removeAllViews();
        root.addView(scroll);
        checkForUpdates();
    }

    private LinearLayout downloadCard(String title, String desc, final String url,
                                      final String fileName, final String versionKey,
                                      final boolean isSafe) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams cardLp = matchWrap();
        cardLp.topMargin = dp(16);
        card.setLayoutParams(cardLp);

        TextView t = titleView(title, 18);
        t.setGravity(Gravity.LEFT);
        t.setTextColor(COLOR_PRIMARY_DARK);
        card.addView(t, matchWrap());

        TextView d = bodyView(desc);
        LinearLayout.LayoutParams dLp = matchWrap();
        dLp.topMargin = dp(8);
        card.addView(d, dLp);

        final TextView badge = bodyView("有新版本");
        badge.setTextColor(COLOR_PRIMARY);
        badge.setGravity(Gravity.LEFT);
        badge.setVisibility(View.GONE);
        LinearLayout.LayoutParams badgeLp = matchWrap();
        badgeLp.topMargin = dp(6);
        card.addView(badge, badgeLp);

        final TextView released = bodyView("");
        released.setTextColor(COLOR_MUTED);
        released.setGravity(Gravity.LEFT);
        released.setVisibility(View.GONE);
        LinearLayout.LayoutParams rLp = matchWrap();
        rLp.topMargin = dp(4);
        card.addView(released, rLp);
        if (isSafe) {
            safeBadge = badge;
            safeReleased = released;
        } else {
            fullBadge = badge;
            fullReleased = released;
        }

        final TextView progressText = bodyView("");
        progressText.setTextColor(COLOR_MUTED);
        progressText.setGravity(Gravity.CENTER);
        progressText.setVisibility(View.GONE);
        LinearLayout.LayoutParams pLp = matchWrap();
        pLp.topMargin = dp(8);
        card.addView(progressText, pLp);

        final Button dlBtn = pinkButton("下载安装");
        if (isSafe) {
            safeDlBtn = dlBtn;
        } else {
            fullDlBtn = dlBtn;
        }
        dlBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlBtn.setEnabled(false);
                progressText.setVisibility(View.VISIBLE);
                progressText.setText("正在下载…");
                downloadApk(url, fileName, dlBtn, progressText, versionKey);
            }
        });
        LinearLayout.LayoutParams bLp = matchWrap();
        bLp.topMargin = dp(12);
        card.addView(dlBtn, bLp);
        return card;
    }

    // ---------- 下载与安装 ----------

    // 下载支持断点续传 + 自动重试：300MB 大包走隧道中途一断就得从头下，
    // 永远下不完；保留已下部分、按 Range 续传，5 次重试都失败才报下载失败。
    private void downloadApk(final String url, final String fileName,
                             final Button btn, final TextView progressText,
                             final String versionKey) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                File dir = new File(getExternalFilesDir(null), "apk");
                if (!dir.exists()) dir.mkdirs();
                File outFile = new File(dir, fileName);
                long done = outFile.exists() ? outFile.length() : 0;
                final int maxAttempts = 5;
                for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                    HttpURLConnection conn = null;
                    InputStream is = null;
                    FileOutputStream fos = null;
                    try {
                        conn = (HttpURLConnection) new URL(url).openConnection();
                        conn.setConnectTimeout(15000);
                        conn.setReadTimeout(60000);
                        if (done > 0) {
                            conn.setRequestProperty("Range", "bytes=" + done + "-");
                        }
                        conn.connect();
                        int status = conn.getResponseCode();
                        if (status == 404) {
                            postProgress(progressText, btn, "该版本即将上线，敬请期待", true);
                            return;
                        }
                        if (status != 200 && status != 206) {
                            postProgress(progressText, btn, "下载失败（" + status + "），请重试", true);
                            return;
                        }
                        long total;
                        if (status == 206) {
                            total = parseTotalFromContentRange(conn.getHeaderField("Content-Range"));
                            if (total <= 0) total = done + conn.getContentLengthLong();
                            if (total <= done) {
                                // 服务器文件变小或已下完，删了重下
                                done = 0;
                                outFile.delete();
                                continue;
                            }
                        } else {
                            // 服务器不支持断点续传，从头下
                            total = conn.getContentLengthLong();
                            if (done > 0) {
                                done = 0;
                                outFile.delete();
                            }
                        }
                        if (total > 0 && done >= total) {
                            finishDownload(outFile, btn, progressText, versionKey);
                            return;
                        }
                        is = conn.getInputStream();
                        fos = new FileOutputStream(outFile, done > 0);
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = is.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                            done += n;
                            if (total > 0) {
                                final int pct = (int) (done * 100 / total);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        progressText.setText("下载中 " + pct + "%");
                                    }
                                });
                            }
                        }
                        fos.flush();
                        if (total > 0 && outFile.length() != total) {
                            throw new java.io.IOException("incomplete: " + outFile.length() + "/" + total);
                        }
                        finishDownload(outFile, btn, progressText, versionKey);
                        return;
                    } catch (Exception e) {
                        if (attempt < maxAttempts) {
                            final int a = attempt;
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    progressText.setText("网络中断，正在续传（第 " + a + " 次）…");
                                }
                            });
                            try {
                                Thread.sleep(2000);
                            } catch (InterruptedException ignored) {
                            }
                            continue;
                        }
                        postProgress(progressText, btn, "下载失败，请检查网络后重试", true);
                        return;
                    } finally {
                        try {
                            if (fos != null) fos.close();
                        } catch (Exception ignored) {
                        }
                        try {
                            if (is != null) is.close();
                        } catch (Exception ignored) {
                        }
                        if (conn != null) conn.disconnect();
                    }
                }
            }
        }).start();
    }

    // Content-Range 形如 "bytes 12345-67890/309054424"，取斜杠后的文件总数
    private long parseTotalFromContentRange(String contentRange) {
        if (contentRange == null) return -1;
        int slash = contentRange.lastIndexOf('/');
        if (slash < 0) return -1;
        try {
            return Long.parseLong(contentRange.substring(slash + 1).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void finishDownload(final File apk, final Button btn, final TextView progressText,
                                final String versionKey) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                progressText.setText("下载完成，正在安装…");
                btn.setEnabled(true);
                if (versionKey != null) {
                    String ver = KEY_SAFE_VER.equals(versionKey) ? serverSafeVer : serverFullVer;
                    if (ver != null && !ver.isEmpty()) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                .edit().putString(versionKey, ver).apply();
                    }
                }
                installApk(apk);
            }
        });
    }

    private void postProgress(final TextView progressText, final Button btn,
                              final String msg, final boolean enableBtn) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                progressText.setText(msg);
                btn.setEnabled(enableBtn);
            }
        });
    }

    private void installApk(File apk) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !getPackageManager().canRequestPackageInstalls()) {
            pendingInstallFile = apk;
            Toast.makeText(this, "请允许安装未知应用后，再点下载安装", Toast.LENGTH_LONG).show();
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, REQ_UNKNOWN_SOURCES);
            return;
        }
        try {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            int sessionId = installer.createSession(params);
            PackageInstaller.Session session = installer.openSession(sessionId);
            OutputStream out = session.openWrite("package", 0, -1);
            InputStream in = new FileInputStream(apk);
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            session.fsync(out);
            out.close();
            in.close();
            Intent intent = new Intent(this, MainActivity.class);
            intent.setAction("com.johnny.daimeng.installer.INSTALL_RESULT");
            PendingIntent pending = PendingIntent.getActivity(this, sessionId, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            session.commit(pending.getIntentSender());
            session.close();
        } catch (Exception e) {
            Toast.makeText(this, "安装失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
