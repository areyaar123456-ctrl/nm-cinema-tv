# NM Cinema TV (Amazon Fire Stick & Android TV)

10-foot D-pad streaming client (`local.tv.nmremote.cinematv`, `minSdk 24` for Fire OS 6/7/8 and Android TV 7.0+) built on [araj3539/NM-Remote](https://github.com/araj3539/NM-Remote) (MIT).

## Direct APK Download (Downloader App)
Use this URL in the Fire TV **Downloader** app (or shorten it at `aftv.news` for a 6-digit code):

```
https://github.com/areyaar123456-ctrl/nm-cinema-tv/releases/latest/download/NM-Cinema-TV-2.0.0.apk
```

## Features
- Left icon navigation rail (Search, Home, Movies, Series, Reset)
- Netflix / Prime Video / Disney+ live switcher
- Widescreen hero carousel, Continue Watching, and ranked shelves
- Multi-page episode loader (fixes 10-episode truncation on long seasons such as Attack on Titan S1)
- Audio/Dubs chips, season selector, and More Like This shelf
- Fire TV remote & voice-keyboard search with 4-column grid
- Media3 ExoPlayer with hardware D-pad & media keys (`±10s`, play/pause, menu, next/prev), Audio/Dubs & Subtitles picker, zoom/fit, speed, episode drawer, auto-resume, and 8s auto-next countdown

## Build
GitHub Actions (`Build & Release NM Cinema TV APK`) overlays these TV sources onto upstream `araj3539/NM-Remote` assets/wrapper, generates `tv_banner.png`, builds `assembleTvDebug`, and publishes `NM-Cinema-TV-2.0.0.apk` + `.sha256` to GitHub Releases.
