# Anivio's skip times

This is Anivio's own list of when openings, endings and recaps start and end. The app keeps a copy on the phone, so the skip buttons can work without a connection, downloads included.

The **Skip times sync** workflow (`.github/workflows/skip-times-sync.yml`) builds the list from [AniSkip's public dataset](https://github.com/aniskip/sanitize-db-dump), which AniSkip exports about once a week, and saves it as `skip-times.jsonl` on the `skip-times` branch. It checks for a new export every day, runs straight away when `overrides.json` changes on `main`, and can be run by hand from the Actions tab.

## Adding or fixing an episode

Edit `overrides.json` on `main` and add an object to `entries`. Your fix wins over AniSkip and every other source in the app, and it stays in place through every update.

```json
{
  "entries": [
    {
      "note": "Frieren, opening starts late",
      "mal_id": 52991,
      "episode": 5,
      "opening": ["2:33", "4:03"],
      "ending": ["22:50", "24:20"]
    }
  ]
}
```

- **Which anime:** `mal_id` (from the myanimelist.net address) or `anilist_id` (from the anilist.co address). One of them is required.
- **Which episode:** `episode` is one number, or the first and last of a run such as `[1, 12]`. Use the numbers of that MyAnimeList or AniList entry, so a second season starts at 1 again.
- **Times:** `opening`, `ending` and `recap` are each a start and an end, as `"1:07"`, `"1:01:07"` or plain seconds. Only the ones you write change. Write `null` instead to show no button.
- **Length:** `length`, such as `"23:40"`, is optional. Add it if your times only fit a video of that length. Without it, your times are used for every version of the episode.
- **Note:** `note` is for you; the app ignores it.

Check a change before committing with:

```
python scripts/build-skip-times.py --check-overrides data/skip-times/overrides.json
```

If the file has a mistake, the workflow stops, says which entry and which field is wrong, and leaves the published list as it was.

## What is taken from AniSkip

- Submissions that users voted down are left out, and so are times that can't be real: under 5 seconds, over 5 minutes (15 for a recap), past the end of the video, or an ending in the first half.
- People submit times for videos of different lengths, so the list keeps one time for each length. When several people submitted times for the same length, the one most of them agree with is used, then the one with the most votes, then the newest.
- Half episodes such as 24.5 are left out, because the app has no number for them.

## Why only AniSkip

A list may only be published again if its license allows it.

- **[SkipDB](https://github.com/SkipDB-TV/skipdb):** ODbL with extra terms that anyone reusing the result would have to accept too, and it is keyed by IMDb season.
- **[anime-timestamp-db](https://github.com/anime-db-project/anime-timestamp-db):** mixes AniSkip and SkipDB with sources that have no stated license.
- **[Baha Anime Skip](https://github.com/JacobLinCool/baha-anime-skip):** MIT, but keyed by Bahamut's own video numbers, with no safe link to MyAnimeList.
- **Anime Skip, TheIntroDB and IntroDB:** the app still asks them directly, but their data isn't copied.

## Safety checks

The workflow does not replace the published list when a download fails, when AniSkip's file covers fewer than 20,000 episodes or can't be read, when Fribb's list has fewer than 20,000 rows, or when the result would cover more than 10% fewer episodes than the list already published. In that last case, if the drop is expected, run the workflow by hand with **allow_shrink** ticked. It commits only when the list actually changed.

## Settings

Nothing needs switching on. The workflow publishes the first list as soon as it reaches `main`. GitHub pauses scheduled workflows in a public repository after 60 days with no commits; if that happens, the Actions tab shows a button to turn it back on.

## License

AniSkip's dataset is made available under the [Open Database License (ODbL) v1.0](https://opendatacommons.org/licenses/odbl/1-0/), with this credit: Skip times from AniSkip (https://aniskip.com), available under the ODbL 1.0. The AniList and Kitsu ids come from [Fribb's anime-lists](https://github.com/Fribb/anime-lists), also under the ODbL. Anivio's list, including the fixes in `overrides.json`, is a derived database and is shared under the ODbL.
