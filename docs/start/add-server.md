---
title: Add a server
description: Any SMB share your phone can reach works. Windows, macOS, Samba, Synology, QNAP, TrueNAS and Unraid all speak SMB.
---

| Field | What to enter |
|---|---|
| Name | Anything, for example Home NAS |
| Address | A local name like `nas.local`, an IP like `192.168.1.20`, or a Tailscale name |
| Username, password | The account on the server. Leave empty for guest access |
| Alternate address | Optional. Tried when the main address cannot be reached |
| Port | `445` unless your server uses another |

Servers on your network show up under **Found nearby**. Tap one to fill in the address.

Your password is kept in the iOS Keychain or the Android Keystore on this device only. It is never synced or backed up.
