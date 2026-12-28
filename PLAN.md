# Galleon plan

Status: milestones 6 to 9 are built, 2026-12-28; video editing is not released yet. Versions so far are signed with a throwaway key that has no backup. Still to check on the phone: TalkBack, Storage Scopes, the screenshot edit button, and video editing with real recordings, including HDR and 4K.

## Goal

Galleon is an Android gallery with one built-in editor for both photos and screenshots. It uses Material 3 Expressive, works fully offline, and is distributed through GitHub.

### In the first release

- **Gallery:** date grid, albums, photo viewer, video playback, multi-select, favorites, trash, share
- **Similar photos:** groups of copies and quick retakes, to keep the best and trash the others
- **Photo editing:** crop, rotate, flip, straighten, light and color adjustments, filters
- **Markup:** pen, highlighter, eraser, arrows, shapes, text, and hiding areas by solid fill, blur or pixelation
- **Re-editing:** edits made in Galleon can be reopened and changed
- **Screenshots:** the system's screenshot edit button can open Galleon

### After the first release

- **Video editing:** built, not yet released. Cut, join, crop, turn and mute videos, and convert them to a common format, a smaller size, a GIF or only the sound. Change speed, apply filters and adjustments, draw and write on videos, and add music and fades. See milestones 7 to 9.

### Not in the first release

AI tools, RAW development, curves and masks, video editing, cloud sync, a locked folder, stitching screenshots, a notification after each screenshot.

## Decisions

| Topic | Decision |
|---|---|
| Android version | 13 and later (`minSdk 33`), targeting SDK 37 and compiled against 37.2, which Compose requires |
| Distribution | GitHub releases only; no proprietary libraries |
| Network | No `INTERNET` permission |
| Editors | One editor for photos and screenshots |
| Saving | "Save as copy" by default; "Overwrite" is also offered |
| Main test device | A phone running GrapheneOS |
| License | GPL-3.0-or-later |
| Application ID | `io.github.first_uninteresting_username.galleon`. It can't change after release. |

## Technology

Latest stable versions on 2026-12-28. All are in use and work together.

| Purpose | Choice |
|---|---|
| Build | Gradle 9.9.4, Android Gradle Plugin 9.5.3, Kotlin 2.5.0 |
| UI | Compose BOM 2026.12.00, Material3 1.5.0, Adaptive 1.3.0 |
| Navigation | Navigation 3 1.2.2 |
| Thumbnails | Coil 3.7.0, without its network modules, showing the previews that Android keeps |
| Zooming large photos | Telephoto 0.19.0 |
| Video playback | Media3 ExoPlayer 1.11.2 |
| Video editing | Media3 Transformer, Effect, Muxer and Inspector Frame 1.11.2. The preview uses `CompositionPlayer`, which is still experimental. |
| Edit history | One JSON file, kotlinx.serialization 1.13.0. It holds too few records to need a database. |
| Settings | DataStore 1.3.0 |
| Drawing | Ink 1.0.0 (Apache-2.0). Contains a 2 MB native library. |
| Metadata | ExifInterface 1.4.2 |

Dependencies are passed through constructors; there is no injection framework. A Nix dev shell in this repository supplies the JDK and tools. `dev.sh` installs a separate "Galleon Dev" app on a connected phone and applies code changes on save, using the experimental Compose Hot Reload plugin, which other builds do not load.

## Architecture

| Module | Responsibility | Depends on |
|---|---|---|
| `:app` | Screens, navigation, theme, settings, intent handling | `:media`, `:editor` |
| `:media` | Reading and changing MediaStore, permissions, saving files | nothing |
| `:editor` | Edit model, rendering, editor UI | nothing |

`:editor` receives an image source and returns a rendered result. It knows nothing about MediaStore, so it can be tested alone.

### Media access

- MediaStore is the source of truth. Galleon does not keep its own copy of the library; it queries MediaStore and refreshes when it reports a change.
- Permissions: `READ_MEDIA_IMAGES` and `READ_MEDIA_VIDEO`, plus `READ_MEDIA_VISUAL_USER_SELECTED` on Android 14+. `ACCESS_MEDIA_LOCATION` is requested only when location data is needed.
- Saving a video runs in a foreground service, which needs the `FOREGROUND_SERVICE` permissions. `POST_NOTIFICATIONS` is optional and requested with the first save, to show the progress outside the app.
- Trash, favorite, delete and overwrite go through the system's confirmation dialogs. Settings offers the optional "media management" access, which reduces those prompts.
- Three limited states need their own explanation: permission denied, only selected photos allowed, and access that looks full but returns little or nothing. GrapheneOS Storage Scopes causes the last one.

