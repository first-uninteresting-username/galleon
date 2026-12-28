# Contributing

## Building

[Nix](https://nixos.org/download/) supplies the JDK and the Android SDK:

```bash
nix develop --command ./gradlew build
```

`./dev.sh` runs a separate app, Galleon Dev, on a connected phone and applies changes on save. The device tests also need a phone: `./gradlew connectedDebugAndroidTest`.

## Translating

The text is in two files, with notes for translators:

- `app/src/main/res/values/strings.xml`
- `editor/src/main/res/values/strings.xml`

Copy both into a folder named after the language next to `values`, such as `values-pl` or `values-pt-rBR`, and translate the copies. Android then lists the language in Galleon's settings without further changes.

Galleon Dev includes two fake languages for checking the layout: `en-XA` has longer text, and `ar-XB` runs from right to left.

## Updating the performance profile

The profile tells Android which code to compile when Galleon is installed. Update it before a release if the screens for browsing or editing changed much. Connect an unlocked phone that is set to English and has photos on it. Galleon Dev needs access to them, and only looks at them:

```bash
./gradlew :app:generateBaselineProfile -PbaselineProfile
```

## Releasing

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, and describe the changes in `CHANGELOG.md`.
2. Push a tag with the same version, such as `v0.2.0`. GitHub builds and signs the app and drafts a release.
3. Install the APK from the draft over the previous version, try it, and publish the draft.

The workflow needs two secrets in the `release` environment: `KEYSTORE`, a base64-encoded PKCS12 keystore whose key is named `galleon`, and `KEYSTORE_PASSWORD`. Keep a copy of both elsewhere. Android only accepts updates signed with the same key, so losing it means that everyone has to reinstall Galleon and lose their edit history.
