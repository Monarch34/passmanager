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
anywhere. If you like, turn on **Settings → Biometric unlock** to open the vault with your fingerprint or
face. The passphrase always keeps working.

The vault locks when you leave the app or the screen goes off.

## Entries

Tap **New entry** and choose a kind: login, card, note, identity or bank account. For a login, **Use a
strong password** fills in a random one. You can attach images and files of up to 5 MB each.

In the list, the copy button takes the password without opening the entry. A copied password is cleared
from the clipboard after 30 seconds.

## Autofill in Chrome

Autofill is off until you turn it on. Open **Settings** in PassManager and set both rows:

1. **Autofill with PassManager** opens Android's settings. Choose PassManager there.
2. **Use it in Chrome** opens Chrome's settings. Choose autofill with another service, then restart Chrome
   if it asks.

PassManager now fills in place of Google. Passwords you saved with Google stay where they are. If your
passkeys stop working, open the first row again and turn Google on there; both can be on.

| When you | What happens |
|---|---|
| tap the username or password box | A row with PassManager appears. Tap it, unlock the vault and choose the login |
| sign up somewhere new | Tap the same row. PassManager makes a login with a strong password, saves it and fills the form |
| type a password yourself | Android asks whether to save it. If you agree, you unlock the vault and save |

Only logins saved for exactly that site are offered. That is on purpose: a page that only looks like your
bank is offered nothing. You can still search for another login; PassManager then shows both addresses and
asks before it fills.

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
backup**. It shows what will be added or changed before it does anything.

Uninstalling the app deletes the vault. Make a backup first.

## If you forget the passphrase

Nobody can reset it. If biometric unlock is on, open the vault with it and export a backup under a new
passphrase; you can restore that into a new vault. If you already have a backup, its own passphrase still
opens it. Otherwise the entries are lost.
