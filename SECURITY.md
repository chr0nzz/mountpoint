# Security Policy

## Supported versions

Only the latest release of each app gets security fixes.

| App | Supported |
|---|---|
| iOS, latest `ios-v*` release | Yes |
| Android, latest `android-v*` release | Yes |
| Older releases | No |

## Reporting a vulnerability

**Do not open a public issue for a security problem.**

Open a private advisory from the [Security tab](https://github.com/chr0nzz/mountpoint/security/advisories/new) of this repository.

Include what you can:

- What the problem is and what an attacker could do with it
- Steps to reproduce or a proof of concept
- App, version, device and OS version
- A suggested fix, if you have one

You get a reply within 48 hours. Confirmed problems are fixed as fast as possible: usually within 7 days for critical issues and 30 days for the rest. You are credited in the release notes unless you would rather not be.

## Scope

In scope:

- How server passwords are stored and used
- SMB connections and authentication
- The local server that streams media to the players and to speakers
- Widgets, share extensions and the Android document provider
- Files leaking to other apps, backups or logs

Out of scope:

- Problems in dependencies that are not yet fixed upstream
- Attacks that need an unlocked device in the attacker's hands
- Weaknesses of SMB itself, such as servers that only allow SMB1
- The documentation site

## How the apps handle your data

| Data | iOS | Android |
|---|---|---|
| Server passwords | Keychain, this device only, never synced or backed up | Encrypted with a hardware-backed Android Keystore key, excluded from backups |
| Server list, favourites, recents | App database | App database, excluded from backups |
| Offline files | App container | App storage |
| Network | Only the servers and speakers you add | Same |
| Analytics, tracking | None | None |

The media server listens only while something plays. For the built-in players it listens on the loopback address only. For speakers it listens on the local network, and every address carries a random token that changes each session.
