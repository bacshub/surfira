// @ts-check
import { defineConfig } from 'astro/config';

// GitHub Pages serves this repo at https://bacshub.github.io/surfira/.
// When you move to your own domain, set `site` to it and remove `base`.
export default defineConfig({
  site: 'https://bacshub.github.io',
  base: '/surfira',
});
