package de.minecraft.lanproxy.network;

import de.minecraft.lanproxy.domain.ServerConfig;
import de.minecraft.lanproxy.domain.ServerStatus;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

public final class ServerMetadataClient {
    private static final int MAX_RESPONSE_BYTES = 16_384;

    public ServerStatus read(ServerConfig config) throws IOException {
        var address = config.address();
        URL url = new URL(config.https() ? "https" : "http", address.host(), address.port(), "/v1/join");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(3_000);
        connection.setReadTimeout(3_000);
        connection.setRequestProperty("Accept", "application/json");
        try {
            int statusCode = connection.getResponseCode();
            if (statusCode < 200 || statusCode >= 300) {
                throw new IOException(
                        "Server " + address + ": /v1/join antwortet mit HTTP " + statusCode);
            }
            byte[] raw = readLimited(connection.getInputStream());
            try {
                JSONObject json = new JSONObject(new String(raw, StandardCharsets.UTF_8));
                return new ServerStatus(
                        requiredLabel(json, "name"),
                        requiredLabel(json, "version"),
                        requiredNumber(json, "protocol"),
                        requiredLabel(json, "level"),
                        requiredNumber(json, "players"),
                        requiredNumber(json, "maxPlayers"),
                        requiredNumber(json, "gameType"));
            } catch (JSONException | IllegalArgumentException exception) {
                throw new IOException(
                        "Server " + address + ": ungültige oder unvollständige /v1/join-Metadaten",
                        exception);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static byte[] readLimited(InputStream input) throws IOException {
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[2048];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                if (output.size() + count > MAX_RESPONSE_BYTES) {
                    throw new IOException("/v1/join-Antwort ist zu groß");
                }
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private static String requiredLabel(JSONObject json, String key) throws JSONException {
        Object value = json.get(key);
        if (!(value instanceof String label)
                || label.getBytes(StandardCharsets.UTF_8).length > 1024) {
            throw new IllegalArgumentException("Ungültiges Feld " + key);
        }
        return label;
    }

    private static int requiredNumber(JSONObject json, String key) throws JSONException {
        Object value = json.get(key);
        if (!(value instanceof Integer) && !(value instanceof Long)) {
            throw new IllegalArgumentException("Ungültiges Feld " + key);
        }
        Number number = (Number) value;
        long numericValue = number.longValue();
        if (number.doubleValue() != numericValue || numericValue < 0 || numericValue > 0x7fff_ffffL) {
            throw new IllegalArgumentException("Ungültiges Feld " + key);
        }
        return (int) numericValue;
    }
}
