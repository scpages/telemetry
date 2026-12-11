package io.sctelemetry.core.auth;

import io.sctelemetry.core.config.Config;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/** Stateless signed-cookie sessions (HMAC-SHA256). Format matches the Node.js implementation
 *  so cookies created by either runtime are mutually valid. */
public class SessionService {

    private static final String COOKIE = "sid";
    private static final int MAX_AGE = 30 * 24 * 3600;      // 30 days

    private final byte[] keyBytes;
    private final boolean secure;

    public SessionService(Config config) {
        keyBytes = config.sessionSecret.getBytes(StandardCharsets.UTF_8);
        secure = config.baseUrl.startsWith("https://");
    }

    // ---- login session --------------------------------------------------

    public void setSession(HttpServletResponse response, String userId) {
        String value = userId + ":" + (System.currentTimeMillis() / 1000L);
        setCookie(response, COOKIE, sign(value), MAX_AGE);
    }

    public void clearSession(HttpServletResponse response) {
        setCookie(response, COOKIE, "", 0);
    }

    public String userIdFrom(HttpServletRequest request) {
        String raw = cookieValue(request, COOKIE);
        String value = unsign(raw);
        if (value == null) return null;
        int colon = value.indexOf(':');
        if (colon < 1) return null;
        String userId = value.substring(0, colon);
        long issued = parseLong(value.substring(colon + 1));
        if (System.currentTimeMillis() / 1000L - issued > MAX_AGE) return null;
        return userId;
    }

    // ---- OAuth CSRF state -----------------------------------------------

    public String makeState() {
        byte[] bytes = new byte[12];
        new SecureRandom().nextBytes(bytes);
        String value = HexFormat.of().formatHex(bytes) + ":" + (System.currentTimeMillis() / 1000L);
        return sign(value);
    }

    public boolean checkState(String state) {
        String value = unsign(state);
        if (value == null) return false;
        int colon = value.lastIndexOf(':');
        if (colon < 0) return false;
        long issued = parseLong(value.substring(colon + 1));
        return System.currentTimeMillis() / 1000L - issued < 600;   // 10 minutes
    }

    // ---- cookie helpers -------------------------------------------------

    public void setOAuthStateCookie(HttpServletResponse response, String state) {
        setCookie(response, "oauth_state", state, 600);
    }

    public void clearOAuthStateCookie(HttpServletResponse response) {
        setCookie(response, "oauth_state", "", 0);
    }

    public String getOAuthStateCookie(HttpServletRequest request) {
        return cookieValue(request, "oauth_state");
    }

    // ---- internals ------------------------------------------------------

    private String sign(String value) {
        String mac = hmac(value);
        return value + "." + mac;
    }

    private String unsign(String signed) {
        if (signed == null || signed.isBlank()) return null;
        int dot = signed.lastIndexOf('.');
        if (dot < 0) return null;
        String value = signed.substring(0, dot);
        String mac = signed.substring(dot + 1);
        String expected = hmac(value);
        if (!timingSafeEqual(mac, expected)) return null;
        return value;
    }

    private String hmac(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keyBytes, "HmacSHA256"));
            byte[] digest = mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    private static boolean timingSafeEqual(String a, String b) {
        byte[] ba = a.getBytes(StandardCharsets.UTF_8);
        byte[] bb = b.getBytes(StandardCharsets.UTF_8);
        if (ba.length != bb.length) return false;
        int diff = 0;
        for (int i = 0; i < ba.length; i++) diff |= (ba[i] ^ bb[i]);
        return diff == 0;
    }

    private static String cookieValue(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (name.equals(c.getName())) return c.getValue();
        }
        return null;
    }

    private void setCookie(HttpServletResponse response, String name, String value, int maxAge) {
        StringBuilder sb = new StringBuilder();
        sb.append(name).append("=").append(value);
        sb.append("; Path=/");
        sb.append("; Max-Age=").append(maxAge);
        sb.append("; SameSite=Lax; HttpOnly");
        if (secure) sb.append("; Secure");
        response.addHeader("Set-Cookie", sb.toString());
    }

    private static long parseLong(String s) {
        try { return Long.parseLong(s); } catch (NumberFormatException e) { return 0L; }
    }
}
