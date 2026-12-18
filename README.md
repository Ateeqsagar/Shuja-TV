# Shuja TV

Android TV IPTV player (Xtream Codes) - Live TV, Movies, Series, global search, settings.

Build: push to GitHub, run the "Build APK" workflow, download the Shuja-TV-apk artifact.
Or open in Android Studio and run Build > Build APK(s).

## New in this version

- **Trailers**: every movie and series page has a "Trailer" button, and a small trailer window pops up by itself when a movie or series stays selected for about 2.5 seconds (Settings > "Trailer pop-up when a title stays selected": Off / Muted / With sound). Trailers play in the app's own video player; the YouTube link comes from your provider if it has one, otherwise from IMDb data. If nothing can be played, the full-screen window offers "Open in YouTube".
- **Voice search**: microphone button next to the search box. Press OK on it and say a title; the results appear as if typed. The first time, Android asks for the microphone permission.
- **Fast forward**: hold the right arrow (or the remote's fast-forward key) for about half a second = x2. Every further press of right = x3, x4, x6, x8. Left = one step slower. OK / Play = back to normal speed.
- **Thumbnails**: titles without a picture are looked up from more sources (with simpler title variants), failed look-ups are retried later, tiny "no picture" images are treated as missing, episodes and posters without any picture get a coloured placeholder, and detail pages look up a picture too.
