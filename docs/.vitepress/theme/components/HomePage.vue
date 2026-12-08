<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { withBase } from 'vitepress'
import Shot from './Shot.vue'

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
  { name: 'No tracking', text: 'No accounts, no analytics. Free and open source', link: '/privacy' },
]

const lines = [
  'Stream your music.',
  'Listen to audiobooks.',
  'Watch your movies.',
  'Flip through your photos.',
  'Sing along with lyrics.',
  'Open every file.',
]
const line = ref(0)
let timer: ReturnType<typeof setInterval> | undefined

onMounted(() => {
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return
  timer = setInterval(() => { line.value = (line.value + 1) % lines.length }, 2600)
})

onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})

function to(link: string) {
  return link.startsWith('/') ? withBase(link) : link
}
</script>

<template>
  <div class="site-home">
    <section class="band first">
      <div class="split">
        <div class="hero">
          <div class="kicker">For iPhone, iPad and Android</div>
          <h1>
            <span class="cycle" aria-live="polite">
              <span v-for="(l, i) in lines" :key="l" class="cycle-line" :class="{ on: i === line }" :aria-hidden="i !== line">{{ l }}</span>
            </span>
            <span class="sub">Straight from your home server.</span>
          </h1>
          <p class="lede">Mountpoint turns the NAS, PC or Mac you already have into your own streaming app. Music with lyrics, audiobooks that remember your place, movies with subtitles, and every file in between. At home, or anywhere over your VPN.</p>
          <div class="perks"><span>No subscription</span><span>No cloud upload</span><span>Free and open source</span></div>
          <div class="btns">
            <a class="btn main" :href="withBase('/start/add-server')">Get started</a>
            <a class="btn" :href="withBase('/start/screenshots')">Screenshots</a>
          </div>
        </div>
        <div class="phone"><Shot name="android-browse" alt="Mountpoint on Android: servers, favourites and Continue listening" /></div>
      </div>
    </section>

    <section class="band flip">
      <div class="split rev">
        <div class="pair">
          <div class="phone"><Shot name="android-lyrics" alt="The music player with lyrics on Android" /></div>
          <div class="phone"><Shot name="android-book" alt="An audiobook with chapters on Android" /></div>
        </div>
        <div class="hero">
          <div class="kicker">Listen</div>
          <h2>Your whole library.<br><span>None of the subscription.</span></h2>
          <p class="lede">Tap a song and the folder becomes your queue. Lyrics scroll along, playlists and favourites are a tap away, and audiobooks pick up right where you stopped, chapters and speed included.</p>
          <div class="btns"><a class="btn" :href="withBase('/browse/music')">Music</a><a class="btn" :href="withBase('/browse/audiobooks')">Audiobooks</a></div>
        </div>
      </div>
    </section>

    <section class="band">
      <div class="split">
        <div class="hero">
          <div class="kicker">Watch and browse</div>
          <h2>Every photo. Every movie.<br><span>Every file.</span></h2>
          <p class="lede">Swipe through the holiday folder, start a movie with subtitles, or grab the lease PDF. Save, share, upload and copy between servers without a computer in sight.</p>
          <div class="btns"><a class="btn" :href="withBase('/browse/photos-video')">Photos and video</a><a class="btn" :href="withBase('/browse/files')">Files</a></div>
        </div>
        <div class="pair">
          <div class="phone"><Shot name="iphone-photo" alt="The photo viewer on iPhone" /></div>
          <div class="phone"><Shot name="android-photos" alt="A folder of photos on Android" /></div>
        </div>
      </div>
    </section>

    <section class="band flip">
      <div class="split rev">
        <div class="outs" aria-hidden="true">
          <div v-for="o in outputs" :key="o.name" class="out" :class="{ on: o.on }">
            <span class="out-ic" />
            <b>{{ o.name }}</b>
            <small v-if="o.how">{{ o.how }}</small>
            <span v-if="o.on" class="out-vol"><span /></span>
          </div>
        </div>
        <div class="hero">
          <div class="kicker">Play On</div>
          <h2>Turn it up<br><span>on the big speakers.</span></h2>
          <p class="lede">Move the music from your pocket to the kitchen Sonos, the living room TV or your AirPlay speaker without missing a beat. Chromecast, Sonos, AirPlay, Bluetooth and DLNA.</p>
        </div>
      </div>
    </section>

    <section class="band">
      <div class="split">
        <div class="hero">
          <div class="kicker">Widgets</div>
          <h2>Play, skip, love.<br><span>From the Home Screen.</span></h2>
          <p class="lede">The widgets remember your last song, so music starts again without opening the app.</p>
          <div class="btns"><a class="btn" :href="withBase('/widgets/')">See the widgets</a></div>
        </div>
        <div class="wall">
          <Shot name="widget-large" alt="The large widget" fixed />
          <div class="wall-col">
            <Shot name="widget-wide" alt="The wide widget" fixed />
            <Shot class="small" name="widget-small" alt="The small widget" fixed />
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
