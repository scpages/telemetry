package io.sctelemetry.web.handler;

import com.google.gson.*;
import io.sctelemetry.core.model.Frame;
import io.sctelemetry.core.model.Group;
import io.sctelemetry.core.model.Source;
import io.sctelemetry.core.store.Store;
import io.sctelemetry.core.util.JsonPath;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ApiHandler extends BaseHandler {

    private static final int MAX_BODY = 1024 * 1024; // 1 MiB

    public void ping(HttpServletRequest req, HttpServletResponse res) throws Exception {
        Store.Stats stats = store(req).stats();
        byte[] nonce = new byte[8];
        new SecureRandom().nextBytes(nonce);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("app", config(req).appName);
        body.put("ok", true);
        body.put("time", Instant.now().toString());
        body.put("uptimeSec", stats.uptimeSec());
        body.put("nonce", HexFormat.of().formatHex(nonce));
        sendJson(res, 200, body);
    }

    public void ingest(HttpServletRequest req, HttpServletResponse res) throws Exception {
        Source src = store(req).getSourceByToken(bearer(req));
        if (src == null) {
            store(req).recordBadCred();
            sendJson(res, 401, Map.of("error", "unauthorized"));
            return;
        }

        String rawBody;
        try {
            rawBody = readBody(req);
        } catch (IllegalArgumentException e) {
            sendJson(res, 413, Map.of("error", "payload too large"));
            return;
        }

        JsonElement frame;
        try {
            frame = JsonParser.parseString(rawBody);
        } catch (Exception e) {
            sendJson(res, 400, Map.of("error", "body is not valid JSON"));
            return;
        }

        store(req).addData(src.id, frame);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("source", src.name);
        body.put("stored", store(req).history(src.id).size());
        sendJson(res, 200, body);
    }

    public void sourceRead(HttpServletRequest req, HttpServletResponse res) throws Exception {
        Source src = store(req).getSourceByToken(bearer(req));
        if (src == null) {
            store(req).recordBadCred();
            sendJson(res, 401, Map.of("error", "unauthorized"));
            return;
        }

        int n = Math.max(1, intParam(req, "n", 1));
        Frame rec = store(req).nthLatest(src.id, n);

        if (queryPresent(req, "path")) {
            JsonElement val = JsonPath.getByPath(rec != null ? rec.frame : null, query(req, "path"));
            sendJsonElement(res, 200, val);
            return;
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("source", src.name);
        body.put("n", n);
        body.put("available", store(req).history(src.id).size());
        body.put("updatedAt", rec != null ? rec.at : null);
        body.put("frame", rec != null ? rec.frame : null);
        sendJson(res, 200, body);
    }

    public void groupLatest(HttpServletRequest req, HttpServletResponse res) throws Exception {
        Group g = authorizeGroup(req, res);
        if (g == null) return;

        Store store = store(req);
        Map<String, Object> sources = new LinkedHashMap<>();
        for (Source s : store.memberSources(g.id)) {
            String key = store.groupSourceKey(s);
            Frame last = store.latest(s.id);
            JsonElement val = last != null ? last.frame : JsonNull.INSTANCE;
            if (queryPresent(req, "path")) {
                sources.put(key, JsonPath.getByPath(val, query(req, "path")));
            } else {
                sources.put(key, val);
            }
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("group", Map.of("id", g.id, "name", g.name));
        body.put("sources", sources);
        sendJson(res, 200, body);
    }

    public void groupHistory(HttpServletRequest req, HttpServletResponse res) throws Exception {
        Group g = authorizeGroup(req, res);
        if (g == null) return;

        Store store = store(req);
        Map<String, Object> sources = new LinkedHashMap<>();
        for (Source s : store.memberSources(g.id)) {
            String key = store.groupSourceKey(s);
            List<Frame> frames = store.history(s.id);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("count", frames.size());
            entry.put("frames", frames);
            sources.put(key, entry);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("group", Map.of("id", g.id, "name", g.name));
        body.put("sources", sources);
        sendJson(res, 200, body);
    }

    // ---- helpers --------------------------------------------------------

    private Group authorizeGroup(HttpServletRequest req, HttpServletResponse res) throws Exception {
        String id = param(req, "id");
        Group g = store(req).getGroup(id);
        if (g == null) {
            sendJson(res, 404, Map.of("error", "group not found"));
            return null;
        }
        String key = queryPresent(req, "key") ? query(req, "key") : bearer(req);
        if (!MessageDigest.isEqual(g.readKey.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8))) {
            store(req).recordBadCred();
            sendJson(res, 401, Map.of("error", "unauthorized"));
            return null;
        }
        return g;
    }

    private static int intParam(HttpServletRequest req, String name, int fallback) {
        String v = req.getParameter(name);
        if (v == null || v.isBlank()) return fallback;
        try { return Integer.parseInt(v.trim()); } catch (NumberFormatException e) { return fallback; }
    }

    private String readBody(HttpServletRequest req) throws Exception {
        try (InputStream in = req.getInputStream()) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) {
                buf.write(chunk, 0, read);
                if (buf.size() > MAX_BODY) throw new IllegalArgumentException("payload too large");
            }
            return buf.toString(StandardCharsets.UTF_8);
        }
    }

    private void sendJsonElement(HttpServletResponse res, int status, JsonElement elem) throws Exception {
        res.setStatus(status);
        res.setContentType("application/json; charset=UTF-8");
        res.getWriter().write(GSON.toJson(elem));
    }
}
