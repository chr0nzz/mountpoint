set -e
adduser -D -H tester
printf 'mountpoint-test\nmountpoint-test\n' | smbpasswd -a -s tester
mkdir -p /srv/photos/Banff /srv/media/Music/Album /srv/media/Movies /srv/media/Books /srv/public
cp /fixtures/IMG_000*.jpg /srv/photos/Banff/
head -c 4096 /dev/urandom > /srv/photos/Banff/clip.mov
printf 'secret\n' > /srv/photos/.hidden
cp /fixtures/music/* /srv/media/Music/Album/
cp /fixtures/movies/* /srv/media/Movies/
cp /fixtures/books/* /srv/media/Books/
printf 'hello from public\n' > /srv/public/readme.txt
chown -R tester /srv/photos /srv/media
