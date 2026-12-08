---
title: Add a server
description: Any SMB share your phone can reach works. Windows, macOS, Samba, Synology, QNAP, TrueNAS and Unraid all speak SMB.
---

Tap **+** on Browse. Servers on your Wi-Fi show up under **On this network**. Tap one to fill in its address, or pick **Enter an address**.

| Field | What to enter |
|---|---|
| Name | Anything, for example Home NAS |
| Address | A local name like `nas.local`, an IP like `192.168.1.20`, or a Tailscale name |
| Sign in | **Account** with a username and password, or **Guest** |
| Share | Optional. **Browse shares** lists what this login can open. Leave it on All shares to pick later |
| Alternate address | Under Advanced. Tried when the main address can't be reached |
| Port | Under Advanced. `445` unless your server uses another |

**Test connection** checks it before you save.

To change a server later, touch and hold it on Browse and choose **Edit**. **Remove server** is at the bottom of that page. Removing it only forgets it on this device.

Passwords are kept in the iOS Keychain or the Android Keystore, on this device only. They are never synced or backed up.
