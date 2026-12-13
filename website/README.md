# NEXCODE Studio website

This directory contains the static website published through GitHub Pages.

- Entry point: `index.html`
- Privacy policy: `privacy/index.html`
- Styles: `assets/css/site.css`
- Browser modules: `assets/js/`
- Deployment workflow: `.github/workflows/deploy-pages.yml`

The deployment workflow copies the official icon and promotional image from the repository's existing `docs/assets/` folder into the site artifact at build time. It does not alter the Android app build or APK.

GitHub Pages project URL: https://noxzy777.github.io/NEXCODE-Studio/
