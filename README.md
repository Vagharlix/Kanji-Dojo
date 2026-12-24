<div align="center">

  <img src="preview_assets/inkscape_icon.svg" height="120" alt="Kanji Dojo FSRS icon">

  # Kanji Dojo FSRS

  Learn to read and write Japanese, with reviews planned by FSRS-7 or RWKV

  [![Latest version](https://img.shields.io/github/v/release/Vagharlix/Kanji-Dojo?style=for-the-badge&label=version&labelColor=ffffff&color=ff5555)](https://github.com/Vagharlix/Kanji-Dojo/releases/latest)

</div>

An Android app to learn kana, kanji and words with spaced repetition. It works offline, without an account.

This is a modified edition of [Kanji Dojo](https://github.com/syt0r/Kanji-Dojo) with other schedulers and more statistics. It is developed separately and installs next to the original app.

## Features

**Learn**
- Write kana and kanji stroke by stroke, and practice their readings
- Study words with flashcards, by writing them or by picking their reading
- Follow the JLPT levels or the Japanese school grades, or make your own decks among more than 6000 characters
- Search letters and words in the built-in dictionary

**Review at the right time**
- Three schedulers: FSRS-7, RWKV-Instant and RWKV-Curve. The app goes on with FSRS-7 when RWKV can't answer
- FSRS-7 parameters fitted to your own reviews
- Desired retention, learning steps, order of reviews and daily limits of your choice
- Pass / Fail buttons, for those who only want two answers
- Reset the progress of some cards or of a whole deck

**See your progress**
- Yearly heatmap with streaks, true retention and review forecast
- *Measure*, which compares the schedulers on your own reviews

## Screenshots

<p float="left">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" height="400" alt="Writing a kanji stroke by stroke">
<img src="docs/images/review.png" height="400" alt="A flashcard with its four answers and their intervals">
<img src="docs/images/decks.png" height="400" alt="Decks with their new and due cards">
<img src="docs/images/stats.png" height="400" alt="Statistics with the yearly heatmap and streaks">
<img src="docs/images/scheduler.png" height="400" alt="Choice of the scheduler">
</p>

## Download

For Android 8 or newer.

1. Download the APK from the [latest version](https://github.com/Vagharlix/Kanji-Dojo/releases/latest).
2. Open it on the phone and allow the installation from this source.

To update the app, install the new version over the previous one: your progress stays.

### Coming from the original Kanji Dojo

Your decks and your reviews can follow you:

1. In the original app, make a backup in *Settings → Backup & Restore*.
2. Restore that file from the same screen in this app.

This only works in one direction: the original app can't restore a backup made here.

### Using RWKV

The RWKV model files aren't included, because their author allows personal use and research only. *Settings → Scheduler* has the links to download one (1.4 MB) and the button to import it. FSRS-7 needs no file.

## Development

The app is made with Kotlin Multiplatform, Compose Multiplatform, SQLDelight and Koin. The desktop version isn't published: it serves to try the app without a phone.

- [CONTRIBUTING.md](CONTRIBUTING.md): build the app, run the tests and propose a change
- [docs/architecture.md](docs/architecture.md): how the code is organized
- [docs/releases](docs/releases): what changed in each version

## Credits

The dictionary data comes from the projects below, gathered in [Kanji-Dojo-Data](https://github.com/syt0r/Kanji-Dojo-Data).

* **KanjiVG**</br>
  Provides writing strokes, radicals information </br>
  License: Creative Commons Attribution-Share Alike 3.0</br>
  Link: https://kanjivg.tagaini.net/
* **Kanji Dic**</br>
  Provides characters info, such as meanings, readings and classifications </br>
  License: Creative Commons Attribution-Share Alike 3.0</br>
  Link: http://www.edrdg.org/wiki/index.php/KANJIDIC_Project
* **Tanos by Jonathan Waller**</br>
  Provides JLPT classification for kanji </br>
  License: Creative Commons BY</br>
  Link: http://www.tanos.co.uk/jlpt/
* **JMDict**</br>
  Japanese-Multilingual dictionary, provides expressions </br>
  License: Creative Commons Attribution-Share Alike 4.0</br>
  Link: https://www.edrdg.org/jmdict/j_jmdict.html
* **JmdictFurigana**</br>
  Open-source furigana resource to complement the EDICT/Jmdict and ENAMDICT/Jmnedict dictionary files </br>
  License: Creative Commons Attribution-Share Alike 4.0</br>
  Link: https://github.com/Doublevil/JmdictFurigana
* **Frequency list by Leeds university**</br>
  Words ranking by frequency of usage in internet </br>
  License: Creative Commons BY</br>
  Link: http://corpus.leeds.ac.uk/list.html
* **yomichan-jlpt-vocab**</br>
  This meta dictionary adds JLPT-level tags to words in Yomichan. Provides associations between JLPT words from Tanos and JMDict</br>
  License: Creative Commons Attribution-Share Alike 4.0</br>
  Link: https://github.com/stephenmk/yomichan-jlpt-vocab</br>

The code adapted from other projects is listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## License

Kanji Dojo FSRS is distributed under the [GPL-3.0](LICENSE), like the original app, whose notice follows. It has been modified since November 2026.

> (c) 2022-2023 Yaroslav Shuliak
> 
> This is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.
> 
> This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
> 
> You should have received a copy of the GNU General Public License along with this app. If not, see https://www.gnu.org/licenses/.
