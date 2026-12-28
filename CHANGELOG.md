# Changelog

## 1.5

### New

- **Music video** (off by default): the song's video plays muted behind the code. It uses your own link first, then a matching video on your phone, then YouTube (searched with your own free API key, or found through TheAudioDB).
- **Video for this song** takes a YouTube link, and **Video intro** and **Video sync** line the picture up. All are remembered per song.
- Scenes that aren't music are skipped in YouTube videos, using SponsorBlock data.
- **CRT video screen** shows the video on a picture tube on wide screens. The curved glass needs Android 13 or newer.
- **Card behind lyrics** (on by default): a see-through dark panel under the code.
- **Word-follow camera** (off by default): leans toward the word or phrase being sung.

### Changed

- Black cinema bars are left off and the vignette is lighter while a video shows.
- Turning Music video on asks for access to your videos. If you refuse, only online videos are used.

## 1.4

### New

- A new **Typing** setting types lyrics letter by letter, paced to each word as it is sung. Word by word stays the default.

## 1.3

### New

- A new page dissolves in over the old one instead of switching at once.
- Sung rows fade and blur gradually when the next line arrives.
- The intro drifts down and in until the voice starts.
- Lyrics timed only by line are typed at a pace taken from the song.
- Words appear on screen sooner after they are sung.

### Fixed

- Words could land late or early, or untype themselves, when a player reported its position unevenly.
- Right after a skip, the new song could start from the old song's position.
- A player renaming a song while it played could start it over.
- Lyrics on screen could be replaced or taken away while the same song was looked up again.
- Downloaded lyrics were lost when Android emptied the app's cache. Those already saved are moved over.
- A song length corrected by the player could leave lyrics saved under the old one, so they were searched again on every play.
- The old page could jump while a picked file was loading.
- The closing overview could start while lines were still to come.
- Code between the lyrics could flash in when there was little time to type it.

## 1.2

### New

- On a wide screen, Settings, Queue, Sync, search results and About open as a side panel instead of covering the screen.
- On a wide screen, the control buttons sit in low rows beside the gear.
- The tap-to-sync screen puts the words and the tap area side by side on a wide screen.
- Compact Settings with a single −/+ control for lyric sync. Tap the value to reset it.

### Fixed

- Word-by-word lyrics made for a different edit of a song could replace timings that fit it.
- A song length that a player sent late was ignored when looking up lyrics.
- Word-by-word lyrics cached by older versions are looked up again.

## 1.1

- Your own files pause when headphones are unplugged or another app takes the sound.
- Open audio files in Lyrics from other apps with **Open with** or **Share**.
- New About screen in Settings.

## 1.0

First release.

- Lyrics typed out as Rust code, followed by a tilted 3D camera.
- Follows and controls your music app, or plays your own MP3, FLAC, Ogg, M4A and WAV files, including embedded lyrics.
- Timed lyrics from LRCLIB, word by word when available, cached and fetched ahead, with manual search.
- Import a `.lrc` file or tap out the timings yourself with the Sync button. Your lyrics are kept per song and used first.
- Per-song timing offset that is remembered.
- A look for every song from cover art or genre, hand-picked album themes, and five theme choices.
- 12 ambient effects, sound-reactive lights and a mood camera.
- Queue view, a single settings panel, and automatic, tall or wide screen layout.
- Playback controls, seek bar and double tap to play or pause.
