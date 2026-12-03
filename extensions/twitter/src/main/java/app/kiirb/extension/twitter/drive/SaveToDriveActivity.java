package app.kiirb.extension.twitter.drive;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Share target "Save to Drive". Takes a shared X post link, queues the upload and closes at once.
 */
@SuppressWarnings("unused")
public class SaveToDriveActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            handle(getIntent());
        } finally {
            finish();
        }
    }

    private void handle(Intent intent) {
        CharSequence text = intent == null ? null : intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String statusId = MediaResolver.statusId(text);

        if (!DriveConfig.isReady(this)) {
            // First use, or the login or folder is gone: set up, then save the pending post.
            Intent setup = new Intent(this, DriveSetupActivity.class);
            if (statusId != null) setup.putExtra(DriveSetupActivity.EXTRA_PENDING_STATUS, statusId);
            startActivity(setup);
            return;
        }
        if (statusId == null) {
            Toast.makeText(this, "Save to Drive: no X post link found", Toast.LENGTH_SHORT).show();
            return;
        }
        UploadQueue.enqueue(this, statusId);
        Toast.makeText(this, "Saving to Drive…", Toast.LENGTH_SHORT).show();
    }
}
