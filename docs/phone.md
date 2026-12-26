# Using the phone app

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/phone-create-dark.png">
    <img src="images/phone-create-light.png" width="240" alt="Creating the vault: a passphrase, typed twice">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/phone-list-dark.png">
    <img src="images/phone-list-light.png" width="240" alt="The list of entries">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/phone-settings-dark.png">
    <img src="images/phone-settings-light.png" width="240" alt="Settings: security, autofill and backup">
  </picture>
</p>

## The first time

Choose a passphrase of at least 15 characters. It is the only key to the vault, and it is never stored
anywhere. Settings is in the menu (☰) at the top left.

If you like, turn on **Settings → Biometric unlock** to open the vault with your fingerprint or face. Face
unlock works only on phones where Android counts it as secure enough. The passphrase always keeps working.
Adding a fingerprint or face to the phone later turns biometric unlock off; unlock with the passphrase and
turn it on again.

The vault locks when you leave the app or the screen goes off. Only while you choose a file for the app does
it stay open. It also locks when you don't use it for 5 minutes. Change that time under **Settings → Lock when
not in use**.

## Entries

Tap **New entry** and choose a kind: login, card, note, identity or bank account. For a login, **Use a
strong password** fills in a random one. You can attach images and files of up to 5 MB each.

In the list, the copy button next to a login or bank account takes its password without opening the entry. A
copied password is cleared from the clipboard after 30 seconds.

## Autofill in Chrome

Autofill is off until you turn it on. Open **Settings** in PassManager and set both rows, in this order:

1. **Autofill with PassManager** opens Android's settings. Choose PassManager there.
2. **Use it in Chrome** opens Chrome's settings. Choose **Autofill using another service**, then restart
   Chrome if it asks.

PassManager now fills in place of Google. Passwords you saved with Google stay where they are. If your
passkeys stop working (Android 14 and newer), open the first row again and turn Google on there; both can
be on.

| When you | What happens |
|---|---|
| tap the username or password box | The row **Fill with PassManager** appears. Tap it, unlock the vault and choose the login |
| sign up somewhere new | Tap the same row and unlock. PassManager opens a new login with a strong password; add your username and tap **Save and fill**. If you see a list instead, tap **New login** |
| type a password yourself | Android asks whether to save it. If you agree, unlock the vault and save. PassManager asks before it replaces a saved password, because the old one can't be brought back |

Android can also ask to save a password that the site refused. Save it only if it worked.

Only logins whose **Address** is exactly that site are offered: one saved for `example.com` is not offered on
`login.example.com`, and one without an address is not offered anywhere. That is on purpose: a page that only
looks like your bank is offered nothing. You can still search for another login; PassManager then shows both
addresses and asks before it fills.

**If the row does not appear**

- Look at the two rows in Settings: both have to say **On**.
- The page has to start with `https://`.
- It works in Chrome only, not in other browsers or inside apps.
- Some sites build their form in an unusual way. Copy the password from the app, and open an issue with the
  site's address so it can be looked at.

## Backups

**Settings → Export a backup** writes one encrypted file with everything in it, attachments included. You
choose a passphrase for that file. Keep the file somewhere other than the phone.

To move to a new phone, install PassManager there, create a vault, and choose **Settings → Restore from a
backup**. You need the backup's passphrase. Before it does anything, it shows what will be added, changed or
deleted. Entries you changed later on this phone stay as they are.

Android's own backup and phone-to-phone copy leave the vault out, and uninstalling the app deletes it. Make a
backup first.

## If you forget the passphrase

Nobody can reset it. If biometric unlock is on, open the vault with it and export a backup under a new
passphrase. If you already have a backup, its own passphrase still opens it. Otherwise the entries are lost.

To start again on the same phone, make sure the backup is saved outside the app. Then tap **Forgot your
passphrase?** on the lock screen and delete the vault, create a new one and restore the backup into it.
