<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useData, withBase } from 'vitepress'
import { ACCENTS, DEFAULT_ACCENT, applyAccent, iconUrl, isAccent, type AccentName } from '../accents'

const { isDark } = useData()

function flip() {
  isDark.value = !isDark.value
}
const names = Object.keys(ACCENTS) as AccentName[]
const accent = ref<AccentName>(DEFAULT_ACCENT)

function pick(name: AccentName) {
  accent.value = name
  applyAccent(name)
  try { localStorage.setItem('mountpoint-accent', name) } catch {}
}

onMounted(() => {
  let saved: string | null = null
  try { saved = localStorage.getItem('mountpoint-accent') } catch {}
  pick(isAccent(saved) ? saved : DEFAULT_ACCENT)
})
</script>

<template>
  <footer class="dock">
    <a class="dock-brand" :href="withBase('/')"><img class="dock-logo" :src="iconUrl(accent)" alt="" /><span class="dock-name">Mountpoint</span></a>
    <div class="dock-accents" role="group" aria-label="Accent colour">
      <button
        v-for="n in names"
        :key="n"
        type="button"
        :aria-label="n"
        :aria-pressed="accent === n"
        :style="{ '--sw': isDark ? ACCENTS[n].dark : ACCENTS[n].light }"
        @click="pick(n)"
      />
    </div>
    <button type="button" class="dock-mode" aria-label="Light or dark" title="Light or dark" @click="flip">
      <svg class="sun" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="4.5" /><path d="M12 2v2.5M12 19.5V22M2 12h2.5M19.5 12H22M4.9 4.9l1.8 1.8M17.3 17.3l1.8 1.8M4.9 19.1l1.8-1.8M17.3 6.7l1.8-1.8" /></svg>
      <svg class="moon" viewBox="0 0 24 24" aria-hidden="true"><path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z" /></svg>
    </button>
    <nav>
      <a :href="withBase('/start/add-server')">Docs</a>
      <a :href="withBase('/start/screenshots')">Screenshots</a>
      <a href="https://github.com/chr0nzz/mountpoint">GitHub</a>
    </nav>
  </footer>
</template>
