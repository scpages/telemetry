package io.sctelemetry.web;

import io.sctelemetry.core.auth.DiscordClient;
import io.sctelemetry.core.auth.SessionService;
import io.sctelemetry.core.config.Config;
import io.sctelemetry.core.store.Store;
import io.sctelemetry.sentry.SentryReporter;
import jakarta.servlet.ServletContext;

/** Static accessors for singletons stored on the ServletContext. */
public final class AppContext {

    public static Config config(ServletContext ctx) { return (Config) ctx.getAttribute("config"); }
    public static Store store(ServletContext ctx) { return (Store) ctx.getAttribute("store"); }
    public static SessionService session(ServletContext ctx) { return (SessionService) ctx.getAttribute("session"); }
    public static DiscordClient discord(ServletContext ctx) { return (DiscordClient) ctx.getAttribute("discord"); }
    public static SentryReporter sentry(ServletContext ctx) { return (SentryReporter) ctx.getAttribute("sentry"); }
}
