<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useData, withBase } from 'vitepress'
import { currentAccent } from '../accents'

const props = defineProps<{ name: string; alt: string; fixed?: boolean }>()
const { isDark } = useData()
const ready = ref(false)

onMounted(() => {
  ready.value = true
})

const src = computed(() => {
  if (props.fixed) return withBase(`/shots/${props.name}.webp`)
  const theme = ready.value && !isDark.value ? 'light' : 'dark'
  const accent = ready.value ? currentAccent.value : 'mint'
  return withBase(`/shots/${theme}/${accent}/${props.name}.webp`)
})
</script>

<template>
  <img :src="src" :alt="alt" loading="lazy" decoding="async" />
</template>
