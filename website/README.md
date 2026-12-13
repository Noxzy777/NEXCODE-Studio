# NEXCODE Studio website

This directory contains the source files for the public static website.

- Entry point: `index.html`
- Privacy policy: `privacy/index.html`
- Styles: `assets/css/site.css`
- Browser modules: `assets/js/`
- Publishing workflow: `.github/workflows/deploy-pages.yml`
- Publishing branch: `gh-pages` (site files are placed at its root)

The workflow copies the official icon and promotional image from `docs/assets/` and synchronizes this directory to the `gh-pages` branch. Configure GitHub Pages to **Deploy from a branch**, selecting `gh-pages` and `/(root)`.

The Android application code, APK, releases, and the development branch remain separate from this static website.
