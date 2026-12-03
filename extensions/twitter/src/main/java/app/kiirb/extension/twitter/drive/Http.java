package app.kiirb.extension.twitter.drive;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Minimal HTTP helpers on top of HttpURLConnection. */
final class Http {

    static final int CONNECT_TIMEOUT_MS = 15_000;
    static final int READ_TIMEOUT_MS = 60_000;
    static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36";

    /** Non-2xx response, with the body for error details. */
    static final class HttpError extends IOException {
        final int code;
        final String body;

        HttpError(int code, String body) {
            super("HTTP " + code + ": " + body);
            this.code = code;
            this.body = body;
        }

        /** The OAuth "error" field of a JSON error body, or null. */
        String oauthError() {
            try {
                return new JSONObject(body).optString("error", null);
            } catch (JSONException e) {
                return null;
            }
        }
    }

    private Http() {
    }

    static HttpURLConnection open(String url, String method) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        return connection;
    }

    static JSONObject postForm(String url, Map<String, String> form) throws IOException {
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> entry : form.entrySet()) {
            if (body.length() > 0) body.append('&');
            body.append(URLEncoder.encode(entry.getKey(), "UTF-8"))
                    .append('=')
                    .append(URLEncoder.encode(entry.getValue(), "UTF-8"));
        }
        HttpURLConnection connection = open(url, "POST");
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        return sendJson(connection, body.toString().getBytes(StandardCharsets.UTF_8));
    }

    static JSONObject requestJson(String url, String method, String bearer, JSONObject json) throws IOException {
        HttpURLConnection connection = open(url, method);
        if (bearer != null) connection.setRequestProperty("Authorization", "Bearer " + bearer);
        byte[] body = null;
        if (json != null) {
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            body = json.toString().getBytes(StandardCharsets.UTF_8);
        }
        return sendJson(connection, body);
    }

    private static JSONObject sendJson(HttpURLConnection connection, byte[] body) throws IOException {
        try {
            if (body != null) {
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body);
                }
            }
            String text = readBody(connection);
            try {
                return text.isEmpty() ? new JSONObject() : new JSONObject(text);
            } catch (JSONException e) {
                throw new IOException("Invalid JSON response: " + text, e);
            }
        } finally {
            connection.disconnect();
        }
    }

    /** Reads the body, throwing {@link HttpError} for non-2xx codes. */
    static String readBody(HttpURLConnection connection) throws IOException {
        int code = connection.getResponseCode();
        if (code >= 200 && code < 300) {
            return readAll(connection.getInputStream());
        }
        InputStream error = connection.getErrorStream();
        throw new HttpError(code, error == null ? "" : readAll(error));
    }

    static String readAll(InputStream in) throws IOException {
        try (InputStream input = in) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = input.read(chunk)) != -1) buffer.write(chunk, 0, read);
            return buffer.toString("UTF-8");
        }
    }
}
