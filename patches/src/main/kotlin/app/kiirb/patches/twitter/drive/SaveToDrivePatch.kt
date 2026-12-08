package app.kiirb.patches.twitter.drive

import app.kiirb.patches.twitter.shared.Constants.COMPATIBILITY_X
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.returnEarly

private const val DRIVE_PACKAGE = "app.kiirb.extension.twitter.drive"
private const val DRIVE_CONFIG_CLASS = "Lapp/kiirb/extension/twitter/drive/DriveConfig;"

@Suppress("unused")
val saveToDrivePatch = patch(
    name = "Save to Drive",
    description = "Adds \"Save to Drive\" to the share menu. Sharing a post uploads its images, GIFs " +
        "and videos in the best quality to a Google Drive folder you choose.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_X)

    extendWith("extensions/twitter.mpe")

    execute {
        if (OAuthConfig.CLIENT_ID.isEmpty() || OAuthConfig.CLIENT_SECRET.isEmpty()) {
            throw PatchException(
                "These patches were built without a Google OAuth client. Set secrets/google-oauth.json " +
                    "or GOOGLE_OAUTH_CLIENT_ID / GOOGLE_OAUTH_CLIENT_SECRET and rebuild.",
            )
        }

        // Bake the OAuth client into the extension.
        mutableClassDefBy(DRIVE_CONFIG_CLASS).methods.apply {
            first { it.name == "clientId" }.returnEarly(OAuthConfig.CLIENT_ID)
            first { it.name == "clientSecret" }.returnEarly(OAuthConfig.CLIENT_SECRET)
        }

        resourceXml("AndroidManifest.xml").use { manifest ->
            val application = manifest.elements("application").firstOrNull()
                ?: throw PatchException("No <application> in the manifest")

            // The share target. Exported so the system share sheet (and other apps) can reach it.
            application.appendChild("activity") {
                setAttribute("android:name", "$DRIVE_PACKAGE.SaveToDriveActivity")
                setAttribute("android:label", "Save to Drive")
                setAttribute("android:exported", "true")
                setAttribute("android:excludeFromRecents", "true")
                setAttribute("android:noHistory", "true")
                setAttribute("android:taskAffinity", "")
                setAttribute("android:theme", "@android:style/Theme.Translucent.NoTitleBar")
                appendChild("intent-filter") {
                    appendChild("action") { setAttribute("android:name", "android.intent.action.SEND") }
                    appendChild("category") { setAttribute("android:name", "android.intent.category.DEFAULT") }
                    appendChild("data") { setAttribute("android:mimeType", "text/plain") }
                }
            }

            // Sign-in and folder setup. Opened from the share target and from notifications.
            application.appendChild("activity") {
                setAttribute("android:name", "$DRIVE_PACKAGE.DriveSetupActivity")
                setAttribute("android:label", "Save to Drive")
                setAttribute("android:exported", "false")
                setAttribute("android:taskAffinity", "")
                setAttribute("android:theme", "@android:style/Theme.DeviceDefault.DayNight")
            }
        }
    }
}
