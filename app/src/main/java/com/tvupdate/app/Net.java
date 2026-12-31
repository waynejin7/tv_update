package com.tvupdate.app;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Collections;
import java.nio.charset.StandardCharsets;

final class Net {
    private Net() {}

    private static final class RateLimit extends java.io.IOException {
        RateLimit() { super("GitHub API 查询额度已用完，请稍后重试"); }
    }

    static ReleaseInfo release(String repo, String asset, String... alternatives) throws Exception {
        try {
            return ReleaseInfo.parse(latestRelease(repo));
        } catch (RateLimit error) {
            if (asset.isEmpty()) throw error;
            // A named asset can still be resolved via GitHub's public latest-release redirect.
            String base = "https://github.com/" + repo + "/releases/";
            HttpURLConnection link = head(base + "latest");
            String tag;
            try {
                link.setInstanceFollowRedirects(false);
                int code = link.getResponseCode();
                String location = link.getHeaderField("Location");
                if (code / 100 != 3 || location == null || !location.startsWith(base + "tag/"))
                    throw error;
                tag = location.substring((base + "tag/").length());
                if (!tag.matches("[A-Za-z0-9_.+-]+") || tag.contains("..")) throw error;
            } finally {
                link.disconnect();
            }
            String prefix = base + "download/" + tag + "/";
            for (int i = 0; i <= alternatives.length; i++) {
                String name = i == 0 ? asset : alternatives[i - 1];
                String url = prefix + URLEncoder.encode(name, "UTF-8").replace("+", "%20");
                try {
                    return new ReleaseInfo(tag, tag, Collections.singletonList(
                            new ReleaseInfo.ApkAsset(name, url, fileSize(url), "")));
                } catch (java.io.FileNotFoundException missing) {
                    if (i == alternatives.length) throw missing;
                }
            }
            throw error;
        }
    }

    private static HttpURLConnection head(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("HEAD");
        c.setUseCaches(false);
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent", "tv-update-android");
        return c;
    }

    static long fileSize(String url) throws Exception {
        HttpURLConnection c = head(url);
        try {
            if (c.getResponseCode() == 404) throw new java.io.FileNotFoundException("附件不存在");
            if (c.getResponseCode() != 200 || c.getContentLengthLong() == 0)
                throw new java.io.IOException("无法访问安装包");
            return c.getContentLengthLong();
        } finally {
            c.disconnect();
        }
    }

    static String latestRelease(String repo) throws Exception {
        if (!validRepo(repo)) throw new IllegalArgumentException("GitHub 仓库须为 owner/repo");
        return read("https://api.github.com/repos/" + repo + "/releases/latest");
    }

    static String read(String url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(20000);
        connection.setUseCaches(false);
        connection.setRequestProperty("Cache-Control", "no-cache");
        if ("api.github.com".equals(connection.getURL().getHost())) {
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("X-GitHub-Api-Version", "2026-03-10");
        }
        connection.setRequestProperty("User-Agent", "tv-update-android");
        try {
            int code = connection.getResponseCode();
            if (code == 429 || (code == 403 && "0".equals(connection.getHeaderField("X-RateLimit-Remaining")))) {
                throw new RateLimit();
            }
            if (code != 200) throw new IllegalStateException("GitHub 返回 HTTP " + code);
            try (InputStream in = connection.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > 2 * 1024 * 1024) throw new IllegalStateException("Release 信息过大");
                    out.write(buffer, 0, n);
                }
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            connection.disconnect();
        }
    }

    static boolean validRepo(String repo) {
        return repo != null && repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")
                && !repo.contains("..");
    }

    static boolean validApkUrl(String raw) {
        try {
            URL url = new URL(raw);
            String scheme = url.getProtocol();
            return ("https".equals(scheme) || "http".equals(scheme))
                    && url.getHost() != null && !url.getHost().isEmpty()
                    && url.getUserInfo() == null;
        } catch (Exception ignored) {
            return false;
        }
    }
}
