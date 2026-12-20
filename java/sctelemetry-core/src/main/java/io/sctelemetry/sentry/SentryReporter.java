package io.sctelemetry.sentry;

import io.sctelemetry.core.config.Config;
import io.sentry.Sentry;
import io.sentry.protocol.Request;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Map;
import java.util.logging.Logger;

/** Reports exceptions to Sentry through the Sentry Java SDK.
 *  The SDK jar is not bundled in the WAR: Tomcat mounts it at runtime from the
 *  shared-libs directory, so each web app gets its own SDK state.
 *  Disabled when sentry.dsn is blank or the SDK jar is missing from the runtime,
 *  so a Sentry problem never stops the app starting. */
public class SentryReporter {

    private static final Logger LOG = Logger.getLogger(SentryReporter.class.getName());

    public final boolean enabled;

    public SentryReporter(Config config) {
        this.enabled = config.sentryConfigured && init(config);
    }

    private static boolean init(Config config) {
        try {
            Sentry.init(options -> {
                options.setDsn(config.sentryDsn);
                options.setEnvironment(config.sentryEnvironment);
                options.setRelease(config.appVersion);
                options.addInAppInclude("io.sctelemetry");
                options.setTag("app", "sctelemetry");
                // Both are JVM-wide hooks that would be shared with every other web app in Tomcat.
                options.setEnableUncaughtExceptionHandler(false);
                options.setEnableShutdownHook(false);
            });
            return true;
        } catch (LinkageError | IllegalArgumentException e) {
            LOG.warning("Sentry disabled: " + e);
            return false;
        }
    }

    public void report(Throwable e, HttpServletRequest request) {
        if (!enabled) return;
        Sentry.captureException(e, scope -> {
            Request sentryRequest = new Request();
            sentryRequest.setUrl(request.getRequestURL().toString());
            sentryRequest.setMethod(request.getMethod());
            String userAgent = request.getHeader("User-Agent");
            if (userAgent != null) sentryRequest.setHeaders(Map.of("User-Agent", userAgent));
            scope.setRequest(sentryRequest);
        });
    }

    public void close() {
        if (enabled) Sentry.close();
    }
}
