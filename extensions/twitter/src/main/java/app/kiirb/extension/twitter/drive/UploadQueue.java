package app.kiirb.extension.twitter.drive;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs saves one after another in the background, with a progress notification. */
final class UploadQueue {

    static final String TAG = "KirbDrive";
    private static final String CHANNEL_ID = "kirb_save_to_drive";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicInteger NEXT_ID = new AtomicInteger(0x4B1B0);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private UploadQueue() {
    }

    static void enqueue(Context context, String statusId) {
        Context app = context.getApplicationContext();
        int notificationId = NEXT_ID.incrementAndGet();
        notify(app, notificationId, progress(app, "Saving to Drive…", "Looking up post", 0, 0, true));
        EXECUTOR.execute(() -> save(app, statusId, notificationId));
    }

    private static void save(Context context, String statusId, int notificationId) {
        File dir = new File(context.getCacheDir(), "kirb-drive");
        try {
            List<MediaResolver.Media> media = MediaResolver.resolve(statusId);
            if (media.isEmpty()) throw new IOException("This post has no images or videos");

            String folderId = DriveConfig.folderId(context);
            if (folderId == null) throw new DriveAuth.NotSignedInException("No Drive folder set up");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create cache folder");

            for (int i = 0; i < media.size(); i++) {
                MediaResolver.Media item = media.get(i);
                String step = media.size() > 1 ? " (" + (i + 1) + "/" + media.size() + ")" : "";
                File temp = new File(dir, item.fileName);
                try {
                    download(item.url, temp, (done, total) -> notify(context, notificationId,
                            progress(context, "Downloading" + step, item.fileName, done, total, false)));
                    DriveClient.upload(context, temp, item.fileName, item.mimeType, folderId,
                            (done, total) -> notify(context, notificationId,
                                    progress(context, "Uploading to Drive" + step, item.fileName, done, total, false)));
                } finally {
                    //noinspection ResultOfMethodCallIgnored
                    temp.delete();
                }
            }

            String folder = DriveConfig.folderName(context);
            String text = media.size() == 1 ? "Saved to " + folder : "Saved " + media.size() + " files to " + folder;
            notify(context, notificationId, done(context, text, null, false));
            toast(context, text);
        } catch (DriveAuth.NotSignedInException e) {
            Log.w(TAG, "Not signed in", e);
            notify(context, notificationId, done(context, "Save to Drive needs setup", e.getMessage(), true));
            toast(context, "Save to Drive: " + e.getMessage());
        } catch (Throwable e) {
            Log.e(TAG, "Save failed for " + statusId, e);
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            notify(context, notificationId, done(context, "Save to Drive failed", message, true));
            toast(context, "Save to Drive failed: " + message);
        }
    }

    private static void download(String url, File target, DriveClient.Progress progress) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            HttpURLConnection connection = Http.open(url, "GET");
            try {
                int code = connection.getResponseCode();
                if (code < 200 || code >= 300) {
                    Http.readBody(connection); // Throws HttpError.
                }
                long total = connection.getContentLengthLong();
                try (InputStream in = connection.getInputStream();
                     OutputStream out = new FileOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    long done = 0;
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                        done += read;
                        progress.onProgress(done, total);
                    }
                }
                return;
            } catch (Http.HttpError e) {
                if (e.code < 500) throw e;
                last = e;
            } catch (IOException e) {
                last = e;
            } finally {
                connection.disconnect();
            }
        }
        throw last;
    }

    // region Notifications

    private static long lastProgressUpdate;

    private static void notify(Context context, int id, Notification notification) {
        if (notification == null) return; // Throttled progress update.
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, "Save to Drive", NotificationManager.IMPORTANCE_LOW));
        }
        try {
            manager.notify(id, notification);
        } catch (SecurityException ignored) {
            // Notification permission denied; the toast still reports the result.
        }
    }

    private static Notification progress(Context context, String title, String text, long done, long total,
                                         boolean force) {
        long now = System.currentTimeMillis();
        boolean finished = total > 0 && done >= total;
        if (!force && !finished && now - lastProgressUpdate < 500) {
            // Throttle; NotificationManager drops floods of updates anyway.
            return null;
        }
        lastProgressUpdate = now;
        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (total > 0) {
            builder.setProgress(1000, (int) (done * 1000 / total), false);
        } else {
            builder.setProgress(0, 0, true);
        }
        return builder.build();
    }

    private static Notification done(Context context, String title, String text, boolean error) {
        Intent settings = new Intent(context, DriveSetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent open = PendingIntent.getActivity(context, 0, settings,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(error ? android.R.drawable.stat_notify_error : android.R.drawable.stat_sys_upload_done)
                .setContentTitle(title)
                .setAutoCancel(true)
                .setContentIntent(open);
        if (text != null) {
            builder.setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text));
        }
        if (!error) builder.setTimeoutAfter(15_000);
        builder.addAction(new Notification.Action.Builder(null, "Drive settings", open).build());
        return builder.build();
    }

    // endregion

    private static void toast(Context context, String text) {
        MAIN.post(() -> Toast.makeText(context, text, Toast.LENGTH_SHORT).show());
    }
}
