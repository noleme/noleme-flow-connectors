import { createApp } from 'vue'
import '@xyflow/vue/style.css'
// The order is the cascade's: the theme and the bare elements first, the pages last, so that they may override the rest
import '@/layout/styles/theme.css'
import '@/layout/styles/themes.css'
import '@/layout/styles/base.css'
import '@/layout/styles/app-shell.css'
import '@/layout/styles/components.css'
import '@/layout/styles/settings.css'
import '@/layout/styles/chat.css'
import '@/layout/styles/pages/blueprints.css'
import '@/layout/styles/pages/flows.css'
import '@/layout/styles/pages/access.css'
import '@/layout/styles/pages/flow.css'
import '@/layout/styles/pages/modules.css'
import App from '@/App.vue'
import { followPreferences } from '@/layout/preferences'
import { router } from '@/router'
import { loadMe } from '@/services/tools/me'

/* The pages tell when the server doesn't answer */
loadMe().then(followPreferences).catch(() => {}).finally(() => createApp(App).use(router).mount('#app'))
