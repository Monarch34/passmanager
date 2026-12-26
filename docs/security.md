# Security

> [!NOTE]
> PassManager is a personal project, and nobody outside it has audited its security.

## How it protects you

| | |
|---|---|
| **The vault** | Encrypted with AES-256-GCM. The key comes from your passphrase through Argon2id (64 MiB of memory, three passes), which makes every guess expensive |
| **Unlocking** | Your passphrase, or your fingerprint or face through a key in the phone's secure hardware |
| **Locking** | Leaving the app or turning the screen off locks the vault and erases its key from memory. It stays open only while you choose a file for the app |
| **The clipboard** | A copied password is marked as sensitive and cleared after 30 seconds |
| **The phone's screen** | Screenshots and screen recording are blocked, and so are taps made through another app's overlay |
| **The computer** | An encrypted connection (Noise, X25519) set up from the QR code. The computer stores nothing it receives |
| **Autofill** | Works only in the real Chrome and on secure pages, offers only the logins of that exact site, warns before it fills one you searched for from another site, and unlocks the vault anew each time |
| **The internet** | Never used. No account, no telemetry, no icons fetched from websites |

## What it cannot do

- Protect you from a phone or computer that is already compromised while you use it. Malware on the computer
  can read the names, usernames and web addresses of your entries and whatever the phone sends. For the rest it
  has to ask the phone, and you can refuse. With **Send without asking** on, it can take up to 20 passwords in
  that session.
- Take back a password once it is in a web page or in another app.
- Open a vault without its passphrase.

## Permissions on the phone

Android asks you only about the camera and, on Android 17 and newer, nearby devices, both when you first pair a
computer.

| Permission | Why |
|---|---|
| Camera | To scan the computer's QR code |
| Network, nearby devices | To reach the paired computer. No other connection is made |
| Biometrics | To unlock with a fingerprint or face |
| Hide overlays | To keep other apps from drawing over PassManager |

## Checking a download

`SHA256SUMS` is next to the files in each release:

```bash
sha256sum -c SHA256SUMS --ignore-missing
```

Every APK is signed with the same key. `apksigner verify --print-certs PassManager-<version>.apk` has to show
this SHA-256 for the certificate:

```
b0f92e1d2bc5e5a58873ad59b4f7714a49f68f07f6215e2d33a197009b2ae8c8
```

Android also checks it for you: an update signed with another key does not install.

## Reporting a problem

Please [report a security problem privately](../../../security/advisories/new), not in a public issue.
