package io.sctelemetry.web.handler;

import io.sctelemetry.core.auth.DiscordClient.DiscordProfile;
import io.sctelemetry.core.model.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import static io.sctelemetry.core.util.HtmlUtil.esc;

public class AuthHandler extends BaseHandler {

    public void login(HttpServletRequest req, HttpServletResponse res) throws Exception {
        var config = config(req);
        if (config.discordConfigured) {
            String state = session(req).makeState();
            session(req).setOAuthStateCookie(res, state);
            res.sendRedirect(discord(req).authorizeUrl(state));
            return;
        }
        if (config.allowDevLogin) {
            res.sendRedirect(resolveCtx(req) + "/dev-login");
            return;
        }
        sendHtml(res, 503, plainPage(req, "Login unavailable",
                "<div class=\"card\">Discord login is not configured on this server yet.</div>"));
    }

    public void callback(HttpServletRequest req, HttpServletResponse res) throws Exception {
        String code = req.getParameter("code");
        String state = req.getParameter("state");
        String cookieState = session(req).getOAuthStateCookie(req);

        if (code == null || state == null || !state.equals(cookieState)
                || !session(req).checkState(state)) {
            sendHtml(res, 400, plainPage(req, "Login failed",
                    "<div class=\"card\">Invalid or expired login attempt. <a href=\"/login\">Try again</a>.</div>"));
            return;
        }

        try {
            String accessToken = discord(req).exchangeCode(code);
            DiscordProfile profile = discord(req).fetchUser(accessToken);
            User user = store(req).upsertUserByDiscord(profile.discordId(), profile.username(), profile.avatar());
            session(req).setSession(res, user.id);
            session(req).clearOAuthStateCookie(res);
            res.sendRedirect(resolveCtx(req) + "/sources");
        } catch (Exception e) {
            sentry(req).report(e, req);
            sendHtml(res, 500, plainPage(req, "Login failed",
                    "<div class=\"card\">Discord login failed: " + esc(e.getMessage())
                    + " <a href=\"" + resolveCtx(req) + "/login\">Try again</a>.</div>"));
        }
    }

    public void logout(HttpServletRequest req, HttpServletResponse res) throws Exception {
        session(req).clearSession(res);
        res.sendRedirect(resolveCtx(req) + "/");
    }

    public void devLoginForm(HttpServletRequest req, HttpServletResponse res) throws Exception {
        if (!config(req).allowDevLogin) { res.sendError(404); return; }
        sendHtml(res, 200, plainPage(req, "Dev login", """
            <div class="card"><h1>Dev login</h1>
              <form method="post" action="/dev-login">
                <input type="text" name="name" placeholder="username" required>
                <button type="submit">Log in</button>
              </form>
              <p class="muted">Enabled only because ALLOW_DEV_LOGIN=1.</p>
            </div>"""));
    }

    public void devLoginSubmit(HttpServletRequest req, HttpServletResponse res) throws Exception {
        if (!config(req).allowDevLogin) { res.sendError(404); return; }
        String name = req.getParameter("name");
        String clean = (name != null ? name.trim() : "").substring(0, Math.min(40,
                name != null ? name.trim().length() : 0));
        if (clean.isBlank()) clean = "dev";
        User user = store(req).upsertUserByDiscord("dev:" + clean, clean, null);
        session(req).setSession(res, user.id);
        res.sendRedirect(resolveCtx(req) + "/sources");
    }

    // Logged-out centered page layout (no sidebar)
    private String plainPage(HttpServletRequest req, String title, String body) {
        String ctx = resolveCtx(req);
        return """
            <!doctype html>
            <html lang="en"><head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=1000">
            <title>%s · SCTelemetry Web</title>
            <link rel="icon" href="%s/favicon.ico">
            <link rel="preconnect" href="https://fonts.googleapis.com">
            <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
            <link href="https://fonts.googleapis.com/css2?family=Orbitron:wght@500;700&family=Rajdhani:wght@500;600;700&display=swap" rel="stylesheet">
            <link rel="stylesheet" href="%s/assets/style.css">
            </head><body>
            <div class="center">
              <div class="brand">SC<b>TELEMETRY</b></div>
              <div class="tag">Telemetry collector for Star Citizen</div>
              %s
            </div>
            </body></html>""".formatted(esc(title), ctx, ctx, prefixPaths(req, body));
    }
}
