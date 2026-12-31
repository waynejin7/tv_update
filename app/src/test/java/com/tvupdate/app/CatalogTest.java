package com.tvupdate.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class CatalogTest {
    private Catalog entry(String fields) throws Exception {
        return Catalog.parse("[{\"package\":\"com.example.tv\"," + fields + "}]").get("com.example.tv");
    }

    @Test public void homeStatusDistinguishesAvailableCurrentAndUnknownVersions() throws Exception {
        assertEquals("可更新  v1.10.0", Catalog.status("1.9.9", "v1.10.0"));
        assertEquals("已是最新", Catalog.status("v1.0.0", "1.0.0"));
        assertEquals("本机版本较新", Catalog.status("2.0.0", "1.0.0"));
        assertEquals("待核对  v2.0.0", Catalog.status("preview", "v2.0.0"));
        assertEquals("待核对  nightly", Catalog.status("1.0.0", "nightly"));
        assertEquals("可安装  v1.0.0", Catalog.status(null, "v1.0.0"));
        assertEquals("版本未知", Catalog.status("1.0.0", ""));
        assertEquals("2.0.0", entry("\"file\":\"app.apk\",\"version\":\"2.0.0\"").version);
    }

    @Test public void onlyOfferDownloadsForMissingOrOlderApps() {
        assertTrue(Catalog.needsDownload(null, ""));
        assertTrue(Catalog.needsDownload("1.2.3", "v1.2.4"));
        assertFalse(Catalog.needsDownload("1.2.3", "v1.2.3"));
        assertFalse(Catalog.needsDownload("1.2.3", "1.2.2"));
        assertFalse(Catalog.needsDownload("1.2.3", ""));
        assertFalse(Catalog.needsDownload("nightly", "1.2.4"));
    }

    @Test public void localVersionSeparatesMissingHiddenAndUnreadablePackages() {
        assertEquals("未安装", new AppUpdates.Entry("TV", "a.b", null, null, true).versionLabel());
        assertEquals("未检测到", new AppUpdates.Entry("TV", "a.b", null, null, false).versionLabel());
        assertEquals("未检测到", new AppUpdates.Entry("TV", "a.b", "", null, false).versionLabel());
        assertEquals("1.2.3", new AppUpdates.Entry("TV", "a.b", "1.2.3", null, false).versionLabel());
    }

    @Test public void directFileUsesRepositoryAndEscapedPath() throws Exception {
        String hash = "a".repeat(64);
        Catalog app = entry("\"file\":\"电视 BT#.apk\",\"sha256\":\"" + hash + "\"");
        assertEquals(Catalog.ROOT + "apks/%E7%94%B5%E8%A7%86%20BT%23.apk", app.localFile().url);
        assertEquals("sha256:" + hash, app.localFile().digest);
    }

    @Test public void rejectAmbiguousOrInvalidSources() {
        for (String fields : new String[]{"\"file\":\"../other.apk\"", "\"file\":\"folder/a.apk\"",
                "\"file\":\"app.apk\",\"repository\":\"a/b\"", "\"repository\":\"https://github.com/a/b\"",
                "\"file\":\"app.apk\",\"sha256\":\"123\"", "\"file\":\"app.zip\"", "\"name\":\"Empty\""}) {
            assertThrows(IllegalArgumentException.class, () -> entry(fields));
        }
        String row = "{\"package\":\"com.example.tv\",\"file\":\"a.apk\"}";
        assertThrows(IllegalArgumentException.class, () -> Catalog.parse("[" + row + "," + row + "]"));
    }

    @Test public void releaseFilterNeverSubstitutesOtherBuilds() throws Exception {
        ReleaseInfo release = ReleaseInfo.parse("{\"assets\":["
                + "{\"name\":\"old.apk\",\"browser_download_url\":\"https://github.com/a/b/old.apk\"},"
                + "{\"name\":\"tv.apk\",\"browser_download_url\":\"https://github.com/a/b/tv.apk\"}]}");
        String repo = "\"repository\":\"a/b\"";
        assertEquals(2, entry(repo).select(release).size());
        assertEquals("tv.apk", entry(repo + ",\"asset\":\"tv.apk\"").select(release).get(0).name);
        assertThrows(IllegalArgumentException.class,
                () -> entry(repo + ",\"asset\":\"missing.apk\"").select(release));
    }
}
