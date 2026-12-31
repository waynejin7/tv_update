package com.tvupdate.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class AppUpdates {
    interface Listener {
        void show(String origin, Map<String, Entry> entries);
        void result(Entry entry, String status, List<ReleaseInfo.ApkAsset> files);
    }

    private final Activity activity;
    private final Listener listener;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean stopped;

    AppUpdates(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
    }

    void start() { worker.execute(this::load); }

    void stop() {
        stopped = true;
        worker.shutdownNow();
    }

    static final class Entry {
        final String name, id, version;
        final Catalog source;
        final boolean absenceConfirmed;

        Entry(String name, String id, String version, Catalog source, boolean absenceConfirmed) {
            this.name = name;
            this.id = id;
            this.version = version;
            this.source = source;
            this.absenceConfirmed = absenceConfirmed;
        }

        String versionLabel() {
            if (absenceConfirmed) return "未安装";
            return version == null || version.isEmpty() ? "未检测到" : version;
        }
    }

    private Entry lookup(PackageManager pm, String id, String name, Catalog source, boolean launched) {
        try {
            PackageInfo pkg = pm.getPackageInfo(id, 0);
            String version = pkg.versionName;
            if (version == null || version.trim().isEmpty()) version = "";
            return new Entry(pkg.applicationInfo.loadLabel(pm).toString(), id, version, source, false);
        } catch (PackageManager.NameNotFoundException absent) {
            // Android 11+ may hide packages except those explicitly declared in <queries>.
            boolean visible = android.os.Build.VERSION.SDK_INT < 30 || id.equals("com.chinasoul.bt");
            return new Entry(name, id, launched ? "" : null, source, visible && !launched);
        } catch (SecurityException restricted) {
            return new Entry(name, id, "", source, false);
        }
    }

    private void load() {
        try {
            SharedPreferences prefs = activity.getSharedPreferences("catalog", 0);
            String origin = "在线清单";
            Map<String, Catalog> sources;
            try {
                String json = Net.read(Catalog.ROOT + "catalog/apps.json");
                sources = Catalog.parse(json);
                prefs.edit().putString(Catalog.ROOT, json).apply();
            } catch (Exception error) {
                String cached = prefs.getString(Catalog.ROOT, null);
                origin = "清单刷新失败，使用" + (cached == null ? "内置清单" : "缓存");
                if (cached == null) {
                    try (InputStream in = activity.getAssets().open("apps.json");
                         Scanner scanner = new Scanner(in, "UTF-8")) {
                        cached = scanner.useDelimiter("\\A").next();
                    }
                }
                sources = Catalog.parse(cached);
            }
            PackageManager pm = activity.getPackageManager();
            Map<String, Entry> entries = new LinkedHashMap<>();
            for (Catalog source : sources.values()) {
                if (activity.getPackageName().equals(source.id)) continue;
                entries.put(source.id, lookup(pm, source.id, source.name, source, false));
            }
            for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
                for (ResolveInfo result : pm.queryIntentActivities(intent, 0)) {
                    String id = result.activityInfo.packageName;
                    if (activity.getPackageName().equals(id)) continue;
                    if (!entries.containsKey(id))
                        entries.put(id, lookup(pm, id, result.loadLabel(pm).toString(), null, true));
                }
            }
            String summary = origin;
            activity.runOnUiThread(() -> {
                if (!stopped) listener.show(summary, entries);
            });
            for (Entry entry : entries.values()) {
                if (stopped) return;
                if (entry.source != null) check(entry);
            }
        } catch (Exception error) {
            activity.runOnUiThread(() -> {
                if (!stopped) listener.show("读取失败：" + error.getMessage(), Collections.emptyMap());
            });
        }
    }

    void retry(Entry entry) {
        if (!stopped) worker.execute(() -> check(entry));
    }

    private void check(Entry entry) {
        Catalog source = entry.source;
        try {
            if (!source.file.isEmpty()) {
                ReleaseInfo.ApkAsset apk = source.localFile();
                Net.fileSize(apk.url);
                available(entry, source.version, Collections.singletonList(apk));
            } else {
                ReleaseInfo release = Net.release(source.repository, source.asset);
                available(entry, release.tag, source.select(release));
            }
        } catch (Exception error) {
            String reason = error.getMessage();
            publish(entry, reason != null && reason.contains("额度") ? "已限流 · 重试" : "检查失败 · 重试",
                    Collections.emptyList());
        }
    }

    private void available(Entry entry, String version, List<ReleaseInfo.ApkAsset> files) {
        // For a dynamically added package Android may hide an existing install.
        String state = entry.version == null && !entry.absenceConfirmed
                ? ("可下载  " + version).trim() : Catalog.status(entry.version, version);
        publish(entry, state,
                Catalog.needsDownload(entry.version, version) ? files : null);
    }

    private void publish(Entry entry, String status, List<ReleaseInfo.ApkAsset> files) {
        activity.runOnUiThread(() -> {
            if (!stopped) listener.result(entry, status, files);
        });
    }
}
