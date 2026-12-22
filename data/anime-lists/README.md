# Anivio's anime id list

Anivio links each AniList or MyAnimeList entry to its TheTVDB and TMDB season. ani.zip is asked first. When it has no link (often a new season), the app reads Anivio's own copy of [Fribb's anime-lists](https://github.com/Fribb/anime-lists), and Fribb's original file if that copy can't be read.

The copy is rebuilt every day by the **Anime lists sync** workflow (`.github/workflows/anime-lists-sync.yml`) and saved as `anime-list.json` on the `anime-lists` branch. The workflow also runs straight away when `overrides.json` changes on `main`, and can be run by hand from the Actions tab.

## Adding or fixing an anime

Edit `overrides.json` on `main` and add an object to `entries`. Your fix always wins over Fribb's row, and it stays in place through every daily update.

```json
{
  "entries": [
    {
      "note": "Iceblade Sorcerer II",
      "anilist_id": 212503,
      "tvdb_id": 419502,
      "themoviedb_id": { "tv": 200777 },
      "season": { "tvdb": 2, "tmdb": 2 }
    }
  ]
}
```

- **Which anime:** `anilist_id` (from the anilist.co address), or `mal_id` when there is no AniList entry. One of them is required, and each anime can appear only once.
- **TheTVDB:** `tvdb_id` is the show's id. `season.tvdb` is the season this entry is (`0` means specials).
- **TMDB:** `themoviedb_id` is `{ "tv": id }` for a show or `{ "movie": [id] }` for a film. `season.tmdb` is the TMDB season.
- **Second half of a season:** if TheTVDB or TMDB numbers this entry's episodes on from an earlier part (episode 13 onwards, say), add `"episode_offset": { "tvdb": 12, "tmdb": 12 }`.
- **Other fields:** `kitsu_id` and `type` (`TV`, `MOVIE`, `OVA`, `ONA`, `SPECIAL` or `UNKNOWN`) are optional, and `note` is for you; the app ignores it.
- **Only the fields you write change.** To clear one of Fribb's fields, set it to `null`. To drop an anime from the list completely, add `"remove": true`.

Anivio uses a TheTVDB or TMDB id only when it comes with a season of 1 or more, so a show with no season, or with season `0`, gets no artwork or episodes from that site. Films use the TMDB movie id only.

Check a change before committing with:

```
python scripts/build-anime-list.py --check-overrides data/anime-lists/overrides.json
```

If the file has a mistake, the workflow stops, says which entry and which field is wrong, and leaves the published copy as it was.

## Safety checks

The workflow does not replace the published copy when Fribb's download fails, isn't a list, has fewer than 20,000 rows, or would leave more than 10% fewer useful rows than the copy already published. In that last case, if the drop is expected, run the workflow by hand with **allow_shrink** ticked. It commits only when the file actually changed.

## Settings

Nothing needs switching on. The workflow publishes the first copy as soon as it reaches `main`, then runs daily. Until that first copy exists, the app reads Fribb's original file instead. GitHub pauses scheduled workflows in a public repository after 60 days with no commits; if that happens, the Actions tab shows a button to turn it back on.

## License

Fribb's anime-lists is made available under the [Open Database License (ODbL) v1.0](https://opendatacommons.org/licenses/odbl/1-0/), and is built from [anime-offline-database](https://github.com/manami-project/anime-offline-database) and [Anime-Lists/anime-lists](https://github.com/Anime-Lists/anime-lists). Anivio's copy, including the fixes in `overrides.json`, is a derived database and is shared under the same license. The app credits Fribb's anime-lists under Settings, Licenses and attributions.
