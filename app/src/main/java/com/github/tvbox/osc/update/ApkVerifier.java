package com.github.tvbox.osc.update;

import java.util.Arrays;
import java.util.HashSet;

/** 校验结果与 Android 的包信息读取分开，避免把解析失败误判为签名冲突。 */
final class ApkVerifier {
    enum Result {
        OK, INVALID_CONTENT, INCOMPLETE, PARSE_FAILED, WRONG_PACKAGE, WRONG_VERSION,
        INSTALLED_UNREADABLE, APK_SIGNATURE_UNREADABLE, SIGNATURE_MISMATCH
    }

    static final class Info {
        final String packageName;
        final String version;
        final long code;
        final String[] signers;

        Info(String packageName, String version, long code, String[] signers) {
            this.packageName = packageName;
            this.version = version;
            this.code = code;
            this.signers = signers;
        }

        boolean hasSigners() {
            if (signers == null || signers.length == 0) return false;
            for (String signer : signers) if (signer == null || signer.isEmpty()) return false;
            return true;
        }
    }

    interface Reader {
        Info read(boolean installed, boolean fallback);
    }

    static Result verify(String tag, String packageName, Reader reader) {
        Info apk = reader.read(false, false);
        Result problem = checkIdentity(tag, packageName, apk);
        if (problem != Result.OK && problem != Result.PARSE_FAILED) return problem;
        if (apk == null || !apk.hasSigners()) {
            apk = reader.read(false, true);
            problem = checkIdentity(tag, packageName, apk);
            if (problem != Result.OK) return problem;
        }
        if (!apk.hasSigners()) return Result.APK_SIGNATURE_UNREADABLE;

        Info installed = reader.read(true, false);
        if (installed == null || !installed.hasSigners()) installed = reader.read(true, true);
        if (installed == null || !packageName.equals(installed.packageName) || !installed.hasSigners()) {
            return Result.INSTALLED_UNREADABLE;
        }
        if (!ReleaseVersion.matchesApkVersion(tag, apk.version, apk.code, installed.code)) {
            return Result.WRONG_VERSION;
        }
        // 已经读到的签名不再改用其他接口，必须完整匹配所有签名者。
        return new HashSet<>(Arrays.asList(installed.signers)).equals(new HashSet<>(Arrays.asList(apk.signers)))
                ? Result.OK : Result.SIGNATURE_MISMATCH;
    }

    private static Result checkIdentity(String tag, String packageName, Info apk) {
        if (apk == null || apk.packageName == null || apk.version == null) return Result.PARSE_FAILED;
        if (!packageName.equals(apk.packageName)) return Result.WRONG_PACKAGE;
        return ReleaseVersion.matchesApkName(tag, apk.version)
                ? Result.OK : Result.WRONG_VERSION;
    }
}
