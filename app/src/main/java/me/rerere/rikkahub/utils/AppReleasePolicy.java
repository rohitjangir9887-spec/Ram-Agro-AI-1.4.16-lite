package me.rerere.rikkahub.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Accept only this fork's version-code tags and stable APK metadata. Never downloads/installs. */
public final class AppReleasePolicy {
    public static final String REPOSITORY = "rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite";
    public static final String RELEASE_HISTORY = "https://github.com/" + REPOSITORY + "/releases";
    public static final String LATEST_API = "https://api.github.com/repos/" + REPOSITORY + "/releases/latest";
    public static final long MAX_APK_BYTES = 110_000_000L;

    private static final Pattern RELEASE_TAG = Pattern.compile("v([0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}-lite)-v([1-9][0-9]{0,8})");
    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-fA-F]{64}");

    private AppReleasePolicy() {}

    public static int versionCodeOrInvalid(String tag) {
        if (tag == null) return -1;
        Matcher matcher = RELEASE_TAG.matcher(tag);
        return matcher.matches() ? Integer.parseInt(matcher.group(2)) : -1;
    }

    public static boolean isEligibleAsset(String tag, String name, String url, long size, String digest, String abi) {
        if (tag == null || abi == null || name == null || url == null || digest == null
                || size <= 0 || size > MAX_APK_BYTES || !DIGEST.matcher(digest).matches()) return false;
        Matcher matcher = RELEASE_TAG.matcher(tag);
        if (!matcher.matches()) return false;
        if (!abi.equals("arm64-v8a") && !abi.equals("armeabi-v7a") && !abi.equals("x86_64") && !abi.equals("x86")) return false;
        String version = matcher.group(1);
        String prefix = "RamAgroAI_" + version + "_stable-";
        if (!name.equals(prefix + abi + "-release.apk") && !name.equals(prefix + "universal-release.apk")) return false;
        return url.equals(RELEASE_HISTORY + "/download/" + tag + "/" + name);
    }

    /** Wall-clock changes must not suppress future checks forever. */
    public static boolean isDue(long now, long lastAttempt, long intervalMillis) {
        return lastAttempt <= 0 || now < lastAttempt || now - lastAttempt >= intervalMillis;
    }
}
