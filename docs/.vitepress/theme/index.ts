import DefaultTheme from 'vitepress/theme'
import Layout from './Layout.vue'
import Shot from './components/Shot.vue'
import './style.css'
import './accents.css'

export default {
  extends: DefaultTheme,
  Layout,
  enhanceApp({ app }: { app: import('vue').App }) {
    app.component('Shot', Shot)
  },
}
