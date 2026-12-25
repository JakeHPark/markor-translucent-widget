# Markor translucent widget

This patch adds a background opacity slider to Markor's To-Do settings. At 100%, the widget uses the original background. At 0%, its background is transparent.

## Automated builds

GitHub Actions polls [Markor's master branch](https://github.com/gsantner/markor/tree/master) every 15 minutes and also runs on manual dispatch. Each run processes the oldest unbuilt commit on the branch's first-parent history, starting with `7ed65942`. A burst of commits is processed over successive runs. If a patch or build fails, the workflow retries that commit on the next run. It applies the patch with a three-way Git merge and publishes the patched debug APK as a prerelease and a workflow artifact. The prerelease tag records the full upstream commit SHA.

When dispatching manually, select **Rebuild the current upstream tip** to build the latest commit again and publish a separate prerelease. Use this after setting or changing the signing secrets.

### APK signing

By default, each runner signs with its own debug key. To install successive builds as updates, set these repository Actions secrets using the same keystore for every build:

- `ANDROID_KEYSTORE_BASE64` – the base64-encoded keystore file
- `ANDROID_KEYSTORE_PASSWORD` – the keystore password
- `ANDROID_KEY_ALIAS` – the signing key alias
- `ANDROID_KEY_PASSWORD` – the signing key password

The APK uses Markor's regular application ID. Android requires the existing installation to have the same signing key for an in-place update.
