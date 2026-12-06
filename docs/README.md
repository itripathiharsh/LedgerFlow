# PennyMere landing page

Static page: no build step and no libraries. Serve this folder from any static host.

```powershell
python -m http.server 5178 --directory docs
```

**GitHub Pages**: repository Settings → Pages → Deploy from a branch → `main`, folder `/docs`.

| File | What it holds |
| --- | --- |
| `index.html` | Text and sections |
| `css/site.css` | Design: light sky theme in the app teal and mint |
| `js/site.js` | Scroll motion (tilting hero phone, sliding screen row, step-by-step phone), reveals, download links |
| `assets/screens/` | App screenshots with made-up data |
| `assets/fonts/` | Fraunces, Instrument Sans and JetBrains Mono (SIL Open Font License, texts beside them) |

When releasing a new app version the download buttons and size update from
`update-manifest.json` on `main`. The built-in values in `index.html` are the fallback, and
`assets/qr-download.svg` points to the latest release page, so it stays valid.

Motion is skipped when the visitor asks for reduced motion.
