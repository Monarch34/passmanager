# PassManager

A password manager that keeps everything on your phone. No account, no server, no sync: your
passwords are in an encrypted vault on the phone, and your computer asks for them one at a time.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/phone-list-dark.png">
    <img src="docs/images/phone-list-light.png" width="240" alt="The vault on the phone: five entries under a search box">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/phone-fill-dark.png">
    <img src="docs/images/phone-fill-light.png" width="240" alt="Filling a login in Chrome: the two logins for github.com">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/phone-send-dark.png">
    <img src="docs/images/phone-send-light.png" width="240" alt="The phone asks: Send this password? Deny or Send">
  </picture>
</p>

- **Logins, cards, bank accounts, identities and notes**, with files attached, in one encrypted vault.
- **Autofill in Chrome** on the phone: fill a login, make one while signing up, or save the one you typed.
- **Your computer, without a copy of the vault.** Pair it with a QR code and approve each request on the phone.
- **Offline.** The only connection the phone app makes is to your own computer, on your own network.

## Install

Download the files from [Releases](../../releases/latest).

| | Needs | File |
|---|---|---|
| **Phone** | Android 12 or newer | `PassManager-<version>.apk` |
| **Computer** (optional) | Fedora or another RPM-based Linux, x86-64 | `passmanager-desktop-<version>-1.x86_64.rpm` |
| | Debian 12, Ubuntu 24.04 or newer, x86-64 | `passmanager-desktop_<version>-1_amd64.deb` |

### On the phone

1. Open the [latest release](../../releases/latest) in the phone's browser and download the `.apk`.
2. Open the downloaded file. Android asks whether this browser may install apps; allow it. It may also warn
   you, because the app does not come from Google Play.
3. Tap **Install**, then open PassManager.
4. Choose a passphrase of at least 15 characters. A few unrelated words are easy to remember and hard
   to guess.

> [!IMPORTANT]
> There is no reset. If you forget the passphrase, nobody can open the vault. Once you have a few
> entries, make a backup: **Settings → Export a backup**.

### On the computer

```bash
sudo dnf install ./passmanager-desktop-*.rpm         # Fedora
sudo apt install ./passmanager-desktop_*_amd64.deb  # Debian, Ubuntu
```

Then open **PassManager** from the applications menu. There is no Windows or macOS version yet.

### Updating

Install the new file over the old version. Your vault stays as it is.

## Guides

- [Using the phone app](docs/phone.md): entries, autofill in Chrome, backups
- [Using your computer](docs/computer.md): pairing, copying a password, what to do when it does not connect
- [Security](docs/security.md): how your passwords are protected, what the app cannot protect you from, and
  how to check a download
- [Privacy](docs/privacy.md): what the apps handle and where it stays

## Questions and problems

Open an [issue](../../issues). Never put a password or a backup file in one. If you have found a security
problem, please [report it privately](../../security/advisories/new) instead.

## Build it yourself

You need Java 17 or newer to start Gradle; it downloads JDK 17 for the build if you have another version.
You also need the Android SDK, for the desktop app too, because Gradle configures every module at once. Set
`ANDROID_HOME`, or write `sdk.dir=…` in `local.properties`. `packageRpm` needs `rpmbuild`; `packageDeb` needs
`dpkg-deb` and `fakeroot`.

```bash
./gradlew :apps:android:assembleDebug    # a test app that installs beside the real one
./gradlew :apps:android:assembleRelease  # the real one, unsigned: sign it with your own key
./gradlew :apps:desktop:run              # start the desktop app
./gradlew :apps:desktop:packageRpm       # or packageDeb
```

| Folder | What is in it |
|---|---|
| `core/` | The vault, the cryptography, the link and the design, in Kotlin shared by every app |
| `apps/android`, `apps/desktop` | The two apps, in Compose |
| `ios/` | An iOS app in SwiftUI, not released |
| `fixtures/` | Vault files and messages the tests check every version against |

An app you signed yourself cannot update one from Releases, because Android accepts updates only from the
same key. Export a backup first and restore it afterwards.

## Licence

The code and the apps are under the [MIT licence](LICENSE). The fonts, icons, logos and libraries in them come
from others and are listed in [NOTICE](NOTICE).
