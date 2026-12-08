# Plan: "Save to Drive" for X

Goal: send images, GIFs and videos from X to a chosen Google Drive folder with as few taps as possible.

## Decisions (2026-12-03)

- **Own patch** that uploads directly with the Drive REST API. No sync app.
- **Trigger:** "Save to Drive" in the share menu first; a one-tap button later.
- **Folder:** the patch creates the folder (`drive.file` scope). It can be moved or renamed in Drive afterwards.
- **Must work together with Piko** on the same APK.

## Phase 1: Google Cloud setup (manual, once)

1. https://console.cloud.google.com → new project, e.g. `kirb-x-drive`.
2. APIs & Services → Library → enable **Google Drive API**.
3. OAuth consent screen → External → app name, your email → scope `.../auth/drive.file`.
   Then **Publish app** ("In production"). `drive.file` is non-sensitive, so no verification is needed.
   Staying in "Testing" would make Google drop the login every 7 days.
4. Credentials → Create OAuth client ID → type **TVs and Limited Input devices**.
   Keep the client ID + secret. For a personal installed app the secret isn't truly secret, but
   keep it out of the public repo anyway: it goes in as a patch option or a gitignored file.

## Phase 2: extension code (`extensions/twitter`, plain Java, no extra libraries)

- `DriveAuth`: OAuth device flow (`oauth2.googleapis.com/device/code` → show code + open
  google.com/device → poll `/token`). Store the refresh token in private SharedPreferences;
  refresh the access token on demand.
- `DriveFolder`: create the folder on first setup (name chosen by the user), store its file ID.
- `DriveUploader`: resumable upload (`uploadType=resumable`) with `parents=[folderId]`, so large
  videos survive network drops. Runs on a background thread with a progress notification, then a
  "Saved to Drive" toast. Queue + retry on failure.
- `MediaResolver`: post URL → media list, best quality:
  images `pbs.twimg.com/media/<id>?format=<ext>&name=orig`, videos/GIFs = highest-bitrate MP4
  variant (X GIFs are MP4; keep them as MP4).
  First try: the public embed endpoint `cdn.syndication.twimg.com/tweet-result?id=…&token=…`.
  It's unofficial and can break or miss protected or age-restricted posts. Fallback later: read the
  media from X's own in-app models (Phase 4 needs that anyway).
- `SaveToDriveActivity`: transparent activity, receives `ACTION_SEND text/plain`, extracts the
  status ID, enqueues the upload, finishes right away. If not signed in or no folder is set,
  it opens setup instead.

## Phase 3: patch (Kotlin)

- Resource patch: add `SaveToDriveActivity` with an `ACTION_SEND` intent filter (label
  "Save to Drive") to X's `AndroidManifest.xml`. Optionally add a launcher shortcut that opens setup.
- No bytecode hooks in this phase, so it doesn't touch the same code Piko changes and should survive X updates.
- Verify with Piko + this bundle applied together.

## Phase 4: one-tap button (later)

- Use jadx on X `12.46.1-prod.01`. Starting points from Piko: strings `MediaContentImage(mediaId=`,
  `MediaContentGif(mediaId=`, `MediaContentVideo(mediaId=`, and Piko's `InlineDownloadButton`,
  `MediaSheetFilter`, `PostOptionsFilter`.
- Add "Save to Drive" to the media long-press sheet or post options, reusing Phase 2's uploader with
  media URLs taken directly from the model (no syndication lookup).
- Must not hook the same spots as Piko in a way that conflicts. Test both bundles together.

## Needed before coding

- [x] Phase 1 Google Cloud setup → client ID + secret (2026-12-03)
- [ ] X `12.46.1-prod.01` `.apkm` in `apks/`
- [ ] jadx in `tools/` (for Phase 4)
