# Contributing

Thanks for wanting to help with Mountpoint.

## Before you start

For anything bigger than a small bug fix, open an issue first so we can agree on the change.

Found a security problem? Do not open a public issue. See [SECURITY.md](SECURITY.md).

## Layout

| Folder | What | Built on |
|---|---|---|
| `ios` | Swift and SwiftUI, iOS 26 or newer | A Mac with Xcode 27.2 and [XcodeGen](https://github.com/yonaskolb/XcodeGen) |
| `android` | Kotlin and Compose, Android 13 or newer | JDK 17 and Android SDK platform 37.2 |
| `docs` | The site at [mountpoint.xyzlab.dev](https://mountpoint.xyzlab.dev), VitePress | Node 24 |

## Android

```sh
cd android
MOUNTPOINT_SMB_TEST=127.0.0.1:4450 ./gradlew testDebugUnitTest lintDebug assembleDebug
```

Without `MOUNTPOINT_SMB_TEST` the SMB tests are skipped. See [`testing`](testing) for the test server.

## iOS

```sh
cd ios
sh scripts/vendor.sh
xcodegen
xcodebuild test -project Mountpoint.xcodeproj -scheme Mountpoint -destination 'platform=iOS Simulator,name=iPhone 17'
```

The SMB, transfer and UI tests need the test server from [`testing`](testing). Point them at it with:

```sh
TEST_RUNNER_MOUNTPOINT_SMB_TEST=<host>:<port> xcodebuild test ...
```

Open `Mountpoint.xcodeproj` in Xcode to run it. The project file is generated, so change `project.yml` and never commit the `.xcodeproj`.

## Docs

```sh
cd docs
npm ci
npm run dev
```

## Making changes

- One change per pull request, one subject line per commit: `feat:`, `fix:`, `docs:`, `refactor:`, `test:`, `chore:`, `ci:`.
- Match the existing style. No code comments.
- No em dashes or en dashes anywhere. Use a hyphen or a colon.
- Use the latest stable release of a dependency and pin it. Open an issue before adding a new one.
- A feature lands on both apps, unless the platform cannot do it.
- If you change what a person sees or sets, update `docs` in the same pull request.
- Fixing a bug? Add the test that fails without your fix.

## Secrets

- Server passwords go in the Keychain on iOS and through `SecretStore` on Android. Never in the database, preferences, logs or URLs.
- Never log file names, paths, addresses or user names at a level that ships.
- The media server binds to loopback for the built-in players and needs a random token on every request.
- Never commit signing keys, `keystore.properties` or provisioning profiles.

## Pull requests

- Target the `dev` branch. `main` is for releases.
- Say what changed and why, and link the issue.
- Run the tests for every app you touched.

## Code of conduct

See [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
