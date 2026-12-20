package io.sctelemetry.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Properties;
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

    private static final Path PROPS_FILE = Path.of("/etc/tomcat10/sctelemetry/sctelemetry.properties");

    public Config() {
        Properties bundled = loadBundled();
        Properties file = loadFile();

        host = get(file, bundled,"host", "HOST", "0.0.0.0");
        port = Integer.parseInt(get(file, bundled,"port", "PORT", "8080"));
        baseUrl = get(file, bundled,"base.url", "BASE_URL", "http://localhost:8080").replaceAll("/$", "");
        String dataBase = System.getProperty("catalina.base", System.getProperty("user.home"));
        dataFile = get(file, bundled, "data.file", "DATA_FILE",
                dataBase + "/sctelemetry-data/data.json");

        Path dataDir = Path.of(dataFile).getParent();
        if (dataDir != null && !Files.isDirectory(dataDir)) {
            try {
                Files.createDirectories(dataDir);
                LOG.info("Created data directory " + dataDir);
            } catch (IOException e) {
                LOG.severe("Cannot create data directory " + dataDir + " — "
                        + e.getMessage() + ". Set data.file in config to a writable path.");
            }
        }

        String secret = get(file, bundled,"session.secret", "SESSION_SECRET", "");
        if (secret.isBlank()) {
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            secret = HexFormat.of().formatHex(bytes);
            LOG.warning("session.secret not set — using an ephemeral one (logins drop on restart)");
        }
        sessionSecret = secret;

        defaultHistory = Integer.parseInt(get(file, bundled,"default.history", "DEFAULT_HISTORY", "100"));
        maxHistory = Integer.parseInt(get(file, bundled,"max.history", "MAX_HISTORY", "1000"));
        discordClientId = get(file, bundled,"discord.client.id", "DISCORD_CLIENT_ID", "");
        discordClientSecret = get(file, bundled,"discord.client.secret", "DISCORD_CLIENT_SECRET", "");
        sentryDsn = get(file, bundled,"sentry.dsn", "SENTRY_DSN", "");
        sentryEnvironment = get(file, bundled,"sentry.environment", "SENTRY_ENVIRONMENT", "production");
        allowDevLogin = "1".equals(get(file, bundled,"allow.dev.login", "ALLOW_DEV_LOGIN", "0"));

        discordConfigured = !discordClientId.isBlank() && !discordClientSecret.isBlank();
        sentryConfigured = !sentryDsn.isBlank();
        redirectUri = baseUrl + "/auth/discord/callback";
    }

    // ---- lookup chain: external file → env var → bundled defaults -----

    private static String get(Properties file, Properties bundled, String key, String envKey, String fallback) {
        String v = file.getProperty(key);
        if (v != null && !v.isEmpty()) return v;
        v = System.getenv(envKey);
        if (v != null && !v.isEmpty()) return v;
        v = bundled.getProperty(key);
        if (v != null && !v.isEmpty()) return v;
        return fallback;
    }

    private static Properties loadFile() {
        Properties p = new Properties();
        try (var in = Files.newInputStream(PROPS_FILE)) {
            p.load(in);
            LOG.info("Loaded config from " + PROPS_FILE);
        } catch (IOException ignored) {}
        return p;
    }

    private static Properties loadBundled() {
        Properties p = new Properties();
        try (InputStream in = Config.class.getResourceAsStream("/sctelemetry.properties")) {
            if (in != null) p.load(in);
        } catch (IOException ignored) {}
        return p;
    }
}
