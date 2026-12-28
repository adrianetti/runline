# Runline

An open-source Android app for runs, walks and hikes. GPS recording, local history, satellite maps, route replay and GPX/CSV exports. Optional voice coaching and AI goals. English and Spanish.

<table><tr><td><img src="docs/images/record-es.png" width="250" alt="Runline start screen with a Run, Walk, Hike switch, this week's distance and one Start bar"></td><td><img src="docs/images/replay-es.png" width="250" alt="Runline satellite replay with large pace, a grade instrument and the elevation profile as scrubber"></td><td><img src="docs/images/activities-es.png" width="250" alt="Runline activities with a four-week summary, weekly chart and a results list"></td></tr></table>

Actual app screens with synthetic demo data. [Image details](docs/images/README.md).

**New in 0.26.4:** connect Runline to your own AI by scanning one code. It fills in the address and the key; tap Save and Runline finds the model, tries it and turns on live advice. Servers without a key, such as Ollama and LM Studio, work too, and a failed connection says what is wrong. [Set it up](docs/AI.md#own-server).

**In 0.26.3:** the live coach is tuned for your own server. It asks in plain text, rewrites a bad line up to three times while there is still time to speak, and has the server ready before the first line. In 25 replayed activities it left one moment silent. [Own server](docs/AI.md#own-server).

**In 0.26.2:** connect the AI to a server you own. Settings, AI, Connection, **My own server** takes an HTTPS address, a key and a model from any server that accepts OpenAI-style chat requests, such as llama.cpp. Its key is stored apart from the Anthropic key. [Own server](docs/AI.md#own-server).

**In 0.26.1:** every Claude model is in the AI model dropdowns: Haiku 5.5 and 4.5, Sonnet 5.5, 5 and 4.6, Opus 5.5, 5, 4.8, 4.7 and 4.6, and Fable 5.2, 5.1 and 5. Pick Fable 5.2 for reviews and Smart goals without typing its ID. [AI](docs/AI.md).

**In 0.26:** a new interface built like a GPS running watch. Condensed numerals with pace as the biggest number, a bottom bar for Record, Activities, Routes and Settings, a Run, Walk, Hike switch, this week's distance on the start screen, and one data island over the map for runs, replays and routes. Before release every screen is walked on a device and audited for accessibility and clarity in English and Spanish. [Design](DESIGN.md), [screen flow and audit](docs/FLOW.md).

**In 0.25:** a live coach tuned by a council of runners. It judges your pace against today's plan, notices walk breaks, stops and GPS gaps, and checks every number before speaking. [AI](docs/AI.md#live-coach), [how it was measured](docs/COACH-EVAL.md).

**In 0.24.4:** the live coach no longer calls you "clavado" or "clavada" in Spanish; a pinned pace is said of the pace, so it fits any runner. [AI](docs/AI.md#live-coach).

**In 0.24.3:** the live coach stops repeating your last run. Check-in topics come in a new order each run, form cues and self-checks start from a different place, and the coach is told what it said on your last two runs so it says things a new way. On a short distance goal "final stretch" and "one kilometre left" no longer play back to back. [AI](docs/AI.md#live-coach).

**In 0.24.2:** the daily suggestion no longer reads a run saved days later as "just now". A run left paused and finished later ends at its last GPS fix, for the daily suggestion, the review and the elapsed time. The live coach announces halfway and each kilometre where they happen, no longer loses a line when audio is briefly refused, and stops giving the runner a gender in Spanish. [Goals](docs/GOALS.md), [AI](docs/AI.md#live-coach).

**In 0.24.1:** Spotify sign-in goes through the Spotify app. **Connect** opens Spotify, where you are already signed in, and one tap brings you back connected; the browser is only used when Spotify is not installed. Your Spotify developer app needs one more entry for this, shown in the setup guide. [Music and Spotify](docs/SPOTIFY.md#connect-spotify-with-your-own-client-id).

**In 0.24:** the live coach sounds like a coach. It now announces each kilometre, lap, halfway point and goal itself, with what the number means ("Tercer kilómetro en 7 minutos 21, y cada uno sale un poco más rápido"), and every figure it says is worked out on the phone, so it no longer muddles or invents numbers. Backtested on three recorded runs, graded line by line: it scores twice as high as 0.21 for sounding like a human coach, and 60% higher than 0.22. [AI](docs/AI.md#live-coach).

**In 0.23:** music that follows the run. Runline can start and pause any player with the recording. Connect Spotify with your own free Client ID and it plays your calm, steady and push playlists as the run changes: warm-up, climbs, a slipping pace, the final stretch. [Music and Spotify](docs/SPOTIFY.md).

**In 0.22:** a live coach that actually talks. With **Live advice** on, Claude speaks within the first minute, after every kilometre, lap and goal milestone, and every couple of minutes in between: a real number from your run and what it means, a form cue, a comparison with your recent runs, a nudge toward your goal. Each line is new, takes about a second to arrive, and never repeats the last ones. [AI](docs/AI.md#live-coach).

**In 0.21:** guidance to the route start. The island and voice say where it is ("Start 450 m to your left"), a dotted line on the map points the way, and one tap opens Google Maps walking directions. Directions are spoken even with the voice coach off. Off route and wrong way also pop up as a notification. Runline appears in **Open with** for downloaded GPX files, and Routes adds one with **+**. [Hiking and routes](docs/HIKING.md#following-a-route).

**In 0.20.2:** add your own routes. **Routes → Add route** opens Files, or open/share any downloaded GPX with Runline. It suggests a name like “Granada, Los Pinos – Puente Romano loop 10.3K” from the route's town, places, shape and distance; keep it or type your own. [Hiking and routes](docs/HIKING.md#routes-tab).

**In 0.20.1:** elevation on mountain paths. Replays, the elevation chart and the route preview no longer go blank on steep hillsides; only bridges, underpasses and other real steps stay hidden. [Terrain](docs/TERRAIN.md#hillsides-0201).

**In 0.20:** navigation on a route. Spoken turns about 80 m and 20 m ahead, with a GPS-style arrow. The next climb, and a profile of the height ahead. Short notes about the places you pass. Preview a route in 3D, then start it with one tap. The Granada loop is cleaned up and annotated. [Hiking and routes](docs/HIKING.md).

**In 0.19:** hiking routes. A Routes tab with open routes you can download and share, starting with a loop from the Alhambra across the Dehesa del Generalife and back along the Genil. Import any GPX, see distance, ascent, time and sunset, then follow it with off-route alerts. [Hiking and routes](docs/HIKING.md), [open routes](routes/README.md).

**In 0.18:** no more slope or elevation cut-outs on bridges and in underpasses: Runline works out whether you were above or below the road. In replay, the arrow draws your route as it goes. A recenter arrow and smaller map credits.

**In 0.17:** auto-pause at traffic lights and other stops, with moving time and pace. Steadier slope readings at bridges and underpasses. A coach that speaks real splits and progress. One-tap ZIP with all of a run's data. An optional AI-maintained runner profile.

**In 0.16:** a simpler Record screen, optional daily AI suggestion with a session-specific Use switch, automatic nearby terrain, GitHub update checks and storage usage in About, compact sharing controls, inline pace units and a replay-speed slider. [Using Runline](docs/USAGE.md).

## Get started

1. Install the APK from [Releases](https://github.com/adrianetti/runline/releases/latest) on Android 8.0+.
2. Choose **Run**, **Walk** or **Hike**, allow precise location, and tap **Start** outdoors.
3. **Pause**, **Resume** or **Finish**; find saved recordings in **Activities**.

Recordings stay on your phone. **Export important activities before uninstalling or clearing app data.** Maps need internet; AI is off by default and uses your own Anthropic key or your own server.

## Build

Use JDK 17, Android SDK 37.0 and Build Tools 36.0.0. Set `ANDROID_HOME` to your SDK.

```sh
./gradlew testDebugUnitTest assembleDebug assembleRelease lintDebug
```

## Contribute

AI agents write most of Runline. Changes merge only when the [merge-trust gates](AGENTS.md) pass: run `python3 tools/trust/verify.py`.

[MIT licensed](LICENSE) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md). Third-party assets and map services keep their own licenses. Global EOX imagery has noncommercial restrictions; source availability does not remove those terms.

Google Play publication is deferred until a developer account and the remaining release checks are ready. Signed GitHub APKs remain the update channel.

## More

- [Usage](docs/USAGE.md) · [Development](docs/DEVELOPMENT.md) · [Repository checks](docs/CHECKS.md)
- [Maps](docs/MAPS.md) · [Coaching](docs/COACHING.md) · [AI](docs/AI.md) · [Goals](docs/GOALS.md) · [Music and Spotify](docs/SPOTIFY.md) · [Exports](docs/EXPORTS.md)
- [Coach diagnostics](docs/DIAGNOSTICS.md) · [Distribution and Google Play plan](docs/PUBLISHING.md)
- [Testing and known limits](docs/TESTING.md) · [Release history](docs/RELEASE-HISTORY.md) · [Third-party notices](THIRD_PARTY_NOTICES.md)

Prototype: controlled physical-phone field and battery tests remain outstanding.
