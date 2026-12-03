import { defineConfig } from 'vite'

import path from 'node:path';
import vue from '@vitejs/plugin-vue'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
    plugins: [
        vue(),
        tailwindcss()
    ],
    server: {
        host: '0.0.0.0',
        port: 5100,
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
            '@': path.resolve(__dirname, 'src'),
        }
    }
})
