package app.kiirb.extension.twitter.drive;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns an X post link into downloadable media URLs in the best quality,
 * using the public endpoint that X's embedded posts use (no login needed).
 */
final class MediaResolver {

    private static final Pattern STATUS = Pattern.compile(
            "(?:twitter\\.com|x\\.com|fxtwitter\\.com|vxtwitter\\.com|fixupx\\.com)/"
                    + "(?:[A-Za-z0-9_]+|i(?:/web)?)/status(?:es)?/(\\d{5,25})",
            Pattern.CASE_INSENSITIVE);

    private static final String SYNDICATION_URL = "https://cdn.syndication.twimg.com/tweet-result?lang=en&id=";

    static final class Media {
        final String url;
        final String fileName;
        final String mimeType;

        Media(String url, String fileName, String mimeType) {
            this.url = url;
            this.fileName = fileName;
            this.mimeType = mimeType;
        }
    }

    private MediaResolver() {
    }

    /** The post ID in a shared text, or null. */
    static String statusId(CharSequence text) {
        if (text == null) return null;
        Matcher matcher = STATUS.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    static List<Media> resolve(String statusId) throws IOException {
        String json = Http.readBody(Http.open(
                SYNDICATION_URL + statusId + "&token=" + token(statusId), "GET"));
        try {
            JSONObject post = new JSONObject(json);
            if ("TweetTombstone".equals(post.optString("__typename"))) {
                throw new IOException("X does not show this post publicly (protected or age-restricted)");
            }
            String user = post.optJSONObject("user") != null
                    ? post.getJSONObject("user").optString("screen_name", "x") : "x";
            JSONArray details = post.optJSONArray("mediaDetails");
            List<Media> result = new ArrayList<>();
            if (details == null) return result;

            int count = details.length();
            for (int i = 0; i < count; i++) {
                JSONObject media = details.getJSONObject(i);
                String base = user + "_" + statusId + (count > 1 ? "_" + (i + 1) : "");
                Media item = toMedia(media, base);
                if (item != null) result.add(item);
            }
            return result;
        } catch (JSONException e) {
            throw new IOException("Unexpected answer from X", e);
        }
    }

    private static Media toMedia(JSONObject media, String baseName) throws JSONException {
        String type = media.optString("type");
        if ("photo".equals(type)) {
            String url = media.optString("media_url_https");
            int dot = url.lastIndexOf('.');
            if (dot < 0) return null;
            String ext = url.substring(dot + 1).toLowerCase(Locale.ROOT);
            String mime = "png".equals(ext) ? "image/png" : "webp".equals(ext) ? "image/webp" : "image/jpeg";
            return new Media(url.substring(0, dot) + "?format=" + ext + "&name=orig",
                    baseName + "." + ext, mime);
        }
        if ("video".equals(type) || "animated_gif".equals(type)) {
            JSONObject info = media.optJSONObject("video_info");
            JSONArray variants = info == null ? null : info.optJSONArray("variants");
            if (variants == null) return null;
            String best = null;
            long bestBitrate = -1;
            for (int i = 0; i < variants.length(); i++) {
                JSONObject variant = variants.getJSONObject(i);
                if (!"video/mp4".equals(variant.optString("content_type"))) continue;
                long bitrate = variant.optLong("bitrate", 0);
                if (bitrate > bestBitrate) {
                    bestBitrate = bitrate;
                    best = variant.optString("url");
                }
            }
            if (best == null) return null;
            // X GIFs are really silent MP4s; mark them in the name.
            String suffix = "animated_gif".equals(type) ? "_gif" : "";
            return new Media(best, baseName + suffix + ".mp4", "video/mp4");
        }
        return null;
    }

    /**
     * Token the embed endpoint expects: (id / 1e15 * PI) in base 36 without zeros and dots.
     * The endpoint currently accepts any token, so this only has to be close.
     */
    static String token(String statusId) {
        double value = Double.parseDouble(statusId) / 1e15 * Math.PI;
        long whole = (long) value;
        double fraction = value - whole;
        StringBuilder out = new StringBuilder(Long.toString(whole, 36));
        for (int i = 0; i < 12 && fraction > 0; i++) {
            fraction *= 36;
            int digit = (int) fraction;
            out.append(Character.forDigit(digit, 36));
            fraction -= digit;
        }
        return out.toString().replace("0", "");
    }
}
