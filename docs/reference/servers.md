---
title: Servers that work
description: Anything that shares files over SMB 2 or 3.
---

| Server | Notes |
|---|---|
| Windows | Share a folder, sign in with your Windows account |
| macOS | System Settings, General, Sharing, File Sharing |
| Samba on Linux | Any recent version |
| Synology, QNAP, TrueNAS, Unraid, HexOS | Turn on SMB for the share |
| Routers with a USB drive | If they offer SMB 2 or newer |

| Not supported | Why |
|---|---|
| SMB 1 | Old and insecure. Turn on SMB 2 or 3 on the server |
| AFP, NFS, WebDAV, FTP | Mountpoint only speaks SMB |
