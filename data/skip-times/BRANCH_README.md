# skip-times

This branch holds only data. `skip-times.jsonl` lists when the opening, ending and recap of anime episodes start and end. It is built from [AniSkip's public dataset](https://github.com/aniskip/sanitize-db-dump), cleaned up, and merged with Anivio's own fixes from `data/skip-times/overrides.json` on `main`. The **Skip times sync** workflow rebuilds it. Don't edit it here, because the next run would replace your change. See `data/skip-times/README.md` on `main` to add or fix an episode.

## Format

Each line is a JSON object. The first line describes the file, and every other line is one anime:

```json
{"mal":52991,"anilist":154587,"kitsu":46474,"episodes":{"3":[["op",1.4,91.3,1470],["ed",1367,1459,1471]]}}
```

An entry is `[type, start, end, video length]`, in seconds. Types are `op`, `mixed-op`, `ed`, `mixed-ed` and `recap`. An episode can have several entries of one type, for videos of different lengths, with the best supported one first. A fifth value of `1` marks one of Anivio's fixes. In a fix, a length of `0` means any length, and an end of `0` means the episode has none.

## License

This database is made available under the [Open Database License (ODbL) v1.0](https://opendatacommons.org/licenses/odbl/1-0/).

- Skip times from AniSkip (https://aniskip.com), available under the ODbL 1.0.
- AniList and Kitsu ids from [Fribb's anime-lists](https://github.com/Fribb/anime-lists), available under the ODbL 1.0, which is built from [anime-offline-database](https://github.com/manami-project/anime-offline-database) and [Anime-Lists/anime-lists](https://github.com/Anime-Lists/anime-lists).
