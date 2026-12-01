package com.github.tvbox.osc.update;

public final class ReleaseVersionTest {
    public static void main(String[] args) {
        check(ReleaseVersion.isNewer("v1.0.10", "1.0.9"), "numeric order");
        check(ReleaseVersion.isNewer("v2.0.0", "1.99.99"), "major version");
        check(!ReleaseVersion.isNewer("v1.0.1", "1.0.1"), "same version");
        check(!ReleaseVersion.isNewer("v1.0.0", "1.0.1"), "no rollback");
        check(!ReleaseVersion.isNewer("v1.0.2-beta", "1.0.1"), "skip preview");
        check(!ReleaseVersion.isNewer("v1.0.9999999999", "1.0.1"), "reject overflow");

        String tag = "v1.0.2";
        String name = "TVBox-1.0.2-release-signed.apk";
        String path = "/jwzx1117/TVBoxOS/releases/download/" + tag + "/" + name;
        check(ReleaseVersion.isDownloadUrl(tag, name, "https://gitee.com" + path), "official APK");
        check(!ReleaseVersion.isDownloadUrl(tag, name, "http://gitee.com" + path), "require HTTPS");
        check(!ReleaseVersion.isDownloadUrl(tag, name, "https://gitee.com.evil.example" + path), "reject other hosts");
        check(!ReleaseVersion.isDownloadUrl(tag, name, "https://gitee.com" + path + "?file=other"), "reject query");
        check(!ReleaseVersion.isDownloadUrl(tag, "other.apk", "https://gitee.com" + path), "match APK name");
        check(!ReleaseVersion.isDownloadUrl("v1.0.3", name, "https://gitee.com" + path), "match release tag");

        check(ReleaseVersion.isDownloadOrigin("https", "gitee.com", 443), "release origin");
        check(ReleaseVersion.isDownloadOrigin("https", "foruda.gitee.com", 443), "attachment origin");
        check(!ReleaseVersion.isDownloadOrigin("http", "foruda.gitee.com", 80), "reject downgraded attachment");
        check(!ReleaseVersion.isDownloadOrigin("https", "gitee.com.evil.example", 443), "reject unrelated attachment host");
        check(!ReleaseVersion.isDownloadOrigin("https", "foruda.gitee.com", 8443), "reject alternate attachment port");

        check(ReleaseVersion.matchesApkVersion("v1.0.4", "1.0.4", 5, 4), "accept matching new APK");
        check(!ReleaseVersion.matchesApkVersion("v1.0.4", "1.0.5", 6, 4), "reject APK from a different release");
        check(!ReleaseVersion.matchesApkVersion("v1.0.4", "1.0.4", 4, 4), "require newer Android version code");
        check(!ReleaseVersion.matchesApkVersion("v1.0.4", null, 5, 4), "reject missing version name");
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
