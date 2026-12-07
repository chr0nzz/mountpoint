import { defineConfig } from 'vitepress'

export default defineConfig({
  title: 'Mountpoint',
  description: 'Your file servers on your iPhone, iPad and Android.',
  cleanUrls: true,
  lastUpdated: true,

  head: [
    ['link', { rel: 'icon', href: '/favicon.svg', type: 'image/svg+xml' }],
    ['link', { rel: 'preload', href: '/fonts/instrument-sans-latin-wght-normal.woff2', as: 'font', type: 'font/woff2', crossorigin: '' }],
    ['meta', { name: 'theme-color', content: '#0b0c0f' }],
    ['script', {}, "(()=>{try{var a=localStorage.getItem('mountpoint-accent');var l=[\"mint\", \"blue\", \"indigo\", \"violet\", \"coral\", \"amber\", \"lime\", \"graphite\"];var n=a&&l.indexOf(a)>=0?a:'mint';document.documentElement.dataset.accent=n}catch(e){document.documentElement.dataset.accent='mint'}})()"],
  ],

  themeConfig: {
    logo: '/icon.svg',
    siteTitle: 'Mountpoint',

    sidebar: [
      {
        text: 'Start',
        items: [
          { text: 'Install', link: '/start/install' },
          { text: 'Add a server', link: '/start/add-server' },
          { text: 'Away from home', link: '/start/away' },
          { text: 'Screenshots', link: '/start/screenshots' },
        ],
      },
      {
        text: 'Browse',
        items: [
          { text: 'Files and folders', link: '/browse/files' },
          { text: 'Photos and video', link: '/browse/photos-video' },
          { text: 'Music', link: '/browse/music' },
          { text: 'Audiobooks', link: '/browse/audiobooks' },
          { text: 'Offline files', link: '/browse/offline' },
        ],
      },
      { text: 'Save and share', items: [{ text: 'Save and share', link: '/save/' }] },
      { text: 'Play On', items: [{ text: 'Speakers and TVs', link: '/play-on/' }] },
      { text: 'Widgets', items: [{ text: 'Widgets', link: '/widgets/' }] },
      { text: 'Devices', items: [{ text: 'iPad, iPhone Duo, tablets, foldables', link: '/devices/' }] },
      { text: 'Settings', items: [{ text: 'Settings', link: '/settings/' }] },
      {
        text: 'Reference',
        items: [
          { text: 'Formats', link: '/reference/formats' },
          { text: 'Servers that work', link: '/reference/servers' },
          { text: 'Privacy', link: '/reference/privacy' },
          { text: 'Changelog', link: '/reference/changelog' },
        ],
      },
    ],

    socialLinks: [
      { icon: 'github', link: 'https://github.com/chr0nzz/mountpoint' },
    ],

    outline: { label: 'On this page' },

    notFound: { title: 'Nothing here', quote: 'The page may have moved.', linkText: 'Go home' },

    search: { provider: 'local' },

    editLink: {
      pattern: 'https://github.com/chr0nzz/mountpoint/edit/main/docs/:path',
      text: 'Edit this page on GitHub',
    },
  },
})
