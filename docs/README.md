# LedgerFlow landing page

Static page: no build step and no libraries. Serve this folder from any static host.

```powershell
python -m http.server 5178 --directory docs
```

**GitHub Pages**: repository Settings → Pages → Deploy from a branch → `main`, folder `/docs`.

| File | What it holds |
| --- | --- |
| `index.html` | Text and sections |
| `css/styles.css` | Design |
| `js/scene.js` | WebGL phone and coins |
| `js/main.js` | Scroll story, notifications, forecast and split demos, screen gallery |
| `js/screens-inline.js` | Copies of six screens, used only when the page is opened from disk |
| `assets/screens/` | App screenshots with made-up data |
| `assets/fonts/` | Fraunces, Instrument Sans and JetBrains Mono (SIL Open Font License, texts beside them) |

When releasing a new app version the download buttons, size and SHA-256 update from
`update-manifest.json` on `main`. The built-in values in `index.html` are the fallback, and
`assets/qr-download.svg` points to the latest release page, so it stays valid.

If you replace a screen that appears on the 3D phone (`home`, `records`, `split`, `upi`, `dates`,
`forecast`), update its copy in `js/screens-inline.js` too.

The notification lines in `js/main.js` are copied from `NudgeCopy.kt`.
