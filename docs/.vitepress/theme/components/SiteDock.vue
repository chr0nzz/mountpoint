<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useData, withBase } from 'vitepress'
import { ACCENTS, DEFAULT_ACCENT, applyAccent, iconUrl, isAccent, type AccentName } from '../accents'

const { isDark } = useData()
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
    <nav>
      <a href="https://github.com/chr0nzz/mountpoint">GitHub</a>
      <a :href="withBase('/start/install')">Install</a>
    </nav>
  </footer>
</template>
