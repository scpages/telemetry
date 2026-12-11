package io.sctelemetry.web.handler;

import com.google.gson.GsonBuilder;
import io.sctelemetry.core.model.Frame;
import io.sctelemetry.core.model.Group;
import io.sctelemetry.core.model.Source;
import io.sctelemetry.core.model.User;
import io.sctelemetry.core.store.Store;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static io.sctelemetry.core.util.HtmlUtil.esc;

public class PageHandler extends BaseHandler {

    private static final DateTimeFormatter PLAIN = DateTimeFormatter
            .ofPattern("uuuu-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);

    // ---- public ---------------------------------------------------------

    public void health(HttpServletRequest req, HttpServletResponse res) throws Exception {
        sendJson(res, 200, Map.of("ok", true));
    }

    public void landing(HttpServletRequest req, HttpServletResponse res) throws Exception {
        if (currentUser(req) != null) { res.sendRedirect(req.getContextPath() + "/sources"); return; }
        render(req, res, "Home", "", """
            <div class="card">
              <p>Collect telemetry from the desktop tool, group sources together,
                 and read a whole group over one HTTP call.</p>
              <p><a class="btn discord" href="/login">Log in with Discord</a></p>
            </div>""");
    }

    public void about(HttpServletRequest req, HttpServletResponse res) throws Exception {
        Store.Stats s = store(req).stats();
        var cfg = config(req);
        String body = """
            <h1>About</h1>
            <div class="card">
              <p><strong>%s</strong> — %s.</p>
              <p>Version <code>%s</code> · Source <a href="%s" target="_blank" rel="noopener">%s</a></p>
            </div>
            <h2>Live stats</h2>
            <div class="card"><table>
              <tr><th>Accounts</th><td>%d</td></tr>
              <tr><th>Sources</th><td>%d</td></tr>
              <tr><th>Groups</th><td>%d</td></tr>
              <tr><th>Frames in memory</th><td>%d</td></tr>
              <tr><th>Memory used by data</th><td>%s</td></tr>
              <tr><th>Submits total</th><td>%d</td></tr>
              <tr><th>Submits · last 5s</th><td>%d</td></tr>
              <tr><th>Submits · last 1m</th><td>%d</td></tr>
              <tr><th>Bad-credential submits · last 1m</th><td>%d</td></tr>
              <tr><th>Uptime</th><td>%ds</td></tr>
            </table></div>""".formatted(
                esc(cfg.appName), esc(cfg.appTagline),
                esc(cfg.appVersion), esc(cfg.appRepo), esc(cfg.appRepo),
                s.users(), s.sources(), s.groups(), s.frames(), fmtBytes(s.dataBytes()),
                s.totalSubmits(), s.submits5s(), s.submits1m(), s.badCreds1m(), s.uptimeSec());
        render(req, res, "About", "about", body);
    }

    // ---- sources --------------------------------------------------------

    public void sourcesPage(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        String err = "name".equals(req.getParameter("err"))
                ? "<div class=\"card\" style=\"border-top-color:var(--danger)\"><p style=\"color:var(--danger)\">Source name must be letters only (a–z, A–Z) — no spaces, numbers or dashes.</p></div>"
                : "";

        StringBuilder rows = new StringBuilder();
        for (Source s : store(req).listSources(user.id)) {
            Frame last = store(req).latest(s.id);
            String when = last != null
                    ? "<span class=\"nowrap\">" + esc(plainTime(last.at)) + "</span>"
                    : "<span class=\"muted\">never</span>";
            rows.append("<tr><td>").append(esc(s.name)).append("</td>")
                .append("<td>").append(s.historyLimit).append("</td>")
                .append("<td>").append(when).append("</td>")
                .append("<td><div class=\"actions\">")
                .append("<a class=\"btn secondary\" href=\"/sources/").append(esc(s.id)).append("/data\">Data</a>")
                .append("<a class=\"btn secondary\" href=\"/sources/").append(esc(s.id)).append("/edit\">Edit</a>")
                .append("</div></td></tr>");
        }
        if (rows.isEmpty())
            rows.append("<tr><td colspan=\"4\" class=\"muted\">No sources yet — create one above.</td></tr>");

        String body = """
            <h1>Sources</h1>
            <p class="muted">Management of sources owned by this account — each source represents one running instance of the Star Citizen game.</p>
            %s
            <div class="card">
              <form method="post" action="/sources">
                <input type="text" name="name" placeholder="source name (letters only, e.g. MainRig)" required>
                <button type="submit">Create source</button>
              </form>
            </div>
            <div class="card"><div class="table-wrap"><table>
              <tr><th>Name</th><th>History size</th><th>Last update (UTC)</th><th></th></tr>
              %s
            </table></div></div>""".formatted(err, rows);

        render(req, res, "Sources", "sources", body);
    }

    public void createSource(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        String name = req.getParameter("name");
        try {
            store(req).createSource(user.id, name != null ? name.trim() : "");
        } catch (IllegalArgumentException e) {
            res.sendRedirect(req.getContextPath() + "/sources?err=name");
            return;
        }
        res.sendRedirect(req.getContextPath() + "/sources");
    }

    public void sourceDataPage(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        Source src = store(req).ownedSource(user.id, param(req, "id"));
        if (src == null) {
            renderStatus(req, res, 404, "Not found",
                    "<div class=\"card\">Source not found.</div>"); return;
        }

        List<Frame> hist = store(req).history(src.id);
        int available = hist.size();
        int n = Math.min(Math.max(1, intParam(req, "n", 1)), Math.max(1, available));
        Frame rec = store(req).nthLatest(src.id, n);

        if (queryPresent(req, "raw")) {
            sendJson(res, 200, rec != null ? rec.frame : null); return;
        }

        StringBuilder opts = new StringBuilder();
        for (int i = 1; i <= available; i++) {
            opts.append("<option value=\"").append(i).append("\"")
                .append(i == n ? " selected" : "")
                .append(">").append(i).append(i == 1 ? " (latest)" : "").append("</option>");
        }
        String picker = available > 0
                ? "<form method=\"get\" action=\"/sources/" + esc(src.id) + "/data\" class=\"inline\">"
                  + "<label class=\"muted\">Show</label>"
                  + "<select name=\"n\" onchange=\"this.form.submit()\">" + opts + "</select>"
                  + "<label class=\"muted\">of " + available + " latest</label></form>"
                : "<span class=\"muted\">no data received yet</span>";

        String pretty = rec != null
                ? esc(new GsonBuilder().setPrettyPrinting().create().toJson(rec.frame))
                : "(no data)";
        String rawLink = rec != null
                ? " · <a href=\"/sources/" + esc(src.id) + "/data?n=" + n + "&raw=1\" target=\"_blank\">view raw JSON</a>"
                : "";
        String receivedLine = rec != null
                ? "<p class=\"muted nowrap\">received " + esc(fmtTime(rec.at)) + "</p>"
                : "";

        String body = """
            <h1>%s — data</h1>
            <div class="card">
              <p class="muted">Source memory: <code>%s</code> across %d frame%s
                 · last message: <code>%s</code></p>
              <p>%s%s</p>
              %s
            </div>
            <div class="card"><pre>%s</pre></div>
            <p><a href="/sources">← back to sources</a></p>""".formatted(
                esc(src.name),
                fmtBytes(store(req).sourceBytes(src.id)), available, available == 1 ? "" : "s",
                fmtBytes(store(req).lastMsgBytes(src.id)),
                picker, rawLink,
                receivedLine,
                pretty);

        render(req, res, src.name + " data", "sources", body);
    }

    public void sourceEditPage(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        Source src = store(req).ownedSource(user.id, param(req, "id"));
        if (src == null) {
            renderStatus(req, res, 404, "Not found",
                    "<div class=\"card\">Source not found.</div>"); return;
        }
        var cfg = config(req);

        String body = """
            <h1>%s — settings</h1>
            <h2>Bearer token</h2>
            <div class="card">
              <p class="muted">The desktop tool uses this to read and write this source.</p>
              <p>
                <input id="tok" type="text" readonly value="%s" style="width:56%%">
                <button class="secondary" type="button"
                  onclick="navigator.clipboard.writeText(document.getElementById('tok').value);this.textContent='Copied'">Copy</button>
                <form class="inline" method="post" action="/sources/%s/rotate">
                  <button class="secondary" type="submit">Rotate</button>
                </form>
              </p>
            </div>
            <h2>History size</h2>
            <div class="card">
              <form method="post" action="/sources/%s/limit">
                <input type="number" name="limit" value="%d" min="1" max="%d" style="width:90px">
                <button type="submit">Save</button>
                <span class="muted">frames kept in memory (max %d)</span>
              </form>
            </div>
            <h2>Danger zone</h2>
            <div class="card">
              <form method="post" action="/sources/%s/delete"
                    onsubmit="return confirm('Delete this source and its data?')">
                <button class="danger" type="submit">Delete source</button>
              </form>
            </div>
            <p><a href="/sources">← back to sources</a></p>""".formatted(
                esc(src.name),
                esc(src.token), esc(src.id),
                esc(src.id), src.historyLimit, cfg.maxHistory, cfg.maxHistory,
                esc(src.id));

        render(req, res, src.name + " settings", "sources", body);
    }

    public void setSourceLimit(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        int limit = intParam(req, "limit", 0);
        store(req).setHistoryLimit(user.id, param(req, "id"), limit);
        res.sendRedirect(req.getContextPath() + "/sources/" + param(req, "id") + "/edit");
    }

    public void rotateSource(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        store(req).rotateSourceToken(user.id, param(req, "id"));
        res.sendRedirect(req.getContextPath() + "/sources/" + param(req, "id") + "/edit");
    }

    public void deleteSource(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        store(req).deleteSource(user.id, param(req, "id"));
        res.sendRedirect(req.getContextPath() + "/sources");
    }

    // ---- groups ---------------------------------------------------------

    public void groupsPage(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;

        StringBuilder rows = new StringBuilder();
        for (Group g : store(req).groupsForUser(user.id)) {
            rows.append("<tr>")
                .append("<td><a href=\"/groups/").append(esc(g.id)).append("\">").append(esc(g.name)).append("</a></td>")
                .append("<td>").append(store(req).groupSourceCount(g.id)).append("</td>")
                .append("<td>").append(store(req).groupAccountCount(g.id)).append("</td>")
                .append("<td><a class=\"btn secondary\" href=\"/groups/").append(esc(g.id)).append("\">Manage</a></td>")
                .append("</tr>");
        }
        if (rows.isEmpty())
            rows.append("<tr><td colspan=\"4\" class=\"muted\">No groups yet — create one above.</td></tr>");

        String body = """
            <h1>Groups</h1>
            <p class="muted">Groups of data from individual sources, exposed through one read-only endpoint.</p>
            <div class="card">
              <form method="post" action="/groups">
                <input type="text" name="name" placeholder="group name" required>
                <button type="submit">Create group</button>
              </form>
            </div>
            <div class="card"><div class="table-wrap"><table>
              <tr><th>Name</th><th>Sources</th><th>Accounts</th><th></th></tr>
              %s
            </table></div></div>""".formatted(rows);

        render(req, res, "Groups", "groups", body);
    }

    public void createGroup(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        Group g = store(req).createGroup(user.id, req.getParameter("name"));
        res.sendRedirect(req.getContextPath() + "/groups/" + g.id);
    }

    public void groupPage(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        Store store = store(req);
        Group g = store.getGroup(param(req, "id"));
        if (g == null || !store.canViewGroup(user.id, g.id)) {
            renderStatus(req, res, 404, "Not found",
                    "<div class=\"card\">Group not found.</div>"); return;
        }
        boolean isOwner = user.id.equals(g.ownerId);
        var cfg = config(req);
        String inviteUrl = cfg.baseUrl + "/join/" + g.inviteCode;
        String latestUrl = cfg.baseUrl + cfg.apiPrefix + "/groups/" + g.id + "/latest?key=" + g.readKey;

        // Accounts table
        StringBuilder accountRows = new StringBuilder();
        for (String uid : store.memberUserIds(g.id)) {
            User u = store.getUser(uid);
            boolean isOwnerRow = uid.equals(g.ownerId);
            String makeOwner = (isOwner && !isOwnerRow)
                    ? "<form class=\"inline\" method=\"post\" action=\"/groups/" + esc(g.id) + "/set-owner\">"
                      + "<input type=\"hidden\" name=\"userId\" value=\"" + esc(uid) + "\">"
                      + "<button class=\"secondary\" type=\"submit\">Make owner</button></form>"
                    : "";
            accountRows.append("<tr>")
                .append("<td>").append(esc(u != null ? u.username : "?")).append("</td>")
                .append("<td>").append(isOwnerRow ? "<span class=\"pill\">owner</span>" : "<span class=\"muted\">member</span>").append("</td>")
                .append("<td>").append(makeOwner).append("</td>")
                .append("</tr>");
        }
        if (accountRows.isEmpty())
            accountRows.append("<tr><td colspan=\"3\" class=\"muted\">No accounts yet.</td></tr>");

        // Sources table
        StringBuilder sourceRows = new StringBuilder();
        for (Source s : store.memberSources(g.id)) {
            User owner = store.getUser(s.userId);
            Frame last = store.latest(s.id);
            boolean canRemove = isOwner || user.id.equals(s.userId);
            String latestCell = last != null
                    ? "<details><summary>" + esc(fmtTime(last.at)) + "</summary>"
                      + "<pre>" + esc(new GsonBuilder().setPrettyPrinting().create().toJson(last.frame)) + "</pre></details>"
                    : "<span class=\"muted\">no data</span>";
            String remove = canRemove
                    ? "<form class=\"inline\" method=\"post\" action=\"/groups/" + esc(g.id) + "/remove\">"
                      + "<input type=\"hidden\" name=\"sourceId\" value=\"" + esc(s.id) + "\">"
                      + "<button class=\"danger\" type=\"submit\">Remove</button></form>"
                    : "";
            sourceRows.append("<tr>")
                .append("<td>").append(esc(store.groupSourceKey(s))).append("</td>")
                .append("<td>").append(esc(owner != null ? owner.username : "?")).append("</td>")
                .append("<td>").append(latestCell).append("</td>")
                .append("<td>").append(remove).append("</td>")
                .append("</tr>");
        }
        if (sourceRows.isEmpty())
            sourceRows.append("<tr><td colspan=\"4\" class=\"muted\">No sources yet — share the invite link.</td></tr>");

        String ownerApi = isOwner ? """
            <h2>Read key</h2>
            <div class="card">
              <p class="muted">Secret — anyone with it can read this group.</p>
              <p>
                <input id="rkey" type="text" readonly value="%s" style="width:56%%">
                <button class="secondary" type="button"
                  onclick="navigator.clipboard.writeText(document.getElementById('rkey').value);this.textContent='Copied'">Copy</button>
                <form class="inline" method="post" action="/groups/%s/rotate-key">
                  <button class="secondary" type="submit">Rotate</button>
                </form>
              </p>
            </div>""".formatted(esc(g.readKey), esc(g.id)) : "";

        String ownerDanger = isOwner ? """
            <h2>Danger zone</h2>
            <div class="card">
              <form class="inline" method="post" action="/groups/%s/delete"
                    onsubmit="return confirm('Delete this group?')">
                <button class="danger" type="submit">Delete group</button>
              </form>
            </div>""".formatted(esc(g.id)) : "";

        String body = """
            <h1>%s</h1>
            <h2>Invite</h2>
            <div class="card">
              <p class="muted">Anyone with this link can add one of their sources to the group:</p>
              <pre>%s</pre>
            </div>
            <h2>Accounts</h2>
            <div class="card"><div class="table-wrap"><table>
              <tr><th>Account</th><th>Role</th><th></th></tr>%s
            </table></div></div>
            <h2>Sources</h2>
            <div class="card"><div class="table-wrap"><table>
              <tr><th>Source id</th><th>Account</th><th>Latest</th><th></th></tr>%s
            </table></div></div>
            <h2>Read endpoint</h2>
            <div class="card">
              <p class="muted">Read-only — every source's latest data in one call (JSON).</p>
              <p>
                <input id="gurl" type="text" readonly value="%s" style="width:60%%">
                <button class="secondary" type="button"
                  onclick="navigator.clipboard.writeText(document.getElementById('gurl').value);this.textContent='Copied'">Copy</button>
                <a class="btn secondary" href="%s" target="_blank">Open</a>
              </p>
              <p class="muted">Add a <code>&amp;path=</code> to pull just part of it — see the <a href="/api">API docs</a>.</p>
            </div>
            %s%s
            <p><a href="/groups">← back to groups</a></p>""".formatted(
                esc(g.name),
                esc(inviteUrl),
                accountRows, sourceRows,
                esc(latestUrl), esc(latestUrl),
                ownerApi, ownerDanger);

        render(req, res, g.name, "groups", body);
    }

    public void removeMember(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        store(req).removeSourceFromGroup(user.id, param(req, "id"), req.getParameter("sourceId"));
        res.sendRedirect(req.getContextPath() + "/groups/" + param(req, "id"));
    }

    public void setOwner(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        store(req).setGroupOwner(user.id, param(req, "id"), req.getParameter("userId"));
        res.sendRedirect(req.getContextPath() + "/groups/" + param(req, "id"));
    }

    public void rotateGroupKey(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        store(req).rotateReadKey(user.id, param(req, "id"));
        res.sendRedirect(req.getContextPath() + "/groups/" + param(req, "id"));
    }

    public void deleteGroup(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        store(req).deleteGroup(user.id, param(req, "id"));
        res.sendRedirect(req.getContextPath() + "/groups");
    }

    // ---- join -----------------------------------------------------------

    public void joinPage(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        Group g = store(req).getGroupByInvite(param(req, "code"));
        if (g == null) {
            renderStatus(req, res, 404, "Invite",
                    "<div class=\"card\">This invite link is not valid.</div>"); return;
        }

        java.util.Set<String> inGroup = new java.util.HashSet<>(store(req).memberSourceIds(g.id));
        List<Source> all = store(req).listSources(user.id);
        List<Source> options = all.stream().filter(s -> !inGroup.contains(s.id)).toList();

        String form;
        if (!options.isEmpty()) {
            StringBuilder opts = new StringBuilder();
            for (Source s : options)
                opts.append("<option value=\"").append(esc(s.id)).append("\">").append(esc(s.name)).append("</option>");
            form = "<form method=\"post\" action=\"/join/" + esc(param(req, "code")) + "\">"
                 + "<select name=\"sourceId\">" + opts + "</select>"
                 + "<button type=\"submit\">Add to " + esc(g.name) + "</button></form>";
        } else if (!all.isEmpty()) {
            form = "<p class=\"muted\">All your sources are already in this group.</p>";
        } else {
            form = "<p class=\"muted\">You have no sources yet. <a href=\"/sources\">Create one</a> first.</p>";
        }

        String body = "<div class=\"card\"><h1>Join &ldquo;" + esc(g.name) + "&rdquo;</h1>"
                + "<p>Pick which of your sources to add:</p>" + form
                + "<p><a href=\"/groups\">Cancel</a></p></div>";
        render(req, res, "Join " + g.name, "groups", body);
    }

    public void joinSubmit(HttpServletRequest req, HttpServletResponse res) throws Exception {
        User user = requireUser(req, res); if (user == null) return;
        Group g = store(req).getGroupByInvite(param(req, "code"));
        if (g == null) { res.sendError(404); return; }
        Source src = store(req).ownedSource(user.id, req.getParameter("sourceId"));
        if (src != null) store(req).addSourceToGroup(g.id, src.id);
        res.sendRedirect(req.getContextPath() + "/groups/" + g.id);
    }

    // ---- api docs -------------------------------------------------------

    public void apiDocs(HttpServletRequest req, HttpServletResponse res) throws Exception {
        var cfg = config(req);
        String b = cfg.baseUrl;
        String pre = cfg.apiPrefix;

        String body = "<h1>API docs</h1>\n"
            + ep("GET", pre + "/ping",
                "Liveness check. The response changes every call (time + nonce), so a client can prove it really reached this server.",
                "none",
                "curl " + b + pre + "/ping",
                "{\n  \"app\": \"SCTelemetry\",\n  \"ok\": true,\n  \"time\": \"2026-11-23T12:00:00.000Z\",\n  \"uptimeSec\": 1234,\n  \"nonce\": \"a1b2c3d4e5f6a7b8\"\n}")
            + "\n<h2>Login test</h2>"
            + ep("GET", pre + "/telemetry",
                "Returns the source that owns the token. Use it to check that your credentials are accepted.",
                "<code>Authorization: Bearer &lt;source token&gt;</code>",
                "curl " + b + pre + "/telemetry \\\n  -H \"Authorization: Bearer <source token>\"",
                "{\n  \"ok\": true,\n  \"source\": \"MainRig\",\n  \"n\": 1,\n  \"available\": 100,\n  \"updatedAt\": \"2026-11-23T12:00:00.000Z\",\n  \"frame\": { \"telemetry\": { \"...\": \"...\" } }\n}")
            + "\n<h2>Write to a source</h2>"
            + ep("POST", pre + "/telemetry",
                "Store one frame. This is what the desktop tool calls. Only valid JSON is accepted.",
                "<code>Authorization: Bearer &lt;source token&gt;</code>",
                "curl -X POST " + b + pre + "/telemetry \\\n  -H \"Authorization: Bearer <source token>\" \\\n  -H \"Content-Type: application/json\" \\\n  -d '{\"telemetry\": { \"...\": \"...\"}}'",
                "{\n  \"ok\": true,\n  \"source\": \"MainRig\",\n  \"stored\": 42\n}")
            + "\n<h2>Read a source</h2>"
            + ep("GET", pre + "/telemetry?n=1",
                "The n-th latest frame — n=1 is newest, up to the source history size.",
                "<code>Authorization: Bearer &lt;source token&gt;</code>",
                "curl \"" + b + pre + "/telemetry?n=2\" \\\n  -H \"Authorization: Bearer <source token>\"",
                "{\n  \"ok\": true,\n  \"source\": \"MainRig\",\n  \"n\": 2,\n  \"available\": 100,\n  \"updatedAt\": \"2026-11-23T12:00:00.000Z\",\n  \"frame\": { \"telemetry\": { \"...\": \"...\" } }\n}")
            + "\n<h2>Read a group (read-only)</h2>"
            + ep("GET", pre + "/groups/:id/latest",
                "The newest frame from every source in the group, keyed by &lt;account&gt;_&lt;source&gt;.",
                "<code>?key=&lt;read key&gt;</code> or <code>Authorization: Bearer &lt;read key&gt;</code>",
                "curl \"" + b + pre + "/groups/<id>/latest?key=<read key>\"",
                "{\n  \"group\": { \"id\": \"...\", \"name\": \"Squad\" },\n  \"sources\": {\n    \"Pilot_MainRig\": { \"telemetry\": { \"...\": \"...\" } },\n    \"Wingman_Rig\":   { \"telemetry\": { \"...\": \"...\" } }\n  }\n}")
            + ep("GET", pre + "/groups/:id/history",
                "The full in-memory history for every source in the group.",
                "<code>?key=&lt;read key&gt;</code> or bearer",
                "curl \"" + b + pre + "/groups/<id>/history?key=<read key>\"",
                "{\n  \"group\": { \"id\": \"...\", \"name\": \"Squad\" },\n  \"sources\": {\n    \"Pilot_MainRig\": {\n      \"count\": 100,\n      \"frames\": [ { \"at\": \"...\", \"frame\": { \"...\": \"...\" } } ]\n    }\n  }\n}")
            + "\n<h2>Pick one value — ?path=</h2>"
            + "<div class=\"card\"><p>Add <code>path</code> (a dotted JSON path) to any read call to get back just that value instead of the whole frame. A missing path returns <code>-</code>.</p>"
            + "<p class=\"muted\">One source:</p>"
            + "<pre>" + esc("curl \"" + b + pre + "/telemetry?path=telemetry.actor.state.uec_balance\" \\\n  -H \"Authorization: Bearer <source token>\"\n\n15001986") + "</pre>"
            + "<p class=\"muted\">A group (one value per source):</p>"
            + "<pre>" + esc("curl \"" + b + pre + "/groups/<id>/latest?key=<read key>&path=telemetry.vehicle.state.class_name\"\n\n{\n  \"group\": { \"name\": \"Squad\" },\n  \"sources\": {\n    \"Pilot_MainRig\": \"ANVL Asgard\",\n    \"Wingman_Rig\": \"-\"\n  }\n}") + "</pre></div>"
            + "\n<h2>Errors</h2>"
            + "<div class=\"card\"><p class=\"muted\"><code>401</code> bad or missing token / key · <code>404</code> unknown group · <code>400</code> invalid JSON body · <code>413</code> body too large.</p></div>";

        render(req, res, "API docs", "api", body);
    }

    // ---- helpers --------------------------------------------------------

    private static String ep(String method, String path, String desc, String auth,
                              String example, String sample) {
        return "\n<div class=\"card\">"
             + "<div class=\"ep\"><span class=\"method " + method.toLowerCase() + "\">" + method + "</span>"
             + " <code>" + esc(path) + "</code></div>"
             + "<p>" + desc + "</p>"
             + "<p class=\"muted\">Auth: " + auth + "</p>"
             + "<pre>" + esc(example) + "</pre>"
             + (sample != null ? "<p class=\"muted\">Response:</p><pre>" + esc(sample) + "</pre>" : "")
             + "</div>";
    }

    private static String plainTime(String iso) {
        return PLAIN.format(Instant.parse(iso));
    }

    private static String fmtTime(String iso) {
        return plainTime(iso) + "Z";
    }

    private static String fmtBytes(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024 * 1024) return String.format("%.1f KB", n / 1024.0);
        return String.format("%.2f MB", n / 1024.0 / 1024.0);
    }

    private static int intParam(HttpServletRequest req, String name, int fallback) {
        String v = req.getParameter(name);
        if (v == null || v.isBlank()) return fallback;
        try { return Integer.parseInt(v.trim()); } catch (NumberFormatException e) { return fallback; }
    }
}
