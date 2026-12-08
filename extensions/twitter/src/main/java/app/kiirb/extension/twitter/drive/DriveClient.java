package app.kiirb.extension.twitter.drive;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The few Drive v3 calls Save to Drive needs. */
final class DriveClient {

    private static final String FILES_URL = "https://www.googleapis.com/drive/v3/files";
    private static final String UPLOAD_URL =
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id";
    private static final String FOLDER_MIME = "application/vnd.google-apps.folder";
    private static final Pattern RANGE = Pattern.compile("bytes=0-(\\d+)");
    private static final int MAX_ATTEMPTS = 6;

    interface Progress {
        void onProgress(long done, long total);
    }

    private DriveClient() {
    }

    static String createFolder(Context context, String name) throws IOException {
        try {
            JSONObject body = new JSONObject().put("name", name).put("mimeType", FOLDER_MIME);
            JSONObject created = Http.requestJson(FILES_URL + "?fields=id", "POST",
                    DriveAuth.accessToken(context), body);
            String id = created.optString("id", null);
            if (id == null) throw new IOException("Drive returned no folder ID");
            return id;
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** Whether the folder still exists and is not in the trash. */
    static boolean folderUsable(Context context, String folderId) throws IOException {
        try {
            JSONObject file = Http.requestJson(
                    FILES_URL + "/" + URLEncoder.encode(folderId, "UTF-8") + "?fields=id,trashed",
                    "GET", DriveAuth.accessToken(context), null);
            return !file.optBoolean("trashed", false);
        } catch (Http.HttpError e) {
            if (e.code == 404) return false;
            throw e;
        }
    }

    /** Uploads a file into the folder with a resumable session. Returns the new file ID. */
    static String upload(Context context, File file, String name, String mimeType, String folderId,
                         Progress progress) throws IOException {
        long total = file.length();
        String session = startSession(context, name, mimeType, folderId, total);
        long offset = 0;
        IOException last = null;

        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            if (attempt > 0) {
                sleepBackoff(attempt);
                try {
                    Long resumed = queryOffset(context, session, total);
                    if (resumed == null) return "unknown"; // Finished despite the error.
                    offset = resumed;
                } catch (Http.HttpError e) {
                    if (e.code == 404 || e.code == 410) {
                        // Session expired, start over.
                        session = startSession(context, name, mimeType, folderId, total);
                        offset = 0;
                    } else if (e.code < 500) {
                        throw e;
                    } else {
                        last = e;
                        continue;
                    }
                } catch (IOException e) {
                    last = e;
                    continue;
                }
            }
            try {
                String id = putChunk(context, session, file, offset, total, mimeType, progress);
                if (id != null) return id;
                // 308 means the whole remainder was not taken, so query and resume.
                last = new IOException("Upload incomplete");
            } catch (Http.HttpError e) {
                if (e.code == 401) {
                    DriveAuth.invalidateAccessToken();
                } else if (e.code < 500 && e.code != 429 && e.code != 408) {
                    throw e;
                }
                last = e;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("Upload failed");
    }

    private static String startSession(Context context, String name, String mimeType, String folderId,
                                       long total) throws IOException {
        byte[] body;
        try {
            body = new JSONObject()
                    .put("name", name)
                    .put("parents", new JSONArray().put(folderId))
                    .toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            throw new IOException(e);
        }
        HttpURLConnection connection = Http.open(UPLOAD_URL, "POST");
        try {
            connection.setRequestProperty("Authorization", "Bearer " + DriveAuth.accessToken(context));
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            connection.setRequestProperty("X-Upload-Content-Type", mimeType);
            connection.setRequestProperty("X-Upload-Content-Length", String.valueOf(total));
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body);
            }
            Http.readBody(connection);
            String location = connection.getHeaderField("Location");
            if (location == null) throw new IOException("Drive returned no upload session");
            return location;
        } finally {
            connection.disconnect();
        }
    }

    /** Returns the file ID when done, or null on 308 (incomplete). */
    private static String putChunk(Context context, String session, File file, long offset, long total,
                                   String mimeType, Progress progress) throws IOException {
        HttpURLConnection connection = Http.open(session, "PUT");
        try {
            connection.setRequestProperty("Authorization", "Bearer " + DriveAuth.accessToken(context));
            connection.setRequestProperty("Content-Type", mimeType);
            long remaining = total - offset;
            if (total > 0) {
                connection.setRequestProperty("Content-Range",
                        "bytes " + offset + "-" + (total - 1) + "/" + total);
            }
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(remaining);
            try (InputStream in = new FileInputStream(file); OutputStream out = connection.getOutputStream()) {
                skipFully(in, offset);
                byte[] buffer = new byte[64 * 1024];
                long sent = offset;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    sent += read;
                    if (progress != null) progress.onProgress(sent, total);
                }
            }
            if (connection.getResponseCode() == 308) return null;
            String text = Http.readBody(connection);
            try {
                return new JSONObject(text).optString("id", "unknown");
            } catch (JSONException e) {
                return "unknown";
            }
        } finally {
            connection.disconnect();
        }
    }

    /** Bytes Drive already has, or null if the upload is complete. */
    private static Long queryOffset(Context context, String session, long total) throws IOException {
        HttpURLConnection connection = Http.open(session, "PUT");
        try {
            connection.setRequestProperty("Authorization", "Bearer " + DriveAuth.accessToken(context));
            connection.setRequestProperty("Content-Range", "bytes */" + total);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(0);
            connection.getOutputStream().close();
            int code = connection.getResponseCode();
            if (code == 200 || code == 201) return null;
            if (code == 308) {
                String range = connection.getHeaderField("Range");
                if (range == null) return 0L;
                Matcher matcher = RANGE.matcher(range);
                return matcher.find() ? Long.parseLong(matcher.group(1)) + 1 : 0L;
            }
            Http.readBody(connection); // Throws HttpError.
            return 0L;
        } finally {
            connection.disconnect();
        }
    }

    private static void skipFully(InputStream in, long bytes) throws IOException {
        long left = bytes;
        while (left > 0) {
            long skipped = in.skip(left);
            if (skipped <= 0) throw new IOException("Could not seek in upload file");
            left -= skipped;
        }
    }

    private static void sleepBackoff(int attempt) throws IOException {
        try {
            Thread.sleep(Math.min(30_000L, 1000L << attempt));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Upload interrupted");
        }
    }
}
