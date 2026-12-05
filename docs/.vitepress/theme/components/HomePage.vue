<script setup lang="ts">
import { withBase } from 'vitepress'

const servers = [
  { name: 'Home NAS', addr: 'nas.local', used: 39, on: true },
  { name: 'Media', addr: '192.168.1.40', used: 47, on: true },
  { name: 'Office', addr: 'office-nas.tail3f2a.ts.net', used: 20, on: true },
  { name: 'Backup', addr: 'Not reachable', used: 0, on: false },
]

const kinds = [
  { kind: 'img', name: 'Photos', text: 'Swipe through the folder, save to your library' },
  { kind: 'vid', name: 'Video', text: 'Subtitles, audio tracks, picture in picture' },
  { kind: 'aud', name: 'Music', text: 'A folder plays as a queue, with lyrics' },
  { kind: 'doc', name: 'Documents', text: 'Open in any app or save to Files' },
]

const outputs = [
  { name: 'This phone', how: '' },
  { name: 'Kitchen', how: 'Sonos', on: true },
  { name: 'Office TV', how: 'Chromecast' },
  { name: 'Bedroom', how: 'DLNA' },
]

const tiles = [
  { name: 'Any address', text: 'Local name, IP or Tailscale name', link: '/start/away' },
  { name: 'Save and share', text: 'Photos, Files, Downloads, any app', link: '/start/install' },
  { name: 'Copy between servers', text: 'Straight from one share to another', link: '/start/install' },
  { name: 'Offline files', text: 'Keep what you need on the phone', link: '/start/install' },
  { name: 'Light and dark', text: 'Eight accents, or your wallpaper on Android', link: '/start/install' },
  { name: 'Passwords stay put', text: 'Keychain and Android Keystore, never synced', link: '/start/install' },
  { name: 'No tracking', text: 'No accounts, no analytics', link: '/start/install' },
  { name: 'Open source', text: 'Free, MIT', link: 'https://github.com/chr0nzz/mountpoint' },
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
        <div class="phone" aria-hidden="true">
          <div class="phone-title">Browse</div>
          <div class="phone-sec">Servers</div>
          <div class="phone-card">
            <div v-for="s in servers" :key="s.name" class="srv">
              <span class="srv-ic" />
              <span class="srv-t">
                <b><i :class="{ off: !s.on }" />{{ s.name }}</b>
                <small>{{ s.addr }}</small>
                <span v-if="s.on" class="bar"><span :style="{ width: s.used + '%' }" /></span>
              </span>
            </div>
          </div>
          <div class="phone-sec">Favorites</div>
          <div class="favs">
            <span v-for="f in ['Photos', 'Movies', 'Music', 'Paperwork']" :key="f" class="fav">{{ f }}</span>
          </div>
          <div class="tabbar"><span class="on" /><span /><span /><span /></div>
        </div>
      </div>
    </section>

    <section class="band flip">
      <div class="split rev">
        <div class="kinds" aria-hidden="true">
          <div v-for="k in kinds" :key="k.kind" class="kind" :class="'k-' + k.kind">
            <span class="kind-sw" />
            <b>{{ k.name }}</b>
            <span>{{ k.text }}</span>
          </div>
        </div>
        <div class="hero">
          <div class="kicker">Players</div>
          <h2>Open anything.<br><span>Straight from the share.</span></h2>
          <p class="lede">Photos, video and music stream from the server. Nothing has to be copied first.</p>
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
