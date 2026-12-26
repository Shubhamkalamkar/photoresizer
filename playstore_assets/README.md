# Play Store Assets & App Sync

All visual assets share the exact brand palette from `core:designsystem` (`#0E6078` Ocean Teal, `#07394A` Deep Teal, `#159E63` Verified Emerald) and match the app's launcher icons identically.

## Asset Inventory
| File | Dimensions | Purpose |
|---|---|---|
| `icon_512.png` | `512 × 512` PNG | Google Play high-res icon (full-bleed; Play applies mask) |
| `feature_graphic_1024x500.png` | `1024 × 500` PNG (opaque) | Google Play Feature Graphic |
| `screenshots/screenshot_01_compress.png` | `1080 × 1920` PNG (9:16) | Phone screenshot 1 — Verified Target KB/MB Compression |
| `screenshots/screenshot_02_resize.png` | `1080 × 1920` PNG (9:16) | Phone screenshot 2 — Resize Pixels & Aspect Lock |
| `screenshots/screenshot_03_convert_edit.png` | `1080 × 1920` PNG (9:16) | Phone screenshot 3 — Crop, Rotate, Flip & Convert |
| `screenshots/screenshot_04_presets.png` | `1080 × 1920` PNG (9:16) | Phone screenshot 4 — Presets & Requirement Checker |
| `screenshots/screenshot_05_offline_home.png` | `1080 × 1920` PNG (9:16) | Phone screenshot 5 — Offline, Private & EN/HI/MR |
| `STORE_LISTING.md` | Markdown | Play Store copy (EN, HI, MR) & Console answers |

## Synced Inside Android App (`app/src/main/res/`)
- `drawable/ic_launcher_background.xml` — Ocean-teal gradient + soft radial ambient highlights
- `drawable/ic_launcher_foreground.xml` — Viewfinder brackets + layered photo card + emerald verified badge (strictly inside 33dp adaptive safe zone)
- `drawable/ic_launcher_monochrome.xml` — Android 13+ Material You themed icon silhouette
- `mipmap-anydpi-v26/ic_launcher.xml` & `ic_launcher_round.xml` — Wired to background, foreground, and monochrome layers
- `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png` & `ic_launcher_round.png` — Regenerated at 4× supersampling (replacing old default Android Studio `.webp` robot icons)
- `values/colors.xml` — Synced brand color tokens

> **Note:** The phone screenshots in `screenshots/` are high-fidelity showcase frames styled directly from the app's exact theme and MVP copy (no fabricated reviews or unverified claims). Once you install the app on a real Android phone or emulator, you can optionally swap raw in-app screen captures into the device frames before your public production rollout.
