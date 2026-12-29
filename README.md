# L3150 Plus

[Português](README.pt-BR.md)

Android app that prints PDFs and photos on the **Epson L3150**, with guided two-sided printing and booklets. It works on the local network or over a USB cable, with no account, ads or cloud.

> **Status: early version.** Two-sided and slow printing were confirmed on a real L3150 over USB. Wi-Fi, booklets and photo paper still need reports from real printers.

This is an independent project. It is not affiliated with or endorsed by Seiko Epson Corporation. Epson is a trademark of its owner, mentioned only to state compatibility.

<p>
  <img src="docs/images/setup.png" width="200" alt="Setting up a two-sided job">
  <img src="docs/images/progress.png" width="200" alt="Map of the sheets while printing">
  <img src="docs/images/turn.png" width="200" alt="How to turn the stack">
  <img src="docs/images/help.png" width="200" alt="Guide to connect the printer">
</p>

## Download

Get the APK from the [latest release](https://github.com/rya112/epson-l3150-plus/releases/latest) and open it on the phone. Android 9 or later is required, and Android asks for permission to install apps from outside the store. `SHA256SUMS.txt` lets you check the file.

## Features

- Two-sided printing in batches, with instructions for turning the paper
- Booklets, in one fold or several
- 1, 2 or 4 pages per side, page ranges, copies and shades of gray
- Automatic, portrait or landscape orientation
- Photos shown whole or filling the page
- Standard, high and slow (one-direction) printing, several paper types and sizes
- Brightness and contrast
- Preview of every side before printing
- Tells when the printer is out of paper and, over Wi-Fi, whether it is ready and when it has stopped
- Continues from the right sheet after a jam or a dropped connection, or after Android closes the app
- Help section that checks the connection and walks through the fix, including a changed Wi-Fi password, and through poor print quality
- Scans over Wi-Fi, in color or shades of gray, and saves or shares several pages as one PDF, or a page as JPEG. Pages can be turned and cropped
- Starts the nozzle check and the cleaning of the print head
- Developer mode with a print log: tap the version on the first screen 5 times
- English and Brazilian Portuguese

Draft quality is an **experimental** option. Borderless printing, scanning over USB and ink levels are not supported.

## Two-sided printing

The L3150 cannot turn paper by itself. The app prints the fronts of a batch, asks you to turn the stack, and prints the backs. The printer receives pages faster than it prints them, so wait for every sheet before touching the paper; the app asks you to confirm it. The default batch has 20 sheets and the maximum is 30, the limit in the printer manual. If a sheet jams, only that batch is affected.

Before the first two-sided job, open **Printer > Two-sided setup** and print the 3-sheet test. Two switches correct the order and the direction of the backs.

## Connection

- **Wi-Fi:** the printer is found automatically, or you can type its IP address. The app asks Android for the Wi-Fi network explicitly, so traffic does not go to mobile data. It retries while the printer wakes up, and searches again if the address changed. Reserving an IP for the printer in the router still helps.
- **USB:** connect the printer's cable to the phone with an OTG adapter. Some phones have an OTG switch in the settings that must be on. If the printer is not found, open **Printer > Show USB details** and include that text in an issue.

An app cannot fix a weak signal. The L3150 only uses 2.4 GHz Wi-Fi.

## Privacy and security

- Only private network addresses are accepted. Android's `INTERNET` permission is required to open any network connection, including local ones.
- There is no analytics and no server.
- The print log only exists in developer mode and stays on the phone. It never holds the name or content of a document.
- Documents are copied to private storage and deleted when closed, or the next time the app starts. The copy of an interrupted job is kept so that you can continue it. It is deleted when the job ends or is discarded, or the first time the app starts after 24 hours.
- Scanned pages stay in private storage and are deleted when you leave the scan screen. If the app is closed on that screen, they come back for up to 24 hours. What you crop is left out of the saved or shared file. Sharing makes a copy that only the app you choose can read. It is deleted the next time the app starts.
- Data travels unencrypted on the local network, for printing and for scanning. Avoid untrusted networks.

## Building

You need JDK 17 and the Android SDK (platform 37.2). On Windows, use `gradlew.bat`.

```sh
./gradlew :core:test :app:testDebugUnitTest   # tests
./gradlew :app:installDebug                    # build and install on a connected phone
```

Every CI run also attaches a debug APK.

### Printing from a computer

The same engine has a command line version, useful for testing the printer without a phone:

```sh
./gradlew :cli:installDist
cli/build/install/l3150plus/bin/l3150plus document.pdf --preview out --mode booklet
cli/build/install/l3150plus/bin/l3150plus document.pdf --host 192.168.0.50 --mode duplex
cli/build/install/l3150plus/bin/l3150plus document.pdf --usb /dev/usb/lp0 --quality high
```

### Project layout

| Module | Contents |
| --- | --- |
| `core` | Protocol encoder, sheet planning, page geometry, network. Pure Kotlin. |
| `cli` | Command line tool |
| `app` | Android app |

See also the [architecture](docs/ARCHITECTURE.md), the [printer language](docs/PROTOCOL.md), [how to contribute](CONTRIBUTING.md) and the [changelog](CHANGELOG.md).

## Releasing

1. Create a signing key once and keep a backup. Losing it means users cannot update the app.
   ```sh
   keytool -genkeypair -keystore release.jks -alias l3150plus -keyalg RSA -keysize 4096 -validity 10000
   ```
2. In **Settings > Secrets and variables > Actions**, add `KEYSTORE_BASE64` (output of `base64 -w0 release.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.
3. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, update both changelogs, then push a tag:
   ```sh
   git tag v1.0.0 && git push origin v1.0.0
   ```

## License

[MIT](LICENSE)
