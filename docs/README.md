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

Downloads never leave the site: every button points to `download/PennyMere.apk`, the signed APK
served from this folder. When releasing a new app version, copy the signed APK over that file
and update the version and size text (`v2.2.0 · 7.3 MB`) in `index.html`.
`assets/qr-download.svg` is no longer used (it opened GitHub) and can be deleted.

Motion runs for everyone, including when the system asks for reduced motion (Windows "Animation effects" off). The phones are built in CSS 3D by `js/site.js`: layered metal edges, glass, buttons and a back with the camera and logo.
