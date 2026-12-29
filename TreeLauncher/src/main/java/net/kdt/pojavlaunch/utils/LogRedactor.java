package net.kdt.pojavlaunch.utils;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Masks credentials before anything reaches the launcher log file.
 *
 * The log is the first thing users share when asking for help, and it used to
 * contain every environment value verbatim plus the full JVM argument list.
 * The old argument loop only skipped the token *after* "--accessToken", so
 * the "--accessToken=&lt;token&gt;" form (and every spelling variant) was
 * written to the log in clear text. Everything log-bound that can carry a
 * secret now goes through here, and Logging redacts again at the file writer
 * so exception messages embedding URLs/arguments are covered too.
 */
public final class LogRedactor {
    public static final String MASK = "***";

    /** Keys whose value is always a credential, in any spelling/casing. */
    private static final Pattern SENSITIVE_KEY = Pattern.compile(
            "(?i)(access[_\\-]?token|auth[_\\-]?session|session[_\\-]?id|refresh[_\\-]?token"
                    + "|id[_\\-]?token|client[_\\-]?secret|api[_\\-]?key|password|passwd|secret"
                    + "|token|credential|private[_\\-]?key)");

    private static final String SENSITIVE_NAME =
            "[A-Za-z0-9_\\-.]*(?:access[_\\-]?token|auth[_\\-]?session"
                    + "|session[_\\-]?id|refresh[_\\-]?token|id[_\\-]?token|client[_\\-]?secret"
                    + "|api[_\\-]?key|password|passwd|secret|token|credential"
                    + "|private[_\\-]?key)[A-Za-z0-9_\\-.]*";

    /** key=value / key:value / "key":"value" forms, incl. --accessToken=, -Dfoo.token=, JSON. */
    private static final Pattern KEY_VALUE = Pattern.compile(
            "(?i)(--?|\\b)(\"?)" + "(" + SENSITIVE_NAME + ")" + "(\")?"
                    + "(\\s*[=:]\\s*)(\"[^\"]*\"|'[^']*'|\\S+)");

    /** --flag value form (space separator only for dashed flags, not prose). */
    private static final Pattern FLAG_VALUE = Pattern.compile(
            "(?i)(--+)(" + SENSITIVE_NAME + ")(\\s+)(\"[^\"]*\"|'[^']*'|\\S+)");

    private static final Pattern AUTH_HEADER = Pattern.compile("(?i)\\b(Bearer|Basic)\\s+\\S+");

    /** https://user:password@host userinfo in URLs embedded in errors. */
    private static final Pattern URL_USERINFO = Pattern.compile(
            "(?i)(\\b[a-z][a-z0-9+.-]*://[^\\s/:@]+:)([^\\s/@]+)(@)");

    /** JWTs (Microsoft/Xbox tokens) even when they appear without a key. */
    private static final Pattern JWT = Pattern.compile(
            "\\beyJ[A-Za-z0-9_\\-]{8,}\\.[A-Za-z0-9_\\-]{8,}\\.[A-Za-z0-9_\\-]{4,}\\b");

    private LogRedactor() {
    }

    public static boolean isSensitiveKey(String key) {
        return key != null && SENSITIVE_KEY.matcher(key).find();
    }

    /** Mask an environment value: whole value for sensitive keys, patterns otherwise. */
    public static String maskEnvValue(String key, String value) {
        if (value == null) return "null";
        if (isSensitiveKey(key)) return MASK;
        return redact(value);
    }

    /** Redact every credential pattern in free text (argument strings, env dumps). */
    public static String redact(String text) {
        if (text == null) return "null";
        String out = KEY_VALUE.matcher(text).replaceAll("$1$2$3$4$5" + MASK);
        out = FLAG_VALUE.matcher(out).replaceAll("$1$2$3" + MASK);
        out = AUTH_HEADER.matcher(out).replaceAll("$1 " + MASK);
        out = URL_USERINFO.matcher(out).replaceAll("$1" + MASK + "$3");
        out = JWT.matcher(out).replaceAll(MASK);
        return out;
    }

    /**
     * Redact one argument for logging. Returns null when this argument is the
     * bare value of a preceding sensitive flag and must not be logged at all;
     * callers pass the previous argument so "--accessToken &lt;value&gt;" is covered.
     */
    public static String redactArg(String previousArg, String arg) {
        if (arg == null) return "null";
        if (previousArg != null && isSensitiveFlag(previousArg) && !arg.startsWith("-")) {
            return null;
        }
        return redact(arg);
    }

    /**
     * True for a flag like --accessToken / --access-token / --password whose value
     * is the next argument, including the "--accessToken=" empty-value form.
     */
    public static boolean isSensitiveFlag(String arg) {
        if (arg == null) return false;
        int eq = arg.indexOf('=');
        if (eq >= 0 && eq != arg.length() - 1) return false;
        String name = arg.replaceFirst("^-+", "").replaceFirst("=$", "")
                .toLowerCase(Locale.ROOT);
        return SENSITIVE_KEY.matcher(name).find();
    }
}