### Similar photos

- Each photo's thumbnail is reduced to a 24 by 24 grid of brightness and an average color. These are cached, so only new and changed photos are read again.
- Copies are grouped whenever they were taken. Photos that only resemble each other are grouped if taken within a minute, and never if they are PNGs, as screenshots of one app look alike.
- Nothing is selected in advance. "Best" is a guess from favorites, resolution and file size.

### Edit model

An edit is a versioned document, not changed pixels:

```text
EditDocument
  version
  geometry      crop, rotation, flip, straighten angle
  adjustments   exposure, contrast, highlights, shadows, warmth, tint, saturation, ...
  filter        id, strength
  marks         strokes, lines, arrows, shapes, text, and hidden areas (solid, blur, pixelate)
```

- Positions are stored relative to the original image, so they survive later crops and work at any resolution.
- Undo and redo step through previous documents.
- Render order is fixed: adjustments, filter, hidden areas, other marks, then geometry.
- The undo history is kept in a private draft file, so an edit survives the app being killed. Drawings can be too large for Android's saved state.

### Rendering

Preview and export place the image with the same matrix and color it with the same AGSL shader. The preview uses an image of up to 12 megapixels. The export decodes the full-size original, applies the geometry without the GPU, then changes the colors on the GPU in tiles. Edits that leave colors alone skip the GPU. Marks are drawn last, without the GPU.

Blur and pixelate average a reduced copy of the image into a tiny one and enlarge that, so the detail is really gone and tiles don't need to overlap. Marks also cover the HDR gain map, which would otherwise show what was hidden.

Colors are calculated in Display P3, so adjusting an image with a wider color space clips it to P3. Android 13 can only draw this in sRGB, so there the result is saved as sRGB. HDR gain maps are kept, and lose their color when the photo becomes black and white.

### Saving

**Save as copy**
1. Render to a new pending MediaStore entry, then publish it when complete.
2. Keep the format for JPEG and PNG. Save other formats as JPEG, or PNG if they have transparency.
3. Copy the metadata, reset orientation, and remove the old embedded thumbnail.
4. Store the edit document with references to the source and the copy.

**Overwrite**
1. Back up the original in private app storage.
2. Render to a temporary file and check that it decodes.
3. Write it over the target with truncation, so no old image data remains after the new file's end.
4. Offer "Revert to original" from the backup.

Limits to state in the app:
- Uninstalling Galleon deletes backups and edit history.
- Backups stay in private storage even after the edited photo is deleted, until the user clears them in the settings.
- If the source of a copy is deleted, the copy can only be edited as a flat image.
- Blurred or pixelated text can sometimes be recovered. Solid fill is the default for hiding things.

### Video editing

It uses Media3 Transformer, which works offline, and has its own edit document, because a video edit is a list of clips:

```text
VideoDocument
  version
  clips         source, start, end, geometry, adjustments, filter, speed, volume, fade from the clip before
  marks         the photo editor's marks, each with a start and end time
  music         source, start, volume, fades
  ending        fade at the end
```

The format, resolution and HDR are chosen with each save and are not part of the document.

- Everything that uses Media3's editing parts is in the `video` package of `:editor`. One function turns the document into Media3's `Composition`, which both the preview and the export use, so they can't drift apart.
- Tools act on the clip under the line in the middle of the timeline, so nothing has to be selected first.
- Crop, colors and markup use the photo editor's own screen on a still frame. Its result is stored with the clip, or with the time for which a mark is shown.
- Marks stay with the content below them when clips are cut, moved or change speed.
- Cuts are moved to the start of the frame that is shown.
- Cutting splits a clip in two. Removing a middle part is two cuts and a delete, so trimming, cutting and joining all work on the same list.
- When joined videos differ in shape, the first clip sets the frame and the others are fitted inside it with black bars. A clip without sound gets silence.
- Media3 can't join HDR and standard clips if the first is HDR, nor turn standard clips into HDR. A mixed video is therefore saved as standard, and Galleon says so.
- Conversion offers MP4 with H.264, which plays nearly everywhere, or H.265, which is smaller; the original resolution, 1080p or 720p; and HDR to standard. Only what the phone can encode is shown.
- Video and sound are copied without re-encoding where the edit allows it.
- Saving only the sound writes an M4A file to the Music folder.
- Android can't write GIFs, so Galleon needs its own small encoder. GIFs have at most 256 colors per frame and get large quickly, so length, size and frame rate are limited, and the estimated size is shown.
- Filters and adjustments use the photo editor's values. Its shader is AGSL and Media3 needs OpenGL, so both are built around the same text of color functions, and tests compare the results.
- Drawings, shapes and text stay in one place on the picture for the time they are shown. Solid, blurred and pixelated areas do too: they don't follow a moving subject, and Galleon says so.
- Music is chosen with the system's file picker, so no new permission is needed. Galleon comes with no music.
- There are only fades through black or white, because Media3's preview can't play a crossfade to its end. See milestone 9.
- Always saved as a copy. Backups for overwriting could take gigabytes.
- The save shows progress, can be cancelled, continues when the app is left, and checks for free space first.

