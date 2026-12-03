package app.kiirb.extension.twitter.drive;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;

/**
 * Sign in to Google Drive (device flow) and choose the folder name. Built in code because
 * extensions cannot easily add layout resources to X.
 */
@SuppressWarnings("unused")
public class DriveSetupActivity extends Activity {

    static final String EXTRA_PENDING_STATUS = "kirb_pending_status";

    private TextView status;
    private TextView code;
    private Button signIn;
    private Button openDevice;
    private EditText folderName;
    private Button saveFolder;
    private Button signOut;

    private volatile DriveAuth.DeviceCode deviceCode;
    private volatile boolean polling;
    private String pendingStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pendingStatus = getIntent().getStringExtra(EXTRA_PENDING_STATUS);
        setTitle("Save to Drive");
        setContentView(buildLayout());
        refresh();
    }

    @Override
    protected void onDestroy() {
        polling = false;
        super.onDestroy();
    }

    private View buildLayout() {
        int pad = dp(20);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Save to Drive");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        status.setPadding(0, dp(12), 0, dp(12));
        root.addView(status);

        signIn = button(root, "Sign in with Google", v -> startSignIn());

        code = new TextView(this);
        code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        code.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        code.setGravity(Gravity.CENTER);
        code.setTextIsSelectable(true);
        code.setPadding(0, dp(16), 0, dp(8));
        root.addView(code);

        openDevice = button(root, "Copy code & open google.com/device", v -> openVerificationPage());

        TextView folderLabel = new TextView(this);
        folderLabel.setText("Drive folder name (created by this patch, you can move it in Drive later)");
        folderLabel.setPadding(0, dp(20), 0, dp(4));
        root.addView(folderLabel);

        folderName = new EditText(this);
        folderName.setSingleLine(true);
        folderName.setInputType(InputType.TYPE_CLASS_TEXT);
        root.addView(folderName);

        saveFolder = button(root, "Create folder", v -> createFolder());
        signOut = button(root, "Sign out", v -> {
            polling = false;
            new Thread(() -> {
                DriveAuth.signOut(this);
                DriveConfig.clearFolder(this);
                runOnUiThread(this::refresh);
            }).start();
        });

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        return scroll;
    }

    private Button button(LinearLayout parent, String text, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        parent.addView(button, params);
        return button;
    }

    private void refresh() {
        boolean credentials = DriveAuth.hasClientCredentials();
        boolean signedIn = DriveConfig.isSignedIn(this);
        boolean ready = DriveConfig.isReady(this);
        DriveAuth.DeviceCode pending = deviceCode;

        if (!credentials) {
            status.setText("This build has no Google OAuth client. Rebuild the patches with the client "
                    + "ID and secret set (see the repo README).");
        } else if (ready) {
            status.setText("Ready. Shared X posts are saved to the Drive folder \""
                    + DriveConfig.folderName(this) + "\".\n\nShare a post and pick \"Save to Drive\".");
        } else if (signedIn) {
            status.setText("Signed in. Now create the Drive folder for your saves.");
        } else if (pending != null) {
            status.setText("Open google.com/device, enter this code and allow access. "
                    + "This screen continues by itself once you approved.");
        } else {
            status.setText("Sign in once so X can upload to your Google Drive. "
                    + "The patch can only see files it created itself.");
        }

        signIn.setVisibility(credentials && !signedIn && pending == null ? View.VISIBLE : View.GONE);
        code.setVisibility(!signedIn && pending != null ? View.VISIBLE : View.GONE);
        openDevice.setVisibility(!signedIn && pending != null ? View.VISIBLE : View.GONE);
        if (pending != null) code.setText(pending.userCode);

        folderName.setVisibility(signedIn ? View.VISIBLE : View.GONE);
        saveFolder.setVisibility(signedIn ? View.VISIBLE : View.GONE);
        saveFolder.setText(ready ? "Use a new folder with this name" : "Create folder");
        if (folderName.getText().length() == 0) folderName.setText(DriveConfig.folderName(this));
        signOut.setVisibility(signedIn ? View.VISIBLE : View.GONE);
    }

    private void startSignIn() {
        signIn.setEnabled(false);
        new Thread(() -> {
            try {
                DriveAuth.DeviceCode started = DriveAuth.startDeviceFlow();
                deviceCode = started;
                runOnUiThread(() -> {
                    signIn.setEnabled(true);
                    refresh();
                    openVerificationPage();
                });
                poll(started);
            } catch (IOException e) {
                fail("Could not start sign-in", e);
                runOnUiThread(() -> signIn.setEnabled(true));
            }
        }).start();
    }

    private void poll(DriveAuth.DeviceCode started) {
        polling = true;
        try {
            while (polling && System.currentTimeMillis() < started.expiresAtMs) {
                Thread.sleep(started.intervalSeconds * 1000L);
                if (DriveAuth.pollDeviceFlow(this, started)) {
                    deviceCode = null;
                    runOnUiThread(() -> {
                        refresh();
                        // Signed in again with the folder still set: save what was shared.
                        if (pendingStatus != null && DriveConfig.isReady(this)) {
                            UploadQueue.enqueue(this, pendingStatus);
                            pendingStatus = null;
                            finish();
                        }
                    });
                    return;
                }
            }
            if (polling) throw new IOException("The code expired, try again");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            fail("Sign-in failed", e);
        } finally {
            polling = false;
        }
        deviceCode = null;
        runOnUiThread(this::refresh);
    }

    private void openVerificationPage() {
        DriveAuth.DeviceCode pending = deviceCode;
        if (pending == null) return;
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Google code", pending.userCode));
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(pending.verificationUrl)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Open " + pending.verificationUrl + " in a browser", Toast.LENGTH_LONG).show();
        }
    }

    private void createFolder() {
        String name = folderName.getText().toString().trim();
        if (name.isEmpty()) name = DriveConfig.DEFAULT_FOLDER_NAME;
        String finalName = name;
        saveFolder.setEnabled(false);
        new Thread(() -> {
            try {
                String id = DriveClient.createFolder(this, finalName);
                DriveConfig.setFolder(this, id, finalName);
                runOnUiThread(() -> {
                    saveFolder.setEnabled(true);
                    Toast.makeText(this, "Created Drive folder \"" + finalName + "\"", Toast.LENGTH_SHORT).show();
                    refresh();
                    if (pendingStatus != null) {
                        UploadQueue.enqueue(this, pendingStatus);
                        pendingStatus = null;
                        finish();
                    }
                });
            } catch (IOException e) {
                fail("Could not create the folder", e);
                runOnUiThread(() -> {
                    saveFolder.setEnabled(true);
                    refresh();
                });
            }
        }).start();
    }

    private void fail(String what, Exception e) {
        Log.e(UploadQueue.TAG, what, e);
        runOnUiThread(() -> Toast.makeText(this, what + ": " + e.getMessage(), Toast.LENGTH_LONG).show());
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
