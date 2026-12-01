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
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
