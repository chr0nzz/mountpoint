<script setup lang="ts">
import { withBase } from 'vitepress'

const outputs = [
  { name: 'This phone', how: '' },
  { name: 'Kitchen', how: 'Sonos', on: true },
  { name: 'Office TV', how: 'Chromecast' },
  { name: 'Bedroom', how: 'DLNA' },
]

const tiles = [
  { name: 'Any address', text: 'Local name, IP or Tailscale name', link: '/start/away' },
  { name: 'Save and share', text: 'Photos, Files, Downloads, any app', link: '/save/' },
  { name: 'Copy between servers', text: 'Straight from one share to another', link: '/save/' },
  { name: 'Offline files', text: 'Keep what you need on the device', link: '/browse/offline' },
  { name: 'Playlists and favourites', text: 'Kept on the device, or M3U on the server', link: '/browse/music' },
  { name: 'Audiobooks', text: 'Chapters, speed and your place in every book', link: '/browse/audiobooks' },
  { name: 'Tablets and foldables', text: 'Sidebar, inspector, tabletop', link: '/devices/' },
  { name: 'No tracking', text: 'No accounts, no analytics. Free and open source', link: '/reference/privacy' },
]

function to(link: string) {
  return link.startsWith('/') ? withBase(link) : link
}
</script>

<template>
  <div class="site-home">
    <section class="band first">
      <div class="split">
        <div class="hero">
          <div class="kicker">iPhone, iPad and Android</div>
          <h1>Your file servers.<br><span>In your pocket.</span></h1>
          <p class="lede">Mountpoint opens the SMB shares on your NAS, PC or Mac. Browse, play, save and share, at home or over your VPN.</p>
          <div class="btns">
            <a class="btn main" :href="withBase('/start/install')">Get the app</a>
            <a class="btn" :href="withBase('/start/add-server')">Add a server</a>
          </div>
        </div>
        <div class="phone"><img :src="withBase('/shots/android-browse.webp')" alt="Mountpoint on Android: servers, favourites and Continue listening"></div>
      </div>
    </section>

    <section class="band flip">
      <div class="split rev">
        <div class="pair">
          <div class="phone"><img :src="withBase('/shots/iphone-photo.webp')" alt="The photo viewer on iPhone"></div>
          <div class="phone"><img :src="withBase('/shots/android-lyrics.webp')" alt="The music player with lyrics on Android"></div>
        </div>
        <div class="hero">
          <div class="kicker">Players</div>
          <h2>Open anything.<br><span>Straight from the share.</span></h2>
          <p class="lede">Photos, video, music and audiobooks stream from the server. Lyrics, playlists and subtitles come along. Nothing has to be copied first.</p>
        </div>
      </div>
    </section>

    <section class="band">
      <div class="split">
        <div class="hero">
          <div class="kicker">Play On</div>
          <h2>Send the sound<br><span>to any speaker.</span></h2>
          <p class="lede">AirPlay, Bluetooth, Chromecast, Sonos and DLNA. Switch from the app or from a widget.</p>
        </div>
        <div class="outs" aria-hidden="true">
          <div v-for="o in outputs" :key="o.name" class="out" :class="{ on: o.on }">
            <span class="out-ic" />
            <b>{{ o.name }}</b>
            <small v-if="o.how">{{ o.how }}</small>
            <span v-if="o.on" class="out-vol"><span /></span>
          </div>
        </div>
      </div>
    </section>

    <section class="band flip">
      <div class="split rev">
        <div class="wall">
          <img :src="withBase('/shots/widget-large.webp')" alt="The large widget">
          <div class="wall-col">
            <img :src="withBase('/shots/widget-wide.webp')" alt="The wide widget">
            <img class="small" :src="withBase('/shots/widget-small.webp')" alt="The small widget">
          </div>
        </div>
        <div class="hero">
          <div class="kicker">Widgets</div>
          <h2>Play, skip, love.<br><span>From the Home Screen.</span></h2>
          <p class="lede">The widgets remember your last song, so music starts again without opening the app.</p>
          <div class="btns"><a class="btn" :href="withBase('/widgets/')">See the widgets</a></div>
        </div>
      </div>
    </section>

    <section class="band tiles-band">
      <div class="tiles">
        <a v-for="t in tiles" :key="t.name" class="tile" :href="to(t.link)">
          <b>{{ t.name }}</b>
          <span>{{ t.text }}</span>
        </a>
      </div>
    </section>
  </div>
</template>
