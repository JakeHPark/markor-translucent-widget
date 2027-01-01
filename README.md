# Markor translucent widget

This patch adds a background opacity slider to Markor's To-Do settings. At 100%, the widget uses the original background. At 0%, its background is transparent.

<a href="Screenshot.jpg"><img src="Screenshot.jpg" width="280" alt="Markor translucent widget screenshot"></a>

## App updates

Install the APK from [this fork's GitHub Releases](https://github.com/JakeHPark/markor-translucent-widget/releases).
Markor checks GitHub once a day when you open it. In **Settings → App updates**,
you can turn automatic checks off or select **Check for updates** at any time.

If an update is available, Markor shows the release notes and asks before
downloading the APK. It verifies the download and opens Android's install
prompt. Android may ask you to allow Markor to install apps the first time.
The updater works with APKs signed by this fork's release key. If you already
have a build from before this feature was added, install the new APK manually
once to get the updater.

## Automatic builds

A scheduled workflow checks Markor’s upstream branch every 15 minutes and
starts an APK build only for a new commit. Fork pushes do not trigger APK
builds. Use **Check for new Markor commits** in GitHub Actions to check
immediately.

## License

The original contributions in this repository are licensed under the
[MIT License](LICENSE). Markor code included as patch context and in the
built app is covered by [Markor's upstream license](https://github.com/gsantner/markor/blob/master/LICENSE.txt).
