set -e
adduser -D -H tester
printf 'mountpoint-test\nmountpoint-test\n' | smbpasswd -a -s tester
mkdir -p /srv/photos/Banff /srv/media/Music/Album /srv/media/Movies /srv/public
cp /fixtures/IMG_000*.jpg /srv/photos/Banff/
head -c 4096 /dev/urandom > /srv/photos/Banff/clip.mov
printf 'secret\n' > /srv/photos/.hidden
for n in 01 02 03; do head -c 1024 /dev/urandom > "/srv/media/Music/Album/$n Song.flac"; done
printf '[00:01.00]first line\n[00:05.50]second line\n' > "/srv/media/Music/Album/01 Song.lrc"
head -c 8192 /dev/urandom > /srv/media/Movies/Arrival.mkv
printf 'hello from public\n' > /srv/public/readme.txt
chown -R tester /srv/photos /srv/media
