package io.sctelemetry.core.auth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.sctelemetry.core.config.Config;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

public class DiscordClient {

    private static final String BASE = "https://discord.com/api";

    private final Config config;
    private final HttpClient http;

    public DiscordClient(Config config) {
        this.config = config;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public String authorizeUrl(String state) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("client_id", config.discordClientId);
        params.put("redirect_uri", config.redirectUri);
        params.put("response_type", "code");
        params.put("scope", "identify");
        params.put("state", state);
        return BASE + "/oauth2/authorize?" + encodeForm(params);
    }

    public String exchangeCode(String code) throws IOException, InterruptedException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("client_id", config.discordClientId);
        params.put("client_secret", config.discordClientSecret);
        params.put("grant_type", "authorization_code");
        params.put("code", code);
        params.put("redirect_uri", config.redirectUri);
        String body = encodeForm(params);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE + "/oauth2/token"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Discord token exchange failed: " + response.statusCode()
                    + " " + response.body().substring(0, Math.min(200, response.body().length())));
        }
        JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
        return json.get("access_token").getAsString();
    }

    public record DiscordProfile(String discordId, String username, String avatar) {}

    public DiscordProfile fetchUser(String accessToken) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE + "/users/@me"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + accessToken)
                .GET()
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Discord user fetch failed: " + response.statusCode());
        }
        JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
        String id = json.get("id").getAsString();
        String username = json.has("global_name") && !json.get("global_name").isJsonNull()
                ? json.get("global_name").getAsString()
                : json.get("username").getAsString();
        String avatarHash = json.has("avatar") && !json.get("avatar").isJsonNull()
                ? json.get("avatar").getAsString() : null;
        String avatarUrl = avatarHash != null
                ? "https://cdn.discordapp.com/avatars/" + id + "/" + avatarHash + ".png"
                : null;
        return new DiscordProfile(id, username, avatarUrl);
    }

    private static String encodeForm(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        params.forEach((k, v) -> {
            if (!sb.isEmpty()) sb.append('&');
            sb.append(URLEncoder.encode(k, StandardCharsets.UTF_8));
            sb.append('=');
            sb.append(URLEncoder.encode(v, StandardCharsets.UTF_8));
        });
        return sb.toString();
    }
}
