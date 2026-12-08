---
title: Away from home
description: Mountpoint uses whatever network your phone is on. If a VPN like Tailscale, Headscale or WireGuard is connected, your servers work as if you were home.
---

| Situation | What happens |
|---|---|
| At home | The main address is used |
| Away, VPN on | The main address if it resolves, otherwise the alternate address |
| Away, no VPN | The server shows Not reachable |

For Tailscale, set the address to the MagicDNS name, for example `nas.tail3f2a.ts.net`, or put the `100.x.y.z` address in **Alternate address**.
