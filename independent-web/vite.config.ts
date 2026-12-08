import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// GitHub Pages uses its repository subpath; the packaged Android app loads local assets.
export default defineConfig({
  plugins: [react()],
  base: process.env.CAPACITOR_BUILD === 'true' ? './' : '/Sonicly-Android/',
});
