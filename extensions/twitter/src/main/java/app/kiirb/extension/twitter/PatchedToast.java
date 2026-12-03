package app.kiirb.extension.twitter;

import android.content.Context;
import android.widget.Toast;

/**
 * Called from bytecode injected by PatchedToastPatch into X's Application.onCreate().
 */
@SuppressWarnings("unused")
public final class PatchedToast {

    public static void show(Context context) {
        try {
            Toast.makeText(context, "Kiirb patches active", Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
            // Never crash the host app because of a debug toast.
        }
    }
}