### Screenshot entry

System UI sends `ACTION_EDIT` with an `image/png` URI and read and write access. Newer Android versions add the extra `edit_source = "screenshot"`.

- An exported activity accepts `ACTION_EDIT` for images and opens the editor directly. A separate one accepts `ACTION_SEND`.
- `edit_source = "screenshot"` opens on markup; anything else opens on adjustments. The extra is undocumented, so its absence must not break anything.
- Incoming URIs are untrusted: check type and size limits, and offer "Overwrite" only when write access was granted.
- Access may end with the activity, so an outside source is copied privately if the edit is to stay re-editable.
- GrapheneOS's default configuration names no editor, so Android shows its app chooser. Selecting Galleon and "Always" should make it permanent. This comes from source code and user reports and still needs testing on the phone.
- Phones that hardcode another editor use Share → Galleon instead.

## Design

| Area | Material 3 Expressive elements |
|---|---|
| Theme | Dynamic color, expressive motion scheme, emphasized typography |
| Gallery grid | Pinch to change density, with small sizes grouped by month; hold and drag to select; a fast-scroll handle with the month; shape change on selection, floating toolbar for selection actions |
| Navigation | Short navigation bar on phones, navigation rail on wide screens |
| Viewer | Shared transition from the grid, floating toolbar, controls that hide on tap |
| Editor | Neutral dark surroundings so colors are judged fairly, connected button group for modes, floating toolbar for tools |
| Saving | Split button: "Save copy" with "Overwrite" in its menu |
| Video | Shape-changing play button, and a seek bar that waves during playback |
| Progress | Expressive loading and wavy progress indicators |

The bouncy motion is for controls only. Image position, crop handles and sliders follow the finger exactly. Animations respect the system's reduced-motion setting, and every gesture has a button alternative.

## Milestones

Each one ends with an app that can be installed and used.

### 1. Setup
Nix dev shell, three modules, theme, navigation shell, and CI for build, lint and unit tests.

**Done when:** a clean checkout builds with one command, the app opens on the phone, and CI fails if the merged manifest contains `INTERNET`.

### 2. Gallery
Permissions, date grid, albums, viewer, video, multi-select, favorites, trash, share.

**Results on the phone:** with 21,000 items, 0.4% of frames are late at the default thumbnail size and up to 3% with small thumbnails. If the app is installed without being compiled, over 40% can be late.

**Done when:** a 20,000-item test library scrolls smoothly on the phone, all three limited-access states are explained, and changes made by other apps appear without a restart.

### 3. Editor core and screenshot entry
**Test the risks first**, in throwaway code:
1. Preview and export match, using one shader.
2. A 50 MP photo exports without running out of memory.
3. HDR gain maps can be preserved through a crop. If not, Galleon saves a standard image and says so.

Then: crop, rotate, flip, straighten, undo and redo, save as copy, overwrite, revert, re-edit, and the edit and share entries.

**Results on the phone:** HDR gain maps survive cropping and turning. A 50 MP export takes about 1.4 seconds. One shader drawn in GPU tiles differs from a single pass by at most 3 of 255 levels.

**Done when:** the screenshot edit button on GrapheneOS opens Galleon, metadata survives, and a test confirms that an overwritten file contains no old data.

### 4. Photo tools
Light and color adjustments, filters with strength, and press-to-compare.

**Results on the phone:** a 50 MP export with colors takes about 3 seconds. In a non-debuggable build, about 1 in 400 frames is late while dragging a slider; debug builds are visibly slower.

**Done when:** every adjustment has reference-image tests and sliders stay smooth on the phone.

### 5. Markup
First, test whether Ink strokes can be saved, reopened and exported at full size. If not, use a small custom stroke renderer. Then: pen, highlighter, eraser, arrows, shapes, text and hiding areas.

**Results on the phone:** Ink strokes survive saving, take about 400 bytes per 200 points, and draw at 50 MP without the GPU.

