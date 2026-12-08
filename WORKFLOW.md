# Making X (Twitter) patches with Morphe

## Layout

```
patches/src/main/kotlin/app/kiirb/patches/twitter/   # Kotlin patches + fingerprints (run at patch time)
extensions/twitter/src/main/java/app/kiirb/extension/twitter/   # Java code that ends up INSIDE the app
reference/   # (gitignored) template, official morphe-patches, Piko (crimera/piko), Morphe docs
tools/       # (gitignored) Morphe CLI jar, jadx
apks/        # (gitignored) original X .apkm files
```

## One-time setup

1. **GitHub PAT for GitHub Packages.** The Morphe Gradle plugin and patcher are on GitHub Packages, and
   those need a token even though they are public. Create a *classic* token with only `read:packages`:
   https://github.com/settings/tokens/new?scopes=read:packages&description=Morphe
   Then add to `~/.gradle/gradle.properties`:
   ```properties
   gpr.user = Kiirb
   gpr.key = ghp_...
   ```
2. **Tools** (into `tools/`):
   - Morphe CLI: https://github.com/MorpheApp/morphe-desktop/releases (`morphe-desktop-*-all.jar`)
   - jadx (decompiler): https://github.com/skylot/jadx/releases (`jadx-*.zip`, run `bin/jadx-gui`)
3. **Original APK:** X `12.48.1-prod.01` (or `12.46.1-prod.01`) as **.apkm** from APKMirror, into `apks/`. Don't unsplit it.

## Build and patch

```sh
./gradlew buildAndroid                      # -> patches/build/libs/patches-*.mpp
java -jar tools/morphe-desktop-*-all.jar list-patches --patches patches/build/libs/patches-*.mpp
java -jar tools/morphe-desktop-*-all.jar patch \
  --patches patches/build/libs/patches-*.mpp \
  -e "Save to Drive" \
  --out apks/x-patched.apk apks/x-12.48.1.apkm --install
```

To use your patches together with Piko, pass both bundles (`--patches piko.mpp --patches yours.mpp`), or
add both as sources in Morphe Manager. Morphe Manager can also load a local `.mpp` file.

## Writing a new patch: the loop

1. **Find the code.** Open the .apkm (or its `base.apk`) in jadx-gui. Code is obfuscated, so search for
   **strings** (log tags, JSON keys, feature-flag names like `"..._enabled"`, error messages). Strings
   survive obfuscation; class/method names don't.
2. **Write a fingerprint** that finds that method by stable traits: strings, return type, parameter
   count/types (obfuscated types as plain `"L"`), access flags, calls to framework/library methods,
   and `custom = { method, classDef -> ... }` for anything else. Never use obfuscated names like `Lcom/x/a8f;`.
   See `reference/morphe-patches/docs` and the patcher docs:
   https://github.com/MorpheApp/morphe-patcher/blob/main/docs/2_2_1_fingerprinting.md
3. **Change the bytecode** in `execute { }`: `addInstructions`, `replaceInstruction`, `returnEarly(...)`,
   etc. Keep the smali tiny, and put real logic in a Java class in `extensions/twitter`, called with
   `invoke-static`.
4. Build, patch, install, check `adb logcat`. If a fingerprint fails, the patch errors with its name.

## X-specific tips (from reading Piko)

- Current X (`12.4x-prod`) is the rewritten app Piko calls **NewX**: Kotlin coroutines/Flows, Compose UI.
  The old patches for `12.19.1-release.0` don't apply to it.
- Many features are controlled by **feature switches** (server flags). Overriding a flag is often the
  simplest patch (see `reference/piko/patches/src/main/kotlin/app/crimera/patches/newx/utils/FeatureFlags.kt`).
- Good, small examples to study: `newx/timeline/HideWhoToFollowPatch.kt`, `HideDiscoverMorePatch.kt`,
  `HideNewPostPillPatch.kt`, `TimelineFilterPatch.kt`.
- Piko is GPLv3. If you copy code from it, your repo must stay GPLv3 (the template already is).

## Google OAuth client (Save to Drive)

"Save to Drive" needs a Google OAuth client (type "TVs and Limited Input devices", scope `drive.file`).
It is baked into the patches at build time and never committed:

- **Locally:** put the downloaded client JSON at `secrets/google-oauth.json` (gitignored).
- **CI:** repository secrets `GOOGLE_OAUTH_CLIENT_ID` and `GOOGLE_OAUTH_CLIENT_SECRET`
  (Settings → Secrets and variables → Actions), passed to the build in `release.yml`.

Without them the build still works, but applying "Save to Drive" fails with an error.

Debugging on the phone: `adb logcat -s KirbDrive`.
