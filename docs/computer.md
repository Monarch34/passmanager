# Using your computer

The vault stays on the phone. The computer sees the **names** of your entries and asks the phone for what
you need. Nothing it receives is written to its disk.

## Pairing

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/desktop-pair-dark.png">
    <img src="images/desktop-pair-light.png" width="680" alt="The computer shows a QR code and three steps">
  </picture>
</p>

The phone and the computer have to be on the same network.

1. Open PassManager on the computer. It shows a QR code.
2. On the phone, unlock the vault and tap the laptop icon at the top. The first time, allow the camera and,
   if Android asks, nearby devices.
3. Point the camera at the code. The phone shows six digits; type them on the computer.
4. Both screens now show the same check number. If they match, tap **They match** on the phone. If they do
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

You pair again for each session. A session ends when the phone locks, when you leave the app on the phone,
when the computer has been idle for a while, and after eight hours at most.

## Getting a password

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="images/desktop-dark.png">
    <img src="images/desktop-light.png" width="680" alt="The entries on the left, one entry the phone has sent on the right">
  </picture>
</p>

- **One password:** press the copy button next to the entry and tap **Send** on the phone. It is on the
  computer's clipboard for 30 seconds.
- **A whole entry:** choose it and press **Show all fields**. The phone says which fields will go. They are
  erased from the computer when you leave the page.

If you do not want to tap for every password, turn on **Send without asking** on the phone. It lasts for
that session only, and whole entries still ask. A session sends at most 20 times, ten seconds apart.

If the phone asks for something you did not request, tap **Deny**.

## Settings

You can choose how soon the computer locks when idle, when it clears a copied password, and light or dark.

**Keep a separate safe on this computer** makes a second vault that lives on the computer, with its own
passphrase. It is not synced with the phone.

## If it does not connect

- Check that both are on the same network. Guest networks often keep devices apart.
- If a VPN on the phone is in the way, the app says so and tells you what to change.
- A firewall on the computer may block the connection. PassManager listens on a random port above 1024,
  only while it is pairing or connected.
- The QR code changes every five minutes. If it has expired, scan the new one.
