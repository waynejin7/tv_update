package com.tvupdate.app;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

final class Catalog {
    static final String ROOT = "https://raw.githubusercontent.com/"
            + BuildConfig.SELF_REPO
            + "/main/";
    final String id, name, repository, asset, file, digest, version;

    private Catalog(JSONObject row) throws Exception {
        id = row.getString("package");
        name = row.optString("name", id).trim();
        repository = row.optString("repository", "");
        asset = row.optString("asset", "");
        version = row.optString("version", "").trim();
        file = row.optString("file", "");
        String hash = row.optString("sha256", "");
        digest = hash.isEmpty() ? "" : "sha256:" + hash;
        if (!id.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
                || name.isEmpty() || file.isEmpty() == repository.isEmpty()
                || (!repository.isEmpty() && (!Net.validRepo(repository) || !hash.isEmpty()))
                || (!file.isEmpty() && (!apkName(file) || !asset.isEmpty()))
                || (!asset.isEmpty() && !apkName(asset))
                || (!hash.isEmpty() && !hash.matches("[0-9a-fA-F]{64}")))
            throw new IllegalArgumentException("无效应用配置：" + id);
    }

    private static boolean apkName(String value) {
        return value.matches("(?i)[^/\\\\\\p{Cntrl}]+\\.apk");
    }

    static boolean needsDownload(String installed, String remote) {
        return installed == null || (ReleaseInfo.comparable(installed)
                && ReleaseInfo.isNewerTag(remote, installed));
    }

    static String status(String installed, String remote) {
        if (installed == null) return ("可安装  " + remote).trim();
        if (!ReleaseInfo.comparable(installed) || !ReleaseInfo.comparable(remote))
            return remote.isEmpty() ? "版本未知" : "待核对  " + remote;
        if (ReleaseInfo.isNewerTag(remote, installed)) return "可更新  " + remote;
        return ReleaseInfo.isNewerTag(installed, remote) ? "本机版本较新" : "已是最新";
    }

    static Map<String, Catalog> parse(String json) throws Exception {
        JSONArray rows = new JSONArray(json);
        Map<String, Catalog> apps = new LinkedHashMap<>();
        for (int i = 0; i < rows.length(); i++) {
            Catalog entry = new Catalog(rows.getJSONObject(i));
            if (apps.put(entry.id, entry) != null)
                throw new IllegalArgumentException("包名重复：" + entry.id);
        }
        return apps;
    }

    ReleaseInfo.ApkAsset localFile() throws Exception {
        String path = URLEncoder.encode(file, "UTF-8").replace("+", "%20");
        return new ReleaseInfo.ApkAsset(file, ROOT + "apks/" + path, -1, digest);
    }

    List<ReleaseInfo.ApkAsset> select(ReleaseInfo release) {
        List<ReleaseInfo.ApkAsset> matches = new ArrayList<>();
        for (ReleaseInfo.ApkAsset apk : release.apks) {
            if (asset.isEmpty() || asset.equals(apk.name)) matches.add(apk);
        }
        if (matches.isEmpty()) throw new IllegalArgumentException("没有匹配的 APK " + asset);
        return matches;
    }
}
