package io.sctelemetry.core.config;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.logging.Logger;

public final class Config {

    private static final Logger LOG = Logger.getLogger(Config.class.getName());

    public final String host;
    public final int port;
    public final String baseUrl;
    public final String dataFile;
    public final String sessionSecret;
    public final int defaultHistory;
    public final int maxHistory;
    public final String discordClientId;
    public final String discordClientSecret;
    public final String sentryDsn;
    public final String sentryEnvironment;
    public final boolean allowDevLogin;

    public final String appName = "SCTelemetry Web";
    public final String appTagline = "Telemetry collector for Star Citizen";
    public final String appVersion = "1.0.0";
    public final String appRepo = "https://github.com/scpages/telemetry";
    public final String apiPrefix = "/api/v1";

    public final boolean discordConfigured;
    public final boolean sentryConfigured;
    public final String redirectUri;

    public Config() {
        host = env("HOST", "0.0.0.0");
        port = Integer.parseInt(env("PORT", "8080"));
        baseUrl = env("BASE_URL", "http://localhost:8080").replaceAll("/$", "");
        dataFile = env("DATA_FILE", System.getProperty("user.home") + "/sctelemetry-data/data.json");

        String secret = env("SESSION_SECRET", "");
        if (secret.isBlank()) {
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            secret = HexFormat.of().formatHex(bytes);
            LOG.warning("SESSION_SECRET not set — using an ephemeral one (logins drop on restart)");
        }
        sessionSecret = secret;

        defaultHistory = Integer.parseInt(env("DEFAULT_HISTORY", "100"));
        maxHistory = Integer.parseInt(env("MAX_HISTORY", "1000"));
        discordClientId = env("DISCORD_CLIENT_ID", "");
        discordClientSecret = env("DISCORD_CLIENT_SECRET", "");
        sentryDsn = env("SENTRY_DSN", "");
        sentryEnvironment = env("SENTRY_ENVIRONMENT", "production");
        allowDevLogin = "1".equals(env("ALLOW_DEV_LOGIN", "0"));

        discordConfigured = !discordClientId.isBlank() && !discordClientSecret.isBlank();
        sentryConfigured = !sentryDsn.isBlank();
        redirectUri = baseUrl + "/auth/discord/callback";
    }

    private static String env(String name, String fallback) {
        String v = System.getenv(name);
        return (v != null && !v.isEmpty()) ? v : fallback;
    }
}
