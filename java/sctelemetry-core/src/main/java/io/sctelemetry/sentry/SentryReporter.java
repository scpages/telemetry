package io.sctelemetry.sentry;

import com.google.gson.*;
import io.sctelemetry.core.config.Config;
import jakarta.servlet.http.HttpServletRequest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.logging.Logger;

/** Hand-rolled Sentry error reporter using the Sentry envelope protocol.
 *  Only active when SENTRY_DSN is configured. Fire-and-forget via async HTTP. */
public class SentryReporter {

    private static final Logger LOG = Logger.getLogger(SentryReporter.class.getName());

    public final boolean enabled;

    private final Config config;
    private final HttpClient http;
    private final String dsn;
    private final String projectUrl;
    private final String publicKey;

    public SentryReporter(Config config) {
        this.config = config;
        this.enabled = config.sentryConfigured;
        this.dsn = config.sentryDsn;
        if (enabled) {
            this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            URI uri = URI.create(dsn);
            String userInfo = uri.getUserInfo();
            this.publicKey = userInfo != null ? userInfo.split(":")[0] : "";
            this.projectUrl = uri.getScheme() + "://" + uri.getHost()
                    + (uri.getPort() > 0 ? ":" + uri.getPort() : "")
                    + "/api" + uri.getPath() + "/envelope/";
        } else {
            this.http = null;
            this.publicKey = null;
            this.projectUrl = null;
        }
    }

    public void report(Throwable e, HttpServletRequest request) {
        if (!enabled) return;
        try {
            String envelope = buildEnvelope(e, request);
            send(envelope);
        } catch (Exception ex) {
            LOG.warning("Failed to build Sentry report: " + ex.getMessage());
        }
    }

    private String buildEnvelope(Throwable e, HttpServletRequest request) {
        Gson gson = new Gson();
        String eventId = UUID.randomUUID().toString().replace("-", "");

        // Envelope header
        JsonObject envelopeHeader = new JsonObject();
        envelopeHeader.addProperty("event_id", eventId);
        envelopeHeader.addProperty("sent_at", Instant.now().toString());
        envelopeHeader.addProperty("dsn", dsn);

        // Item header
        JsonObject itemHeader = new JsonObject();
        itemHeader.addProperty("type", "event");
        itemHeader.addProperty("content_type", "application/json");

        // Event body
        JsonObject event = new JsonObject();
        event.addProperty("event_id", eventId);
        event.addProperty("timestamp", Instant.now().toString());
        event.addProperty("platform", "java");
        event.addProperty("environment", config.sentryEnvironment);
        event.addProperty("release", config.appVersion);
        event.addProperty("server_name", java.net.InetAddress.getLoopbackAddress().getHostName());

        // Exception
        JsonArray exceptions = new JsonArray();
        JsonObject exc = new JsonObject();
        exc.addProperty("type", e.getClass().getName());
        exc.addProperty("value", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());

        // Stacktrace
        JsonArray frames = new JsonArray();
        for (StackTraceElement el : e.getStackTrace()) {
            JsonObject frame = new JsonObject();
            frame.addProperty("filename", el.getFileName());
            frame.addProperty("module", el.getClassName());
            frame.addProperty("function", el.getMethodName());
            frame.addProperty("lineno", el.getLineNumber());
            frame.addProperty("in_app", !el.getClassName().startsWith("java.")
                    && !el.getClassName().startsWith("jakarta.")
                    && !el.getClassName().startsWith("org.apache."));
            frames.add(frame);
        }
        JsonObject stacktrace = new JsonObject();
        stacktrace.add("frames", frames);
        exc.add("stacktrace", stacktrace);
        exceptions.add(exc);

        JsonObject exceptionWrapper = new JsonObject();
        exceptionWrapper.add("values", exceptions);
        event.add("exception", exceptionWrapper);

        // Request context (no cookies or auth headers)
        if (request != null) {
            JsonObject req = new JsonObject();
            req.addProperty("method", request.getMethod());
            req.addProperty("url", request.getRequestURL().toString());
            JsonObject headers = new JsonObject();
            headers.addProperty("User-Agent", request.getHeader("User-Agent"));
            req.add("headers", headers);
            event.add("request", req);
        }

        return gson.toJson(envelopeHeader) + "\n"
                + gson.toJson(itemHeader) + "\n"
                + gson.toJson(event) + "\n";
    }

    private void send(String envelope) {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(projectUrl))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/x-sentry-envelope")
                .header("X-Sentry-Auth", "Sentry sentry_version=7, sentry_key=" + publicKey)
                .POST(HttpRequest.BodyPublishers.ofString(envelope))
                .build();
        http.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                .exceptionally(ex -> { LOG.warning("Sentry send failed: " + ex.getMessage()); return null; });
    }
}