**Done when:** every item can be selected, changed and deleted after reopening an edit, and solid-filled areas contain none of the original pixels in the export.

### 6. Release
TalkBack, large text, clearing old backups, tablet and foldable layouts, translations setup, performance profiles, signing, GitHub release.

Crop and markup offer screen reader actions in place of gestures. The translation setup lists languages automatically; there are no translations yet. How to release is described in `CONTRIBUTING.md`.

**Done when:** a signed release is on GitHub.

### 7. Video: cut, join and convert
**Test the risks first**, in throwaway code on the phone, with newly recorded clips:
1. Cuts land on the chosen frame, and how long they take with and without re-encoding.
2. HDR survives a cut and a crop, and converts to standard without looking washed out.
3. Clips with different sizes, frame rates and sound join with picture and sound in sync.
4. The preview plays across cuts smoothly. Media3's player for this, `CompositionPlayer`, is still experimental; an ExoPlayer playlist is the alternative.
5. Date and location can be written to the result.

Then, in this order:
1. **Cut:** timeline with thumbnails, split, delete, trim, mute, undo and redo, save as copy. Opened from the viewer and from other apps.
2. **Join:** select several videos in the gallery, or add more in the editor, and reorder them.
3. **Convert:** format, resolution, HDR to standard, and only the sound, with an estimated file size.
4. **Crop, turn and flip** for each clip, using the photo editor's crop math.
5. **Speed** for each clip, from a quarter to four times, keeping the pitch of the sound.
6. **GIF** from a short selection.

**Results on the phone:**
- Cuts land on the exact frame. Cutting 6 seconds of 1080p takes 1 second when it can be copied and 3 seconds when it is encoded again.
- Trimming without encoding by an MP4 edit list is not used, because the removed part would stay in the file.
- HDR survives cutting and cropping. Converted to standard it looks rather dark, which is how Android converts it.
- Five clips with different sizes, frame rates, sound and HDR join into 10 seconds in 18 seconds. Sound starts and stops within 45 ms of its clip, also after a speed change.
- Android's own frame reader returns only the key frames of HDR videos, so Media3 reads those stills.
- `CompositionPlayer` plays across cuts in time and without pausing. It drops some frames where 60 fps clips are included. Seeking takes about half a second.

**Done when:** clips from different sources join with sound in sync, a cancelled or failed save leaves no file behind, and every timeline gesture has a button alternative.

### 8. Video: color and markup
**Test the risk first:** the ported shader matches the photo editor, also with HDR, and the preview stays smooth at 4K.

Then: adjustments and filters for one clip or all, press-to-compare, and the markup tools with a start and end time for each item.

**Results on the phone:** exported frames differ from the same edit made to a photo by at most 6 of 255 levels, for all filters.

**Done when:** a frame of an exported video matches the same edit made to a photo within a small tolerance, and solid-filled areas contain none of the original pixels while they are shown.

### 9. Video: music and transitions
**Test the risk first:** whether two overlapping clips can be blended in both preview and export. If not, only fades through black or white are offered.

Then: background music with trimming, volume, fades and looping, volume for each clip, fades, and crossfades if the test succeeds.

**Results on the phone:** two overlapping clips blend correctly in the export, but `CompositionPlayer` never reaches the end of such a video, at any resolution. There are therefore only fades through black or white.

**Done when:** music stays in sync through cuts, speed changes and transitions, and the preview matches the saved video.

## Testing

| Level | Covers |
|---|---|
| Unit tests | Edit model, geometry math, undo, document version upgrades |
| Device tests | MediaStore changes, intents, saving, metadata, shader reference images |
| On the phone | Screenshot button, Storage Scopes, HDR, drawing latency, scrolling |

CI runs the unit tests. The device tests run on a connected phone with `./gradlew connectedDebugAndroidTest`.

Test images include every EXIF orientation, transparency, wide color, HDR, very large and very long images, and damaged files.

## Risks

| Risk | Response |
|---|---|
| Large exports run out of memory | Tiled export, proven before other tools are built |
| HDR or metadata is lost | Tested in milestone 3; tell the user when something can't be kept |
| Overwriting damages an original | Backup first, checked temporary file, copy as the default |
| Edit history loses track of a file whose MediaStore ID changes | Also compare name, size and date; fall back to editing it as a flat image |
| GPU differences between phones | Reference tests with a small tolerance, plus checks on the phone |
| Video export differs between phones, because each has its own encoders | Offer only what the phone reports, check the finished file, and explain failures |
| Media3's editing parts are still changing | Keep them in one package of `:editor`; update Media3 deliberately |
