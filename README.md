# Shuja TV

Android TV IPTV player (Xtream Codes) - Live TV, Movies, Series, global search, settings.

Build: push to GitHub, run the "Build APK" workflow, download the Shuja-TV-apk artifact.
Or open in Android Studio and run Build > Build APK(s).

## New in this version

- **Trailers**: every movie and series page has a "Trailer" button. The trailer link from your provider is used if it has one; otherwise the app looks it up (IMDb / YouTube, and short iTunes clips for movies). It plays inside the app; if YouTube refuses to play it there, the screen offers "Open in YouTube".
- **Voice search**: microphone button next to the search box. Press OK on it and say a title; the results appear as if typed. The first time, Android asks for the microphone permission.
- **Fast forward**: hold the right arrow (or press the remote's fast-forward key) = x2. Every further press of right = x3, x4, x6, x8. Left = one step slower. OK / Play = back to normal speed.
- **Thumbnails**: titles without a picture are looked up from more sources (with simpler title variants), failed look-ups are retried later, tiny "no picture" images are treated as missing, episodes and posters without any picture get a coloured placeholder, and detail pages look up a picture too.
