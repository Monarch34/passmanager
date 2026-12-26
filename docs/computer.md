# Using your computer

The vault stays on the phone. The computer sees the **names, usernames and web addresses** of your entries and
asks the phone for what you need. Nothing it receives is written to its disk.

## Pairing

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/desktop-pair-dark.png">
    <img src="images/desktop-pair-light.png" width="680" alt="The computer shows a QR code and three steps">
  </picture>
</p>

The phone and the computer have to be on the same network, the phone over Wi-Fi.

1. Open PassManager on the computer. It shows a QR code.
2. On the phone, unlock the vault and tap the laptop icon at the top. The first time, tap **Continue** and
   allow the camera and, on Android 17 and newer, nearby devices.
3. Point the camera at the code. The phone shows six digits; type them on the computer within a minute and
   press **Continue**. After three wrong tries you start again.
4. Both screens now show a check number. If the two are the same, tap **They match** on the phone. If they are
   not, tap **They don't match**: someone may be in between.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/phone-check-dark.png">
    <img src="images/phone-check-light.png" width="240" alt="The check number on the phone, with They match and They don't match">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/phone-send-dark.png">
    <img src="images/phone-send-light.png" width="240" alt="The phone asks before it sends a password">
  </picture>
</p>

You pair again for each session. The phone's screen stays on while the computer is connected. A session ends:

- when you tap **Disconnect** on the phone, the phone locks, or you leave the app there;
- when you lock or close PassManager on the computer;
- when you have not used PassManager on the computer for five minutes. Work in other windows does not count;
  you can change the time in the computer's **Settings**;
- when the connection is lost for more than a minute;
- after eight hours at most.

## Getting a password

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/desktop-dark.png">
    <img src="images/desktop-light.png" width="680" alt="The entries on the left, one entry the phone has sent on the right">
  </picture>
</p>

- **One password:** press the copy button next to the entry and tap **Send** on the phone. It is on the
  computer's clipboard for 30 seconds.
- **A whole entry:** choose it and press **Show all fields**. The phone says which fields will go; tap **Send
  all**. They are erased from the computer when you leave the page. Attached files stay on the phone.

The phone waits 30 seconds for your answer, then refuses. If it asks for something you did not request, tap
**Deny**.

If you do not want to tap for every password, tap the laptop icon on the phone and turn on **Send without
asking**. It lasts for that session only, and whole entries still ask. Until you turn it off, any program that
has taken over the computer could take passwords too.

A session sends at most 20 times, passwords and whole entries together, at least ten seconds apart. After
that, pair again.

## Settings

You can choose how soon PassManager locks when idle, whether it locks when you minimise it, when it clears a
copied password, and light or dark. A copied password is marked so that a clipboard history does not keep
it. Windows and KDE respect the mark; another history may not, and PassManager cannot clear it there.

**Keep a separate safe on this computer** makes a second vault that lives on the computer, with its own
passphrase. It is not synced with the phone. If you forget that passphrase, nobody can open it, so make a
backup of it too.

Uninstalling PassManager does not delete this safe. After installing again, turn the setting on again and your
safe is there. To delete it, lock it, press **Forgot your passphrase?** and type the word it asks for; do that
before you uninstall.

## If it does not connect

- Check that both are on the same network, and that the phone is not on mobile data. Guest networks often keep
  devices apart.
- If a VPN on the phone is in the way, the app says so and tells you what to change.
- A firewall on the computer may block the connection. PassManager listens on a random port above 1024,
  only while it is pairing or connected.
- The QR code changes every five minutes. If it has expired, scan the new one.
