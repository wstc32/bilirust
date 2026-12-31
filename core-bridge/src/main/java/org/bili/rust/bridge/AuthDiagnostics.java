package org.bili.rust.bridge;

import android.util.Log;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sanitized diagnostic logging helper for QR login, authorization confirmation, and polling.
 *
 * <p>Uses {@link Log#w(String, String)} so release builds and OEM ROM logd filters retain entries
 * (proguard only strips {@code Log.v}/{@code Log.d}). Never logs credentials, cookies, csrf,
 * tokens, auth codes, qrcode keys, or URLs.
 */
public final class AuthDiagnostics {
    public static final String TAG = "BiliAuth";

    private static final Pattern ERROR_CODE_PATTERN =
            Pattern.compile("(?<![A-Za-z0-9_])(-?\\d{3,6})(?![A-Za-z0-9_])");
    private static final Pattern LONG_TOKEN_PATTERN =
            Pattern.compile("[A-Za-z0-9_\\-]{24,}");
    private static final Pattern SAFE_FLAVOR_PATTERN =
            Pattern.compile("[A-Za-z0-9_]{1,24}");

    private AuthDiagnostics() {}

    public static String extractErrorCode(String message) {
        if (message == null || message.isEmpty()) {
            return "none";
        }
        Matcher m = ERROR_CODE_PATTERN.matcher(message);
        if (m.find()) {
            return m.group(1);
        }
        return "none";
    }

    public static String safeReason(String message) {
        if (message == null) {
            return "none";
        }
        String trimmed = message.trim();
        if (trimmed.isEmpty()) {
            return "none";
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.contains("://")
                || lower.contains("?")
                || lower.contains("=")
                || lower.contains("sessdata")
                || lower.contains("bili_jct")
                || lower.contains("csrf")
                || lower.contains("access_key")
                || lower.contains("access_token")
                || lower.contains("refresh_token")
                || lower.contains("auth_code")
                || lower.contains("qrcode_key")
                || lower.contains("cookie")
                || LONG_TOKEN_PATTERN.matcher(trimmed).find()) {
            return "redacted";
        }
        String normalized = trimmed.replaceAll("\\s+", "_");
        if (normalized.length() > 48) {
            return normalized.substring(0, 48);
        }
        return normalized;
    }

    public static String safeFlavor(String flavor) {
        if (flavor == null) {
            return "unknown";
        }
        String trimmed = flavor.trim();
        if (SAFE_FLAVOR_PATTERN.matcher(trimmed).matches()) {
            return trimmed;
        }
        return "unknown";
    }

    public static String formatConfirmEnter(boolean loggedIn, boolean authCodePath) {
        return "confirm_enter logged_in=" + loggedIn + " auth_code_path=" + authCodePath;
    }

    public static boolean isNotLoggedInError(String message) {
        if ("-101".equals(extractErrorCode(message))) {
            return true;
        }
        return message != null
                && (message.contains("账号未登录") || message.contains("未登录"));
    }

    public static String formatConfirmTap(boolean loggedIn, boolean authCodePath) {
        return "confirm_tap logged_in=" + loggedIn + " auth_code_path=" + authCodePath;
    }

    public static String formatEnvChoice(String choice, boolean authCodePath) {
        String safeChoice = "unknown";
        if ("public".equals(choice) || "secure".equals(choice) || "abandon".equals(choice)) {
            safeChoice = choice;
        }
        return "env_choice choice=" + safeChoice + " auth_code_path=" + authCodePath;
    }

    public static String formatAuthorizeResult(
            boolean success, boolean authCodePath, boolean publicEnv, String errorMessage) {
        String base = "authorize result=" + (success ? "success" : "error")
                + " auth_code_path=" + authCodePath
                + " public_env=" + publicEnv;
        if (success) {
            return base;
        }
        return base
                + " code=" + extractErrorCode(errorMessage)
                + " err=" + safeReason(errorMessage);
    }

    public static String formatRepoConfirmStart(boolean publicEnv, boolean authCodePath) {
        return "repo_confirm_qr stage=start public_env=" + publicEnv
                + " auth_code_path=" + authCodePath;
    }

    public static String formatRepoConfirmResult(
            boolean success, boolean publicEnv, String errorMessage) {
        String base = "repo_confirm_qr stage=native result=" + (success ? "success" : "error")
                + " public_env=" + publicEnv;
        if (success) {
            return base;
        }
        return base
                + " code=" + extractErrorCode(errorMessage)
                + " err=" + safeReason(errorMessage);
    }

    public static String formatQrGenerate(String flavor, boolean success, String errorMessage) {
        String base = "qr_generate flavor=" + safeFlavor(flavor)
                + " result=" + (success ? "success" : "error");
        if (success) {
            return base;
        }
        return base + " code=" + extractErrorCode(errorMessage);
    }

    public static String formatQrPoll(String flavor, long code, boolean loggedIn) {
        return "qr_poll flavor=" + safeFlavor(flavor)
                + " code=" + code
                + " logged_in=" + loggedIn;
    }

    public static String formatQrPollError(String flavor, String errorMessage) {
        return "qr_poll flavor=" + safeFlavor(flavor)
                + " result=error code=" + extractErrorCode(errorMessage);
    }

    private static void emitWarn(String message) {
        try {
            Log.w(TAG, message);
        } catch (Throwable ignored) {
            // Safe no-op in pure JVM unit tests or restricted environments.
        }
    }

    public static void logConfirmEnter(boolean loggedIn, boolean authCodePath) {
        emitWarn(formatConfirmEnter(loggedIn, authCodePath));
    }

    public static void logConfirmTap(boolean loggedIn, boolean authCodePath) {
        emitWarn(formatConfirmTap(loggedIn, authCodePath));
    }

    public static void logEnvChoice(String choice, boolean authCodePath) {
        emitWarn(formatEnvChoice(choice, authCodePath));
    }

    public static void logAuthorizeResult(
            boolean success, boolean authCodePath, boolean publicEnv, String errorMessage) {
        emitWarn(formatAuthorizeResult(success, authCodePath, publicEnv, errorMessage));
    }

    public static void logRepoConfirmStart(boolean publicEnv, boolean authCodePath) {
        emitWarn(formatRepoConfirmStart(publicEnv, authCodePath));
    }

    public static void logRepoConfirmResult(
            boolean success, boolean publicEnv, String errorMessage) {
        emitWarn(formatRepoConfirmResult(success, publicEnv, errorMessage));
    }

    public static void logQrGenerate(String flavor, boolean success, String errorMessage) {
        emitWarn(formatQrGenerate(flavor, success, errorMessage));
    }

    public static void logQrPoll(String flavor, long code, boolean loggedIn) {
        emitWarn(formatQrPoll(flavor, code, loggedIn));
    }

    public static void logQrPollError(String flavor, String errorMessage) {
        emitWarn(formatQrPollError(flavor, errorMessage));
    }
}
