<div align="center">

# 🎵 Lyrics

**Your music, typed out live as Rust code.**

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Java](https://img.shields.io/badge/Java-8-ED8B00?logo=openjdk&logoColor=white)
![Lyrics](https://img.shields.io/badge/lyrics-LRCLIB-6f42c1)
![Built with CodeAssist](https://img.shields.io/badge/built%20with-CodeAssist-0078D4)

</div>

Lyrics turns whatever you're listening to into a code editor that writes itself: words appear in time with the music while a tilted 3D camera follows along.

```rust
#[verse(1)]
fn paper_boats() -> Cyan {
    println!("paper boats on the river");
    let light = "we keep the light on";
}

#[chorus]
fn hold_on() -> Gold {
    self.stay();
    return "all the way home";
}
```

<div align="center"><sub>A taste of the style, with made-up lines</sub></div>

## 💡 Why it exists

Lyrics was made because of the edits going around on TikTok, where song lyrics are typed out as lines of code. It gives you that look live as your music plays, without the hassle of editing. That's the app's sole purpose: lyrics in a code-aesthetic edit style.

## ✨ Features

| Feature | What it does |
|---|---|
| 🎧 **Follows your music app** | Shows what's playing and controls it |
| 📂 **Plays your own files** | MP3, FLAC, Ogg, M4A and WAV, including embedded lyrics |
| ⏱️ **Timed lyrics** | From LRCLIB, word by word when available, cached and fetched ahead |
| 🎨 **A look for every song** | Colors from cover art or genre, plus hand-picked album themes |
| 🌸 **12 ambient effects** | Notes, petals, ash, confetti, clouds, bubbles, embers, rain, stars, hearts, butterflies, bars |
| 💥 **Sound-reactive lights** | Pulses with the bass, mids and highs |
| 🎭 **Mood camera** | Camera and light follow the feel of the song |
| 🎯 **Per-song sync** | Nudge the timing once and it's remembered |
| 📋 **Queue and settings** | Jump around the queue; one panel for every option |
| ✍️ **Your own lyrics** | Import a `.lrc` file or tap out the timings; kept per song and used first |
| 🎬 **Music video** | The song's video plays muted behind the code, from your phone or YouTube |
| 🪟 **Lyrics card** | A see-through panel under the code keeps the words readable |
| 🔎 **Word-follow camera** | Optionally leans toward the words being sung |
| 📺 **CRT video screen** | Shows the video on a picture tube on wide screens |

## 📱 Music players

Lyrics isn't tied to one player. It finds music apps through Android's media sessions and media notifications, so it can detect other players that use them.

> **Tested so far:** version 1.3 has only been tested with **[Mochy](https://github.com/realidkroo/mochy-music)**, a universal music player. Other players haven't been tested yet.

## 🚀 Getting started

1. Open the project in **CodeAssist** and run `assembleDebug`.
2. Install the APK (Android 8.0 or newer).
3. Allow the microphone permission so the lights can react. It reads the music being played, not your mic.
4. Tap the ⚙️ gear, then pick one:
   - **Apps** to follow your music app (asks for notification access)
   - **Open** to choose audio files

## 📦 Releases

What changed in each version is in [CHANGELOG.md](CHANGELOG.md) and on the [Releases](../../releases) page.

## 🕹️ Controls

| Control | Action |
|---|---|
| Tap | Show or hide the gear |
| Double tap | Play / pause |
| Drag the bottom bar | Seek |
| Long press | Frame rate meter |
| ⏮ ⏯ ⏹ ⏭ | Playback |
| Search | Find lyrics by hand |
| Queue | The songs you opened, or the followed app's queue if it shares one |
| Settings | Opens the settings panel |
| Sync | Tap out the timings, import a `.lrc`, or forget your own lyrics |

**In Settings:**

| Setting | What it changes |
|---|---|
| Lyrics −0.1s / +0.1s | Sync for this song |
| Theme | Auto, Midnight, Sunset, Matrix, Ice |
| Typing | Word by word, or letter by letter |
| Effects / Immersive | Particles and flashes / mood camera |
| Screen | Auto, tall or wide |
| Word-follow camera | Camera leans toward the words being sung (off by default) |
| Card behind lyrics | See-through dark panel under the code (on by default) |
| Music video | Plays the song's video behind the code (off by default) |
| Video intro / Video sync | Lines the video up with the song; remembered per song |
| CRT video screen | Picture-tube look for the video on wide screens |
| Video for this song | Paste a YouTube link, or leave empty to search |
| YouTube search key | Your own free API key, to find more videos |

## 🎨 Make it yours

**Album themes:** add a line to `app/src/main/assets/looks.txt`.

```text
artist | album (or *) | effect | background glow verse chorus bridge build-up outro
```

**Opening screen:** edit `app/src/main/assets/script.txt` to change what shows before a song loads.

## 🔧 Under the hood

```mermaid
flowchart TD
    A[Music app] --> L[Lyrics]
    F[Audio file] --> L
    R[(LRCLIB)] --> L
    L --> V[Live code and 3D camera]
    M[Apple music search] --> V
    S[Sound analysis] --> V
```

| Area | Classes |
|---|---|
| Screen and controls | `MainActivity`, `Gear`, `Sheet`, `TapSync` |
| Drawing and camera | `LyricView`, `Rig`, `Fx`, `TextCache` |
| Code styling | `Wrap`, `Rust` |
| Lyrics | `Song`, `Lrclib`, `LyricStore`, `Match`, `Lrc`, `Mine` |
| Color and mood | `Look`, `Stylist`, `Emotion` |
| Sound | `Ear`, `Beat` |
| Other players | `Players`, `Listener` |
| Music video | `MusicVideo`, `YouTubeVideo`, `YouTubeSearch`, `AudioDb`, `VideoSync`, `VideoFrame`, `Crt` |

Run the unit tests with the **Test app** task.

## 🗺️ Ideas for later

- [ ] Export 9:16 videos
- [ ] More code languages

## 🔒 Privacy

- Song titles and artists are sent to [LRCLIB](https://lrclib.net) for lyrics, and to Apple's music search for album, genre and cover art.
- With notification access, only media notifications are kept.
- Audio is analyzed on your device and is never uploaded.
- Lyrics you import or tap out are saved by the app and not sent to anyone.
- With **Music video** on, the song title and artist are sent to [TheAudioDB](https://www.theaudiodb.com) and, if you added a key, to YouTube API Services. Videos play in YouTube's player under the [YouTube Terms of Service](https://www.youtube.com/t/terms) and [Google Privacy Policy](https://policies.google.com/privacy). The video's ID is sent to [SponsorBlock](https://sponsor.ajay.app).
- Videos on your phone are searched on the device only. Your YouTube API key is saved in the app's settings and sent only to YouTube.

## 🙏 Credits

**Main source: [Claude](https://claude.ai), by Anthropic.** This app would not have been built without Claude. Its creator has no coding knowledge and worked purely from imagination.

Lyrics from [LRCLIB](https://lrclib.net). Song details from Apple's iTunes Search API.

Music videos play in YouTube's player, found through [TheAudioDB](https://www.theaudiodb.com) or YouTube API Services. Non-music scenes are skipped using [SponsorBlock](https://sponsor.ajay.app) data (CC BY-NC-SA 4.0).

Tested with [Mochy Music](https://github.com/realidkroo/mochy-music) by realidkroo, an open-source music player for Android.
