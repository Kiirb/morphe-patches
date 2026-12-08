package app.kiirb.patches.twitter.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object Constants {
    /**
     * X / Twitter. Recent X builds (12.4x "prod") are the rewritten app that Piko calls "NewX";
     * older "release" builds (e.g. 12.19.1-release.0) are the legacy app with very different code.
     *
     * Keep the versions here to ones you actually tested. Piko's current targets are a good
     * starting point because you can combine your patches with Piko on the same APK.
     */
    val COMPATIBILITY_X = Compatibility(
        name = "X",
        packageName = "com.twitter.android",
        // X is distributed as a split bundle on APKMirror. Morphe patches the .apkm directly.
        apkFileType = ApkFileType.APKM,
        appIconColor = 0x000000,
        targets = listOf(
            AppTarget(version = "12.46.1-prod.01", minSdk = 29),
            AppTarget(version = "12.48.1-prod.01", minSdk = 29),
        ),
    )

    const val EXTENSION_PACKAGE = "Lapp/kiirb/extension/twitter"
}
