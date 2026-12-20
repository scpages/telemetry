package io.sctelemetry.web;

import io.sctelemetry.core.auth.DiscordClient;
import io.sctelemetry.core.auth.SessionService;
import io.sctelemetry.core.config.Config;
import io.sctelemetry.core.store.Store;
import io.sctelemetry.sentry.SentryReporter;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import java.util.logging.Logger;

/** Initialises application-scoped singletons and stores them on the ServletContext. */
public class AppContextListener implements ServletContextListener {

    private static final Logger LOG = Logger.getLogger(AppContextListener.class.getName());

    @Override
    public void contextInitialized(ServletContextEvent sce) {
        ServletContext ctx = sce.getServletContext();

        Config config = new Config();
        Store store = new Store(config);
        SessionService session = new SessionService(config);
        DiscordClient discord = new DiscordClient(config);
        SentryReporter sentry = new SentryReporter(config);

        ctx.setAttribute("config", config);
        ctx.setAttribute("store", store);
        ctx.setAttribute("session", session);
        ctx.setAttribute("discord", discord);
        ctx.setAttribute("sentry", sentry);

        LOG.info(config.appName + " v" + config.appVersion + " starting");
        LOG.info("  discord login: " + (config.discordConfigured ? "configured" : "NOT configured")
                + (config.allowDevLogin ? ", dev-login ON" : ""));
        LOG.info("  sentry: " + (sentry.enabled ? "on (" + config.sentryEnvironment + ")" : "off"));
        LOG.info("  data file: " + config.dataFile);
    }

    @Override
    public void contextDestroyed(ServletContextEvent sce) {
        AppContext.sentry(sce.getServletContext()).close();
    }
}
