package com.github.tvbox.osc.update;

import java.util.regex.Pattern;

final class ReleaseVersion {
    static final String RELEASES = "https://gitee.com/jwzx1117/TVBoxOS/releases";
    private static final Pattern VERSION = Pattern.compile("v?[0-9]{1,9}(\\.[0-9]{1,9}){2}");

    private ReleaseVersion() {
    }

    static boolean isStableVersion(String value) {
        return VERSION.matcher(value).matches();
    }

    static boolean isNewer(String tag, String installed) {
        if (!isStableVersion(tag) || !isStableVersion(installed)) return false;
        String[] remote = versionNumber(tag).split("\\.");
        String[] local = versionNumber(installed).split("\\.");
        for (int i = 0; i < local.length; i++) {
            int difference = Integer.parseInt(remote[i]) - Integer.parseInt(local[i]);
            if (difference != 0) return difference > 0;
        }
        return false;
    }

    static boolean isDownloadUrl(String tag, String name, String url) {
        if (!isStableVersion(tag)) return false;
        String expectedName = "TVBox-" + versionNumber(tag) + "-release-signed.apk";
        return expectedName.equals(name) && (RELEASES + "/download/" + tag + "/" + name).equals(url);
    }

    static boolean isDownloadOrigin(String scheme, String host, int port) {
        return "https".equals(scheme) && port == 443
                && ("gitee.com".equals(host) || "foruda.gitee.com".equals(host));
    }

    static boolean matchesApkName(String tag, String name) {
        return isStableVersion(tag) && versionNumber(tag).equals(name);
    }

    static boolean matchesApkVersion(String tag, String name, long apkCode, long installedCode) {
        return matchesApkName(tag, name) && apkCode > installedCode;
    }

    private static String versionNumber(String tag) {
        return tag.startsWith("v") ? tag.substring(1) : tag;
    }
}
