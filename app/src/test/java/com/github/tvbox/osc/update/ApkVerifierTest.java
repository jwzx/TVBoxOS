package com.github.tvbox.osc.update;

import com.github.tvbox.osc.update.ApkVerifier.Info;
import com.github.tvbox.osc.update.ApkVerifier.Result;

public final class ApkVerifierTest {
    private static final String PACKAGE = "app.test";
    private static final Info LOCAL = new Info(PACKAGE, "1.0.16", 17, new String[]{"a", "b"});
    private static final Info NEXT = next("b", "a");

    private static Info next(String... signers) {
        return new Info(PACKAGE, "1.0.17", 18, signers);
    }

    private static void check(Result expected, Info apk, Info installed) {
        verify(expected, (local, retry) -> local ? installed : apk);
    }

    private static void verify(Result expected, ApkVerifier.Reader reader) {
        Result actual = ApkVerifier.verify("v1.0.17", PACKAGE, reader);
        if (actual != expected) throw new AssertionError(expected + " != " + actual);
    }

    public static void main(String[] args) {
        check(Result.OK, NEXT, LOCAL);
        check(Result.PARSE_FAILED, null, LOCAL);
        check(Result.WRONG_PACKAGE, new Info("other", "1.0.17", 18, NEXT.signers), LOCAL);
        check(Result.WRONG_VERSION, new Info(PACKAGE, "1.0.18", 19, NEXT.signers), LOCAL);
        check(Result.WRONG_VERSION, new Info(PACKAGE, "1.0.17", 17, NEXT.signers), LOCAL);
        check(Result.WRONG_VERSION, new Info(PACKAGE, "1.0.17", 16, NEXT.signers), LOCAL);
        check(Result.APK_SIGNATURE_UNREADABLE, next(), LOCAL);
        check(Result.APK_SIGNATURE_UNREADABLE, next("a", null), LOCAL);
        check(Result.APK_SIGNATURE_UNREADABLE, next(""), LOCAL);
        check(Result.INSTALLED_UNREADABLE, NEXT, null);
        check(Result.INSTALLED_UNREADABLE, NEXT, new Info(PACKAGE, "1.0.16", 17, null));
        check(Result.OK, next("a"), new Info(PACKAGE, "1.0.16", 17, new String[]{"a"}));
        check(Result.SIGNATURE_MISMATCH, next("a"), LOCAL);
        check(Result.SIGNATURE_MISMATCH, next("a", "b", "c"), LOCAL);
        verify(Result.OK, (local, retry) -> local ? LOCAL : retry ? NEXT : next());
        verify(Result.OK, (local, retry) -> local ? (retry ? LOCAL : null) : NEXT);
        verify(Result.SIGNATURE_MISMATCH, (local, retry) -> local ? LOCAL : retry ? next("c") : next());
        verify(Result.WRONG_PACKAGE, (local, retry) -> retry
                ? new Info("other", "1.0.17", 18, NEXT.signers) : next());
        verify(Result.SIGNATURE_MISMATCH, (local, retry) -> {
            if (retry) throw new AssertionError("must not retry a signer mismatch");
            return local ? LOCAL : next("different");
        });
    }
}
