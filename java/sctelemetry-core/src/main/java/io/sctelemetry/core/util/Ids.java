package io.sctelemetry.core.util;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

public final class Ids {

    private static final SecureRandom RNG = new SecureRandom();

    public static String id() {
        return UUID.randomUUID().toString();
    }

    /** 24 random bytes as 48 hex chars — used for bearer tokens and read keys. */
    public static String secret() {
        byte[] bytes = new byte[24];
        RNG.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /** 9 random bytes as 12 base64url chars — used for group invite codes. */
    public static String inviteCode() {
        byte[] bytes = new byte[9];
        RNG.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
