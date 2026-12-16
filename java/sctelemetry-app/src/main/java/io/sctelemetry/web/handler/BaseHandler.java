package io.sctelemetry.web.handler;

import com.google.gson.Gson;
import io.sctelemetry.core.config.Config;
import io.sctelemetry.core.model.User;
import io.sctelemetry.core.store.Store;
import io.sctelemetry.core.auth.SessionService;
import io.sctelemetry.core.auth.DiscordClient;
import io.sctelemetry.web.AppContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.net.URI;
import java.util.Map;

/** Shared helpers available to all handlers. */
public abstract class BaseHandler {

    protected static final Gson GSON = new Gson();

    // ---- singletons from ServletContext ---------------------------------

    protected Config config(HttpServletRequest req) {
        return AppContext.config(req.getServletContext());
    }

    protected Store store(HttpServletRequest req) {
        return AppContext.store(req.getServletContext());
    }

    protected SessionService session(HttpServletRequest req) {
        return AppContext.session(req.getServletContext());
    }

    protected DiscordClient discord(HttpServletRequest req) {
        return AppContext.discord(req.getServletContext());
    }

    protected io.sctelemetry.sentry.SentryReporter sentry(HttpServletRequest req) {
        return AppContext.sentry(req.getServletContext());
    }

    // ---- request helpers ------------------------------------------------

    @SuppressWarnings("unchecked")
    protected String param(HttpServletRequest req, String name) {
        Map<String, String> params = (Map<String, String>) req.getAttribute("params");
        return params != null ? params.getOrDefault(name, "") : "";
    }

    protected String query(HttpServletRequest req, String name) {
        String v = req.getParameter(name);
        return v != null ? v : "";
    }

    protected boolean queryPresent(HttpServletRequest req, String name) {
        return req.getParameterMap().containsKey(name);
    }

    protected User currentUser(HttpServletRequest req) {
        return (User) req.getAttribute("user");
    }

    /** Redirects to /login if the user is not authenticated. Returns null in that case. */
    protected User requireUser(HttpServletRequest req, HttpServletResponse res) throws IOException {
        User user = currentUser(req);
        if (user == null) {
            res.sendRedirect(resolveCtx(req) + "/login");
            return null;
        }
        return user;
    }

    // When accessed via the configured base URL (reverse-proxy mode), the context
    // path is invisible to the browser, so links must not include it.
    protected String resolveCtx(HttpServletRequest req) {
        String ctx = req.getContextPath();
        if (ctx.isEmpty()) return ctx;
        String configuredBaseUrl = config(req).baseUrl;
        if (configuredBaseUrl.isBlank()) return ctx;
        try {
            String configuredHost = URI.create(configuredBaseUrl).getHost();
            return req.getServerName().equalsIgnoreCase(configuredHost) ? "" : ctx;
        } catch (IllegalArgumentException e) {
            return ctx;
        }
    }

    protected String bearer(HttpServletRequest req) {
        String h = req.getHeader("Authorization");
        return (h != null && h.startsWith("Bearer ")) ? h.substring(7).trim() : "";
    }

    // ---- response helpers -----------------------------------------------

    protected void sendJson(HttpServletResponse res, int status, Object value) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json; charset=UTF-8");
        res.getWriter().write(GSON.toJson(value));
    }

    protected void sendHtml(HttpServletResponse res, int status, String html) throws IOException {
        res.setStatus(status);
        res.setContentType("text/html; charset=UTF-8");
        res.getWriter().write(html);
    }

    /** Forward to view.jsp with title/active/body attributes already set. */
    protected void render(HttpServletRequest req, HttpServletResponse res,
                          String title, String active, String body)
            throws ServletException, IOException {
        req.setAttribute("title", title);
        req.setAttribute("active", active);
        req.setAttribute("appVersion", config(req).appVersion);
        req.setAttribute("appTagline", config(req).appTagline);
        req.setAttribute("ctx", resolveCtx(req));
        // user attribute is already on the request (set by RouterFilter)
        req.setAttribute("body", prefixPaths(req, body));
        res.setStatus(HttpServletResponse.SC_OK);
        req.getRequestDispatcher("/WEB-INF/views/view.jsp").forward(req, res);
    }

    protected void renderStatus(HttpServletRequest req, HttpServletResponse res,
                                 int status, String title, String body)
            throws ServletException, IOException {
        req.setAttribute("title", title);
        req.setAttribute("active", "");
        req.setAttribute("appVersion", config(req).appVersion);
        req.setAttribute("appTagline", config(req).appTagline);
        req.setAttribute("ctx", resolveCtx(req));
        req.setAttribute("body", prefixPaths(req, body));
        res.setStatus(status);
        req.getRequestDispatcher("/WEB-INF/views/view.jsp").forward(req, res);
    }

    /** Prefix absolute href/action/src paths with the context path. No-op in reverse-proxy mode. */
    protected String prefixPaths(HttpServletRequest req, String html) {
        String ctx = resolveCtx(req);
        if (ctx.isEmpty()) return html;
        return html.replace("href=\"/", "href=\"" + ctx + "/")
                   .replace("action=\"/", "action=\"" + ctx + "/")
                   .replace("src=\"/", "src=\"" + ctx + "/");
    }
}
