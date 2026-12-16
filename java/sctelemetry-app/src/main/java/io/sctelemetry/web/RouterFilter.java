package io.sctelemetry.web;

import io.sctelemetry.core.model.User;
import io.sctelemetry.core.store.Store;
import io.sctelemetry.core.auth.SessionService;
import io.sctelemetry.sentry.SentryReporter;
import io.sctelemetry.web.handler.ApiHandler;
import io.sctelemetry.web.handler.AuthHandler;
import io.sctelemetry.web.handler.PageHandler;
import jakarta.servlet.*;
import jakarta.servlet.http.*;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Front-controller filter. Builds a route table at init time and dispatches every
 *  REQUEST to the matching handler. Static assets are passed through to Tomcat's DefaultServlet. */
public class RouterFilter implements Filter {

    @FunctionalInterface
    interface Handler {
        void handle(HttpServletRequest req, HttpServletResponse res) throws Exception;
    }

    private record Route(String method, Pattern pattern, List<String> paramNames, Handler handler) {}

    private List<Route> routes;
    private AuthHandler auth;
    private PageHandler page;
    private ApiHandler api;

    @Override
    public void init(FilterConfig config) throws ServletException {
        auth = new AuthHandler();
        page = new PageHandler();
        api = new ApiHandler();

        routes = List.of(
            route("GET",  "/",                               page::landing),
            route("GET",  "/health",                         page::health),
            route("GET",  "/login",                          auth::login),
            route("GET",  "/auth/discord/callback",          auth::callback),
            route("GET",  "/logout",                         auth::logout),
            route("GET",  "/dev-login",                      auth::devLoginForm),
            route("POST", "/dev-login",                      auth::devLoginSubmit),

            route("GET",  "/dashboard",   (req, res) -> res.sendRedirect(req.getContextPath() + "/sources")),
            route("GET",  "/account",     (req, res) -> res.sendRedirect(req.getContextPath() + "/sources")),

            route("GET",  "/sources",                        page::sourcesPage),
            route("POST", "/sources",                        page::createSource),
            route("GET",  "/sources/:id/data",               page::sourceDataPage),
            route("GET",  "/sources/:id/edit",               page::sourceEditPage),
            route("POST", "/sources/:id/limit",              page::setSourceLimit),
            route("POST", "/sources/:id/rotate",             page::rotateSource),
            route("POST", "/sources/:id/delete",             page::deleteSource),

            route("GET",  "/groups",                         page::groupsPage),
            route("POST", "/groups",                         page::createGroup),
            route("GET",  "/groups/:id",                     page::groupPage),
            route("POST", "/groups/:id/remove",              page::removeMember),
            route("POST", "/groups/:id/set-owner",           page::setOwner),
            route("POST", "/groups/:id/rotate-key",          page::rotateGroupKey),
            route("POST", "/groups/:id/delete",              page::deleteGroup),

            route("GET",  "/join/:code",                     page::joinPage),
            route("POST", "/join/:code",                     page::joinSubmit),

            route("GET",  "/about",                          page::about),
            route("GET",  "/api",                            page::apiDocs),

            // Versioned API
            route("GET",  "/api/v1/ping",                    api::ping),
            route("POST", "/api/v1/telemetry",               api::ingest),
            route("GET",  "/api/v1/telemetry",               api::sourceRead),
            route("GET",  "/api/v1/groups/:id/latest",       api::groupLatest),
            route("GET",  "/api/v1/groups/:id/history",      api::groupHistory),

            // Legacy aliases
            route("GET",  "/api/ping",                       api::ping),
            route("POST", "/api/telemetry",                  api::ingest),
            route("POST", "/telemetry",                      api::ingest),
            route("GET",  "/api/telemetry",                  api::sourceRead),
            route("GET",  "/api/groups/:id/latest",          api::groupLatest),
            route("GET",  "/api/groups/:id/history",         api::groupHistory)
        );
    }

    @Override
    public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) req;
        HttpServletResponse response = (HttpServletResponse) res;

        String path = requestPath(request);

        // Static assets — let Tomcat's DefaultServlet handle them
        if (path.startsWith("/assets/") || path.equals("/favicon.ico")) {
            chain.doFilter(request, response);
            return;
        }

        // Resolve path params
        RouteMatch match = matchRoute(request.getMethod(), path);
        if (match == null) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            response.setContentType("application/json; charset=UTF-8");
            response.getWriter().write("{\"error\":\"not found\"}");
            return;
        }
        request.setAttribute("params", match.params());

        // Resolve current user from session cookie
        SessionService session = AppContext.session(request.getServletContext());
        Store store = AppContext.store(request.getServletContext());
        String userId = session.userIdFrom(request);
        if (userId != null) {
            User user = store.getUser(userId);
            if (user != null) request.setAttribute("user", user);
        }

        // Dispatch
        SentryReporter sentry = AppContext.sentry(request.getServletContext());
        try {
            match.handler().handle(request, response);
        } catch (Exception e) {
            java.util.logging.Logger.getLogger("RouterFilter").log(
                    java.util.logging.Level.SEVERE, "Handler error on " + path, e);
            sentry.report(e, request);
            if (!response.isCommitted()) {
                response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                response.setContentType("application/json; charset=UTF-8");
                response.getWriter().write("{\"error\":\"internal error\"}");
            }
        }
    }

    // ---- routing helpers ------------------------------------------------

    private static Route route(String method, String template, Handler handler) {
        List<String> names = new ArrayList<>();
        String regex = "^" + Pattern.compile(":([^/]+)").matcher(template).replaceAll(mr -> {
            names.add(mr.group(1));
            return "([^/]+)";
        }) + "$";
        return new Route(method, Pattern.compile(regex), List.copyOf(names), handler);
    }

    private record RouteMatch(Handler handler, Map<String, String> params) {}

    private RouteMatch matchRoute(String method, String path) {
        for (Route r : routes) {
            if (!r.method().equals(method)) continue;
            Matcher m = r.pattern().matcher(path);
            if (!m.matches()) continue;
            Map<String, String> params = new LinkedHashMap<>();
            for (int i = 0; i < r.paramNames().size(); i++) {
                params.put(r.paramNames().get(i),
                        URLDecoder.decode(m.group(i + 1), StandardCharsets.UTF_8));
            }
            return new RouteMatch(r.handler(), params);
        }
        return null;
    }

    private static String requestPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String ctx = request.getContextPath();
        String path = ctx.isEmpty() ? uri : uri.substring(ctx.length());
        return path.isEmpty() ? "/" : path;
    }
}
