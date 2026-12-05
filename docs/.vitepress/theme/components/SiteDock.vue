<script setup lang="ts">
import { withBase } from 'vitepress'
</script>

<template>
  <footer class="dock">
    <a class="dock-brand" :href="withBase('/')"><span class="dock-logo" />Mountpoint</a>
    <nav>
      <a href="https://github.com/chr0nzz/mountpoint">GitHub</a>
      <a :href="withBase('/start/install')">Install</a>
      <a href="https://github.com/chr0nzz/mountpoint/blob/main/LICENSE">MIT</a>
    </nav>
  </footer>
</template>
