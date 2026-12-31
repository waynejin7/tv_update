package com.tvupdate.app;

import android.app.Activity;
import android.app.Dialog;
import android.widget.ProgressBar;
import android.widget.Toast;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

public final class MainActivity extends Activity implements AppUpdates.Listener {
    private static final String DEFAULT_REPO = "chinasoul/BT";
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private ApkDownloader downloader;
    private LocalApiServer api;
    private TextView apiView;
    private DownloadWindow window;
    private int selfCheck;
    private AlertDialog updatePrompt;
    private AppUpdates updates;
    private LinearLayout applications;
    private TextView catalogLabel;
    private final Map<String, TextView> states = new HashMap<>();
    private final Map<String, List<ReleaseInfo.ApkAsset>> packages = new HashMap<>();
    private final Map<String, Button> actions = new HashMap<>();
    private volatile String status = "就绪";
    private volatile String sourceRepo;
    private File readyFile;
    private String readyName;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("tv_update", MODE_PRIVATE);
        sourceRepo = prefs.getString("source_repo", DEFAULT_REPO);
        downloader = new ApkDownloader(this);
        api = new LocalApiServer(this::handleApi);
        makeScreen();
        restoreReady();
    }

    @Override protected void onStart() {
        super.onStart();
        applications.removeAllViews();
        catalogLabel.setText("正在读取应用…");
        updates = new AppUpdates(this, this);
        updates.start();
        checkSelfUpdate(false);
        try {
            api.start();
            apiView.setText("局域网推送   http://" + localIp() + ":8765");
        } catch (Exception e) {
            apiView.setText("局域网推送启动失败：" + e.getMessage());
        }
    }

    @Override protected void onStop() {
        updates.stop();
        selfCheck++;
        if (updatePrompt != null) updatePrompt.dismiss();
        api.stop();
        super.onStop();
    }

    @Override protected void onDestroy() {
        downloader.close();
        network.shutdownNow();
        if (window != null) window.dismiss();
        super.onDestroy();
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showMenu();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private File[] downloadedFiles() {
        File folder = new File(getFilesDir(), "apks");
        File[] files = folder.listFiles(file -> file.isFile()
                && file.getName().matches("[0-9a-fA-F-]{36}\\.apk"));
        return files == null ? new File[0] : files;
    }

    private void showMenu() {
        File[] files = downloadedFiles();
        Map<String, Runnable> items = new java.util.LinkedHashMap<>();
        items.put("检查自身更新", () -> checkSelfUpdate(true));
        if (files.length > 0) {
            items.put("清理安装包（" + files.length + " 个）", () ->
                    new AlertDialog.Builder(this).setTitle("清理安装包")
                            .setMessage("删除本程序下载的 " + files.length + " 个 APK，包括待安装的文件。已安装的应用不受影响。")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("清理", (d, which) -> clearDownloads(files)).show());
        }
        if (readyFile != null && readyFile.isFile()) {
            items.put("安装已下载的 APK", () -> {
                window = new DownloadWindow(readyName);
                window.complete();
            });
        }
        items.put("手动查询 APK", this::checkTargetRelease);
        items.put("使用方法", () -> new AlertDialog.Builder(this).setTitle("使用方法")
                .setMessage("方向键选择应用，按 OK 下载或重试。\n\n电脑或手机可向屏幕显示的地址 POST /api/v1/download 推送 APK 链接，或 PUT /api/v1/source 更改手动查询仓库。局域网接口未设置密码。")
                .setPositiveButton("知道了", null).show());
        String[] labels = items.keySet().toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("菜单")
                .setItems(labels, (dialog, index) -> items.get(labels[index]).run()).show();
    }

    private void clearDownloads(File[] files) {
        if (downloader.isBusy()) {
            setStatus("下载进行中，请稍后清理");
            return;
        }
        int deleted = 0;
        for (File file : files) {
            if (file.delete()) deleted++;
        }
        if (readyFile != null && !readyFile.exists()) {
            readyFile = null;
            readyName = null;
            prefs.edit().remove("ready_path").remove("ready_name").apply();
        }
        setStatus("已清理 " + deleted + " 个安装包" +
                (deleted == files.length ? "" : "，部分文件未能删除"));
    }

    private static final int INK = 0xfff2f6fa;
    private static final int MUTED = 0xffa8b6c8;
    private static final int BASE = 0xff101720;
    private static final int ACCENT = 0xff82e8d1;

    private void makeScreen() {
        LinearLayout screen = column();
        screen.setPadding(dp(48), dp(24), dp(48), dp(20));
        screen.setBackgroundColor(BASE);
        setContentView(screen);

        LinearLayout header = row();
        screen.addView(header);
        TextView title = text("电视 APK 更新", 26, INK);
        title.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.tv_download, 0, 0, 0);
        title.setCompoundDrawablePadding(dp(12));
        header.addView(title, flex());
        hint(header, "方向键", "移动");
        hint(header, "OK", "确认");
        hint(header, "菜单", "选项");
        hint(header, "返回", "退出");

        LinearLayout info = row();
        info.setPadding(0, dp(12), 0, dp(12));
        catalogLabel = text("正在读取应用…", 15, MUTED);
        info.addView(catalogLabel, flex());
        apiView = text("", 15, MUTED);
        info.addView(apiView);
        screen.addView(info);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalFadingEdgeEnabled(false);
        LinearLayout content = column();
        scroll.addView(content);
        LinearLayout.LayoutParams area = new LinearLayout.LayoutParams(-1, 0, 1);

        screen.addView(scroll, area);

        LinearLayout labels = row();
        labels.setPadding(dp(20), dp(4), dp(20), dp(8));
        labels.addView(text("应用", 15, MUTED), flex());
        labels.addView(text("本机版本", 15, MUTED), dp(156), -2);
        labels.addView(text("状态", 15, MUTED), dp(196), -2);
        labels.addView(new View(this), dp(112), -2);
        content.addView(labels);
        applications = column();
        content.addView(applications);

    }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private LinearLayout row() {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }

    private LinearLayout.LayoutParams flex() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    private TextView text(String value, int sp, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setFontFeatureSettings("tnum");
        view.setTextLocale(java.util.Locale.SIMPLIFIED_CHINESE);
        return view;
    }

    private GradientDrawable surface(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(2), stroke);
        return shape;
    }

    private void hint(LinearLayout parent, String key, String label) {
        TextView cap = text(key, 14, INK);
        cap.setBackground(surface(0xff273342, 4, 0));
        cap.setPadding(dp(6), dp(2), dp(6), dp(2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.leftMargin = dp(16);
        parent.addView(cap, params);
        parent.addView(text(" " + label, 14, MUTED));
    }

    private void interactive(View view, Runnable onClick) {
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, surface(0xff5fbfae, 8, INK));
        bg.addState(new int[]{android.R.attr.state_focused}, surface(ACCENT, 8, INK));
        bg.addState(new int[]{}, surface(0xff293748, 8, 0));
        view.setBackground(bg);
        view.setFocusable(true);
        view.setMinimumHeight(dp(52));
        view.setPadding(dp(20), dp(8), dp(20), dp(8));
        view.setOnClickListener(v -> onClick.run());
    }

    private ColorStateList foreground() {
        return new ColorStateList(new int[][]{
                {android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}
        }, new int[]{BASE, BASE, INK});
    }

    private Button action(String value, Runnable onClick) {
        Button button = new Button(this);
        button.setText(value);
        button.setTextSize(18);
        button.setAllCaps(false);
        button.setTextColor(foreground());
        button.setStateListAnimator(null);
        button.setMinWidth(dp(168));
        interactive(button, onClick);
        return button;
    }

    private void setStatus(String text) {
        status = text;
        if (!"就绪".equals(text)) Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void checkTargetRelease() {
        String repo = sourceRepo;
        setStatus("正在查询安装包…");
        network.execute(() -> {
            try {
                ReleaseInfo release = ReleaseInfo.parse(Net.latestRelease(repo));
                runOnUiThread(() -> showRelease(repo, release));
            } catch (Exception e) {
                runOnUiThread(() -> setStatus("查询失败：" + message(e)));
            }
        });
    }

    private void showRelease(String repo, ReleaseInfo release) {
        if (!repo.equals(sourceRepo)) return;
        if (release.apks.isEmpty()) {
            setStatus("最新 Release " + release.tag + " 没有 APK 附件");
            return;
        }
        choosePackage(null, release.apks);
    }

    private void choosePackage(String id, List<ReleaseInfo.ApkAsset> files) {
        String[] labels = new String[files.size()];
        for (int i = 0; i < files.size(); i++) {
            ReleaseInfo.ApkAsset file = files.get(i);
            labels[i] = file.name + (file.size < 0 ? "" : "    " + file.sizeLabel());
        }
        setStatus("请选择要下载的 APK");
        new AlertDialog.Builder(this).setTitle("下载 APK")
                .setItems(labels, (dialog, i) -> download(id, files.get(i)))
                .setNegativeButton("取消", (dialog, i) -> setStatus("就绪")).show();
    }

    private void download(String id, ReleaseInfo.ApkAsset apk) {
        startDownload(apk.url, apk.name, apk.digest, false, id);
    }

    private void checkSelfUpdate(boolean manual) {
        if (manual) Toast.makeText(this, "正在检查自身更新…", Toast.LENGTH_SHORT).show();
        int request = ++selfCheck;
        network.execute(() -> {
            try {
                ReleaseInfo release = Net.release(BuildConfig.SELF_REPO, "tv-update.apk", "app-release.apk");
                runOnUiThread(() -> {
                    if (request == selfCheck && !isFinishing() && window == null) showSelfRelease(release, manual);
                });
            } catch (Exception error) {
                if (manual) runOnUiThread(() -> {
                    if (request == selfCheck && !isFinishing() && window == null)
                        showCheckResult("检查失败：" + message(error));
                });
            }
        });
    }

    private void showCheckResult(String result) {
        updatePrompt = new AlertDialog.Builder(this).setTitle("检查自身更新")
                .setMessage("当前版本 " + BuildConfig.VERSION_NAME + "\n" + result)
                .setPositiveButton("知道了", null).show();
    }

    private void showSelfRelease(ReleaseInfo release, boolean manual) {
        if (!ReleaseInfo.comparable(release.tag)) {
            if (manual) showCheckResult("无法识别发布版本 " + release.tag);
            return;
        }
        if (!ReleaseInfo.isNewerTag(release.tag, BuildConfig.VERSION_NAME)) {
            if (manual) showCheckResult("已是最新版本");
            return;
        }
        ReleaseInfo.ApkAsset selected = release.selfUpdateApk();
        if (selected == null) {
            if (manual) showCheckResult("版本 " + release.tag + " 缺少更新安装包");
            return;
        }
        updatePrompt = new AlertDialog.Builder(this).setTitle("发现本程序更新")
                .setMessage("当前版本 " + BuildConfig.VERSION_NAME + "，GitHub Release " + release.tag
                        + "。现在下载更新 APK？")
                .setNegativeButton("稍后", null)
                .setPositiveButton("下载", (dialog, which) -> startDownload(selected.url,
                        selected.name, selected.digest, true))
                .show();
    }

    @Override public void show(String origin, Map<String, AppUpdates.Entry> entries) {
        boolean focus = applications.getChildCount() == 0 || applications.hasFocus();
        applications.removeAllViews();
        states.clear();
        packages.clear();
        actions.clear();
        catalogLabel.setText(entries.size() + " 个应用" + (origin.equals("在线清单") ? "" : "    ·    " + origin));
        for (AppUpdates.Entry entry : entries.values()) {
            LinearLayout item = row();
            interactive(item, () -> select(entry));
            LinearLayout identity = column();
            identity.setDuplicateParentStateEnabled(true);
            identity.addView(cell(entry.name, 18));
            identity.addView(cell(entry.id, 13));
            item.addView(identity, flex());
            item.addView(cell(entry.versionLabel(), 16), dp(156), -2);
            Catalog source = entry.source;
            TextView state = cell(source == null ? "未配置" : "检查中…", 16);
            states.put(entry.id, state);
            item.addView(state, dp(196), -2);
            Button button = action("下载", () -> select(entry));
            button.setFocusable(false);
            button.setMinimumHeight(dp(40));
            button.setMinHeight(dp(40));
            button.setPadding(0, 0, 0, 0);
            button.setBackground(surface(BASE, 8, 0));
            button.setTextColor(ACCENT);
            button.setVisibility(View.INVISIBLE);
            actions.put(entry.id, button);
            item.addView(button, dp(112), dp(40));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = dp(8);
            applications.addView(item, params);
        }
        if (focus && applications.getChildCount() > 0)
            applications.getChildAt(0).requestFocus();
    }

    private TextView cell(String value, int size) {
        TextView view = text(value, size, INK);
        view.setTextColor(foreground());
        view.setDuplicateParentStateEnabled(true);
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setPadding(0, 0, dp(8), 0);
        return view;
    }

    @Override public void result(AppUpdates.Entry entry, String status,
                                 List<ReleaseInfo.ApkAsset> files) {
        states.get(entry.id).setText(status);
        packages.put(entry.id, files);
        actions.get(entry.id).setVisibility(files != null && !files.isEmpty()
                ? View.VISIBLE : View.INVISIBLE);
    }

    private void select(AppUpdates.Entry entry) {
        List<ReleaseInfo.ApkAsset> files = packages.get(entry.id);
        if (files == null) return;
        if (files.isEmpty()) {
            packages.remove(entry.id);
            states.get(entry.id).setText("检查中…");
            updates.retry(entry);
        } else if (files.size() == 1) {
            download(entry.id, files.get(0));
        } else {
            choosePackage(entry.id, files);
        }
    }

    private boolean startDownload(String url, String name, String digest, boolean selfUpdate) {
        return startDownload(url, name, digest, selfUpdate, null);
    }

    private boolean startDownload(String url, String name, String digest, boolean selfUpdate,
                                  String expectedPackage) {
        if (window != null || isFinishing() || isDestroyed()) return false;
        try {
            DownloadWindow next = new DownloadWindow(name);
            if (!downloader.start(url, name, digest, selfUpdate, expectedPackage, next)) return false;
            window = next;
            status = "开始下载：" + name;
            next.open();
            return true;
        } catch (Exception e) {
            downloader.cancel();
            window = null;
            setStatus("无法下载：" + message(e));
            return false;
        }
    }

    private final class DownloadWindow extends Dialog implements ApkDownloader.Listener {
        private final TextView heading;
        private final TextView detail;
        private final ProgressBar progress;
        private final Button cancel;
        private final Button install;

        DownloadWindow(String name) {
            super(MainActivity.this);
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
            setCanceledOnTouchOutside(false);
            LinearLayout body = column();
            body.setPadding(dp(28), dp(24), dp(28), dp(24));
            body.setBackground(surface(0xff1b2634, 16, 0));
            heading = text("正在下载", 23, INK);
            body.addView(heading);
            TextView file = text(name, 17, MUTED);
            file.setMaxLines(2);
            file.setEllipsize(android.text.TextUtils.TruncateAt.END);
            file.setPadding(0, dp(8), 0, dp(16));
            body.addView(file);
            progress = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
            progress.setProgressTintList(ColorStateList.valueOf(ACCENT));
            progress.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
            progress.setIndeterminate(true);
            body.addView(progress, -1, dp(12));
            detail = text("正在连接…", 16, INK);
            detail.setPadding(0, dp(8), 0, dp(20));
            body.addView(detail);
            LinearLayout buttons = row();
            buttons.setGravity(Gravity.END);
            body.addView(buttons);
            cancel = action("取消", this::cancel);
            buttons.addView(cancel);
            install = action("安装", MainActivity.this::installReady);
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
            gap.leftMargin = dp(12);
            buttons.addView(install, gap);
            install.setVisibility(View.GONE);
            setContentView(body);
            getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            setOnCancelListener(dialog -> {
                if (downloader.isBusy()) {
                    downloader.cancel();
                    status = "已取消下载";
                }
            });
            setOnDismissListener(dialog -> {
                if (window == this) window = null;
            });
        }

        void open() {
            show();
            getWindow().setLayout(Math.min(dp(480), (int) (getResources().getDisplayMetrics().widthPixels * .9)), -2);
            cancel.requestFocus();
        }

        @Override public void onProgress(String value, int percent) {
            status = value;
            detail.setText(value);
            progress.setIndeterminate(percent < 0);
            if (percent >= 0) progress.setProgress(percent);
            if (percent == 100) heading.setText("正在校验");
        }

        @Override public void onSuccess(File file, String name, boolean self) {
            readyFile = file;
            readyName = name;
            prefs.edit().putString("ready_path", file.getAbsolutePath())
                    .putString("ready_name", name).apply();
            complete();
        }

        void complete() {
            if (!isShowing()) open();
            heading.setText("下载完成");
            status = "下载完成：" + readyName;
            progress.setIndeterminate(false);
            progress.setProgress(100);
            detail.setText("已校验，按「安装」继续");
            cancel.setText("关闭");
            install.setVisibility(View.VISIBLE);
            install.requestFocus();
        }

        @Override public void onFailure(String error) {
            status = "下载失败：" + error;
            heading.setText("下载失败");
            progress.setVisibility(View.GONE);
            detail.setText(error);
            cancel.setText("关闭");
        }
    }

    private void restoreReady() {
        String path = prefs.getString("ready_path", "");
        File file = new File(path);
        File folder = new File(getFilesDir(), "apks");
        if (!path.isEmpty() && file.isFile() && file.getParentFile().equals(folder)) {
            readyFile = file;
            readyName = prefs.getString("ready_name", "APK");
        }
    }

    private void installReady() {
        if (readyFile == null || !readyFile.isFile()) {
            setStatus("已下载的 APK 不存在，请重新下载");
            return;
        }
        if (!getPackageManager().canRequestPackageInstalls()) {
            setStatus("请先允许本应用安装未知来源，然后回来再次按安装");
            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            try { startActivity(settings); }
            catch (Exception e) { setStatus("无法打开安装权限设置：" + message(e)); }
            return;
        }
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(ApkProvider.uriFor(readyFile),
                "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(install);
            if (window != null) window.dismiss();
        }
        catch (Exception e) { setStatus("无法打开系统安装界面：" + message(e)); }
    }

    private LocalApiServer.Reply handleApi(String method, String path, String body) throws Exception {
        if ("GET".equals(method) && "/api/v1/status".equals(path)) {
            return new LocalApiServer.Reply(200, new JSONObject()
                    .put("status", status).put("repository", sourceRepo)
                    .put("downloading", downloader.isBusy()));
        }
        if ("PUT".equals(method) && "/api/v1/source".equals(path)) {
            String repo = new JSONObject(body).getString("repository").trim();
            if (!Net.validRepo(repo)) throw new IllegalArgumentException("repository 须为 owner/repo");
            prefs.edit().putString("source_repo", repo).commit();
            sourceRepo = repo;
            runOnUiThread(() -> {
                setStatus("已修改手动查询仓库");
            });
            return new LocalApiServer.Reply(200, new JSONObject().put("repository", repo));
        }
        if ("POST".equals(method) && "/api/v1/download".equals(path)) {
            JSONObject payload = new JSONObject(body);
            String url = payload.getString("url");
            if (!Net.validApkUrl(url)) throw new IllegalArgumentException("url 须为 HTTP 或 HTTPS 链接");
            if (downloader.isBusy())
                return new LocalApiServer.Reply(409, new JSONObject().put("error", "download busy"));
            String name = new URL(url).getPath();
            name = name.substring(name.lastIndexOf('/') + 1);
            if (name.isEmpty()) name = "推送的 APK";
            String digest = payload.optString("sha256", "");
            if (!digest.isEmpty() && !digest.matches("(?i)[0-9a-f]{64}"))
                throw new IllegalArgumentException("sha256 须为 64 位十六进制值");
            String finalName = name;
            String finalDigest = digest.isEmpty() ? "" : "sha256:" + digest;
            CountDownLatch started = new CountDownLatch(1);
            AtomicBoolean accepted = new AtomicBoolean(false);
            runOnUiThread(() -> {
                try { accepted.set(startDownload(url, finalName, finalDigest, false)); }
                finally { started.countDown(); }
            });
            if (!started.await(5, TimeUnit.SECONDS))
                return new LocalApiServer.Reply(503, new JSONObject().put("error", "TV UI unavailable"));
            if (!accepted.get())
                return new LocalApiServer.Reply(409, new JSONObject().put("error", "download not started"));
            return new LocalApiServer.Reply(202, new JSONObject().put("accepted", true));
        }
        return new LocalApiServer.Reply(404, new JSONObject().put("error", "not found"));
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static String localIp() {
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (java.net.InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address && address.isSiteLocalAddress())
                        return address.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return "电视的局域网 IP";
    }
}
