package io.sctelemetry.core.config;

import javax.naming.Context;
import javax.naming.InitialContext;
import javax.naming.NamingException;
import java.io.IOException;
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
        Context jndi = jndiEnv();
        Properties file = loadFile();

        host = get(jndi, file,"host", "HOST", "0.0.0.0");
        port = Integer.parseInt(get(jndi, file,"port", "PORT", "8080"));
        baseUrl = get(jndi, file,"base.url", "BASE_URL", "http://localhost:8080").replaceAll("/$", "");
        dataFile = get(jndi, file,"data.file", "DATA_FILE",
                System.getProperty("user.home") + "/sctelemetry-data/data.json");

        String secret = get(jndi, file,"session.secret", "SESSION_SECRET", "");
        if (secret.isBlank()) {
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            secret = HexFormat.of().formatHex(bytes);
            LOG.warning("session.secret not set — using an ephemeral one (logins drop on restart)");
        }
        sessionSecret = secret;

        defaultHistory = Integer.parseInt(get(jndi, file,"default.history", "DEFAULT_HISTORY", "100"));
        maxHistory = Integer.parseInt(get(jndi, file,"max.history", "MAX_HISTORY", "1000"));
        discordClientId = get(jndi, file,"discord.client.id", "DISCORD_CLIENT_ID", "");
        discordClientSecret = get(jndi, file,"discord.client.secret", "DISCORD_CLIENT_SECRET", "");
        sentryDsn = get(jndi, file,"sentry.dsn", "SENTRY_DSN", "");
        sentryEnvironment = get(jndi, file,"sentry.environment", "SENTRY_ENVIRONMENT", "production");
        allowDevLogin = "1".equals(get(jndi, file,"allow.dev.login", "ALLOW_DEV_LOGIN", "0"));

        discordConfigured = !discordClientId.isBlank() && !discordClientSecret.isBlank();
        sentryConfigured = !sentryDsn.isBlank();
        redirectUri = baseUrl + "/auth/discord/callback";
    }

    // ---- lookup chain: JNDI env entry → properties file → system env var → fallback -----

    private static String get(Context jndi, Properties file, String jndiKey, String envKey, String fallback) {
        if (jndi != null) {
            try {
                Object v = jndi.lookup(jndiKey);
                if (v != null && !v.toString().isEmpty()) return v.toString();
            } catch (NamingException ignored) {}
        }
        String v = file.getProperty(jndiKey);
        if (v != null && !v.isEmpty()) return v;
        v = System.getenv(envKey);
        return (v != null && !v.isEmpty()) ? v : fallback;
    }

    private static Properties loadFile() {
        Properties p = new Properties();
        try (var in = Files.newInputStream(PROPS_FILE)) {
            p.load(in);
            LOG.info("Loaded config from " + PROPS_FILE);
        } catch (IOException ignored) {}
        return p;
    }

    private static Context jndiEnv() {
        try {
            return (Context) new InitialContext().lookup("java:comp/env");
        } catch (NamingException e) {
            return null;
        }
    }
}
