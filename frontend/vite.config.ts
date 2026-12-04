import { defineConfig } from 'vite'

import { fileURLToPath, URL } from 'node:url';
import vue from '@vitejs/plugin-vue'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
    plugins: [
        vue(),
        tailwindcss()
    ],
    server: {
        host: '0.0.0.0',
        port: 5173,
        watch: {
            usePolling: true
        },
        hmr: {
            protocol: 'ws',
            host: 'localhost',
            clientPort: 80
        }
    },
    resolve: {
        alias: {
            '@': fileURLToPath(new URL('./src', import.meta.url)),
        }
    }
})
