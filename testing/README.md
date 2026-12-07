# Test server

A Samba server with known shares and files, used by the SMB tests on both apps.

```sh
docker build -t mountpoint-samba testing/samba
docker run --rm -d --name mountpoint-samba -p 127.0.0.1:4450:445 mountpoint-samba
```

| Share | Login | Contents |
|---|---|---|
| `Photos` | `tester` / `mountpoint-test` | `Banff/` with 3 JPEGs from `fixtures/` and a MOV, a hidden file |
| `Media` | `tester` / `mountpoint-test` | `Music/Album/` with 3 tagged FLACs, `cover.jpg` and an LRC, `Movies/` with `Arrival.mkv`, `Clip.mp4` and `Clip.en.srt` |
| `Public` | Guest | `readme.txt` |

Android runs the tests with `MOUNTPOINT_SMB_TEST=127.0.0.1:4450`. Without it the SMB tests are skipped. The password is a fixed test value for this container only.

# Demo library

`demo/make.sh` builds an invented library for screenshots: three albums with covers, tags and lyrics, two photo folders, two videos with subtitles, an audiobook with chapters and some documents. Nothing in it is real or copyrighted.

```sh
sh testing/demo/make.sh /tmp/mpdemo
docker run -d --name mountpoint-demo -p 127.0.0.1:4460:445 mountpoint-samba
docker exec mountpoint-demo sh -c 'rm -rf /srv/photos/* /srv/media/*'
docker cp /tmp/mpdemo/photos/. mountpoint-demo:/srv/photos/
docker cp /tmp/mpdemo/media/. mountpoint-demo:/srv/media/
docker exec mountpoint-demo chown -R tester /srv/photos /srv/media
```

iOS screenshots come from `ScreenshotUITests` with `MOUNTPOINT_SMB_TEST` pointing at the demo server and `UI_SHOTS` set to an output folder.
