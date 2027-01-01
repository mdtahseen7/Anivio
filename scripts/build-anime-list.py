#!/usr/bin/env python3
"""Builds Anivio's own copy of Fribb's anime-lists, with gaps filled from AniBridge's mappings and
Anivio's hand-made fixes merged in.

The output keeps Fribb's field names, so the app reads it with the same parser it uses for Fribb's
own file, and keeps only what the app uses: rows with an AniList or MAL id that link to TheTVDB or
TMDB, and only these fields: type, anilist_id, mal_id, kitsu_id, tvdb_id, themoviedb_id, season,
episode_offset.

AniBridge (https://github.com/anibridge/anibridge-mappings) only fills what Fribb leaves empty; see
fill_gaps for the rules. Fixes live in data/anime-lists/overrides.json; see
data/anime-lists/README.md for the format. A fix always wins over both, so it survives every daily
update.

The script refuses to write anything when a download looks wrong (the wrong shape, far less in it
than usual, or far fewer useful rows than the copy already published), so a bad day upstream never
replaces a good copy. Exit codes: 0 written, 1 bad input, 2 sanity check failed.

Usage:
  build-anime-list.py --upstream FILE --overrides FILE --out FILE [--anibridge FILE]
                      [--previous FILE] [--allow-shrink]
  build-anime-list.py --check-overrides FILE
"""

import argparse
import json
import re
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

KEPT_FIELDS = (
    "type", "anilist_id", "mal_id", "kitsu_id", "tvdb_id", "themoviedb_id", "season", "episode_offset",
)
OVERRIDE_FIELDS = set(KEPT_FIELDS) | {"note", "remove"}
TYPES = {"TV", "MOVIE", "OVA", "ONA", "SPECIAL", "UNKNOWN"}

# Fribb's list had 40,072 rows and about 8,500 useful ones on 21 Dec 2026.
MIN_UPSTREAM_ROWS = 20_000
MIN_USEFUL_ROWS = 4_000
MAX_SHRINK = 0.10

# AniBridge had 8,583 AniList entries with a link we can use on 21 Dec 2026.
MIN_ANIBRIDGE_ENTRIES = 5_000
ANIBRIDGE_STALE_AFTER = timedelta(days=30)
LINK_FIELDS = {"tvdb_id", "themoviedb_id", "season", "episode_offset"}
SITES = ("tvdb", "tmdb")
EPISODES = re.compile(r"([1-9]\d*)(?:(-)([1-9]\d*)?)?")


class InputError(Exception):
    pass


class SanityError(Exception):
    pass


def is_id(value):
    return isinstance(value, int) and not isinstance(value, bool) and value > 0


def is_season_number(value):
    return isinstance(value, int) and not isinstance(value, bool) and value >= 0


def is_useful(row):
    tmdb = row.get("themoviedb_id") or {}
    links = row.get("tvdb_id") is not None or tmdb.get("tv") is not None or bool(tmdb.get("movie"))
    return (row.get("anilist_id") is not None or row.get("mal_id") is not None) and links


def trim(row):
    return {key: row[key] for key in KEPT_FIELDS if row.get(key) is not None}


def row_key(row):
    if row.get("anilist_id") is not None:
        return ("anilist_id", row["anilist_id"])
    return ("mal_id", row["mal_id"])


def check_pair(where, name, value, errors):
    if not isinstance(value, dict) or not value or set(value) - {"tvdb", "tmdb"}:
        errors.append(f'{where}: "{name}" must look like {{"tvdb": 2, "tmdb": 2}} (either key may be left out)')
        return
    for site, number in value.items():
        if not is_season_number(number):
            errors.append(f'{where}: "{name}.{site}" must be a whole number, 0 or more')


def validate_overrides(document):
    """Returns the override rows, or raises InputError listing every problem found."""
    errors = []
    if not isinstance(document, dict) or not isinstance(document.get("entries"), list):
        raise InputError('overrides: the file must be {"entries": [ ... ]}')
    seen = {}
    for index, entry in enumerate(document["entries"]):
        where = f"overrides entry {index + 1}"
        if not isinstance(entry, dict):
            errors.append(f"{where}: must be an object")
            continue
        if entry.get("note"):
            where += f' ("{entry["note"]}")'
        unknown = set(entry) - OVERRIDE_FIELDS
        if unknown:
            errors.append(f"{where}: unknown field(s) {', '.join(sorted(unknown))}")
        has_anilist = entry.get("anilist_id") is not None
        has_mal = entry.get("mal_id") is not None
        if not has_anilist and not has_mal:
            errors.append(f'{where}: needs "anilist_id" or "mal_id" to say which anime it is')
            continue
        for field in ("anilist_id", "mal_id", "kitsu_id", "tvdb_id"):
            if entry.get(field) is not None and not is_id(entry[field]):
                errors.append(f'{where}: "{field}" must be a positive whole number')
        if "type" in entry and entry["type"] is not None and entry["type"] not in TYPES:
            errors.append(f'{where}: "type" must be one of {", ".join(sorted(TYPES))}')
        tmdb = entry.get("themoviedb_id")
        if tmdb is not None:
            if not isinstance(tmdb, dict) or not tmdb or set(tmdb) - {"tv", "movie"}:
                errors.append(f'{where}: "themoviedb_id" must look like {{"tv": 200777}} or {{"movie": [1390599]}}')
            else:
                if "tv" in tmdb and not is_id(tmdb["tv"]):
                    errors.append(f'{where}: "themoviedb_id.tv" must be a positive whole number')
                if "movie" in tmdb and (
                    not isinstance(tmdb["movie"], list) or not tmdb["movie"] or not all(is_id(m) for m in tmdb["movie"])
                ):
                    errors.append(f'{where}: "themoviedb_id.movie" must be a list of positive whole numbers')
        for field in ("season", "episode_offset"):
            if entry.get(field) is not None:
                check_pair(where, field, entry[field], errors)
        if "remove" in entry and entry["remove"] is not True:
            errors.append(f'{where}: "remove" can only be true; leave it out otherwise')
        key = ("anilist_id", entry["anilist_id"]) if has_anilist else ("mal_id", entry["mal_id"])
        if key in seen:
            errors.append(f"{where}: {key[0]} {key[1]} is already fixed by entry {seen[key] + 1}")
        else:
            seen[key] = index
    if errors:
        raise InputError("\n".join(errors))
    return document["entries"]


def apply_overrides(rows, overrides):
    """Fixes win: a field in a fix replaces Fribb's, null removes it, "remove": true drops the row."""
    by_anilist = {row["anilist_id"]: row for row in rows if row.get("anilist_id") is not None}
    by_mal = {row["mal_id"]: row for row in rows if row.get("mal_id") is not None}
    result = list(rows)
    for entry in overrides:
        if entry.get("anilist_id") is not None:
            target = by_anilist.get(entry["anilist_id"])
            # A row Fribb only knows by MAL id is still the same anime when the MAL ids agree.
            if target is None and entry.get("mal_id") is not None:
                candidate = by_mal.get(entry["mal_id"])
                if candidate is not None and candidate.get("anilist_id") is None:
                    target = candidate
        else:
            target = by_mal.get(entry["mal_id"])
        if entry.get("remove"):
            if target is not None:
                result = [row for row in result if row is not target]
            continue
        changes = {key: value for key, value in entry.items() if key in KEPT_FIELDS}
        if target is None:
            result.append({key: value for key, value in changes.items() if value is not None})
            continue
        updated = dict(target)
        for key, value in changes.items():
            if value is None:
                updated.pop(key, None)
            else:
                updated[key] = value
        result = [updated if row is target else row for row in result]
    return result


def episode_shift(episodes):
    """How far AniBridge moves an entry's episodes: 0 for {"1-12": "1-12"}, 12 for {"1-12": "13-24"}.

    None when it isn't one plain run starting at the entry's first episode (gaps, several pieces, or
    episodes that are split or joined), which one season and one offset can't describe.
    """
    if not isinstance(episodes, dict) or len(episodes) != 1:
        return None
    (source, target), = episodes.items()
    source, target = EPISODES.fullmatch(source), EPISODES.fullmatch(str(target))
    if not source or not target or source[1] != "1" or bool(source[2]) != bool(target[2]):
        return None
    if bool(source[3]) != bool(target[3]):
        return None
    shift = int(target[1]) - 1
    if source[3] and int(target[3]) - int(source[3]) != shift:
        return None
    return shift


def anibridge_links(targets):
    """The links for one AniBridge entry: {"tvdb": (show, season, offset), "tmdb": ..., "movie": id,
    "mal": id}, each left out unless AniBridge names exactly one. Specials (season 0) are left out."""
    found = {"tvdb": [], "tmdb": [], "movie": [], "mal": []}
    for target, episodes in targets.items():
        provider, _, rest = target.partition(":")
        number, _, scope = rest.partition(":")
        if not number.isdecimal() or not int(number):
            continue
        shift = episode_shift(episodes)
        season = scope[1:] if scope.startswith("s") and scope[1:].isdecimal() else None
        if provider in ("tvdb_show", "tmdb_show") and season and int(season):
            # A run we can't use still counts, so an entry spread over two seasons names neither.
            found[provider[:4]].append(None if shift is None else (int(number), int(season), shift))
        elif provider == "tmdb_movie" and shift == 0:
            found["movie"].append(int(number))
        elif provider == "mal" and shift == 0:
            found["mal"].append(int(number))
    return {name: values[0] for name, values in found.items() if len(values) == 1 and values[0] is not None}


def add_links_by_anidb(document, index):
    """Adds the series links AniBridge has only under an anime's AniDB entry to its AniList entry.

    A new show's TMDB page is often known there first. Only used when the AniDB entry is that one
    AniList entry, episode for episode, and the AniList entry says nothing about the site itself.
    """
    partners = {}
    for source, targets in document.items():
        if not re.fullmatch(r"anidb:[1-9]\d*:R", source) or not isinstance(targets, dict):
            continue
        same = [(target, episodes) for target, episodes in targets.items() if target.startswith("anilist:")]
        for target, _ in same:
            exact = len(same) == 1 and episode_shift(same[0][1]) == 0
            partners.setdefault(target, []).append(targets if exact else None)
    for target, entries in partners.items():
        own = document.get(target) or {}
        if len(entries) != 1 or entries[0] is None or not isinstance(own, dict):
            continue
        links = anibridge_links(entries[0])
        missing = {
            site: links[site] for site in SITES
            if site in links and not any(name.startswith((f"{site}_show:", f"{site}_movie:")) for name in own)
        }
        number = target.partition(":")[2]
        if missing and number.isdecimal():
            index[("anilist_id", int(number))] = {**missing, **index.get(("anilist_id", int(number)), {})}


def read_anibridge(document):
    """AniBridge's file as {("anilist_id" or "mal_id", id): links}, keeping only entries that link."""
    if not isinstance(document, dict):
        raise SanityError("AniBridge's file is not an object")
    index = {}
    for source, targets in document.items():
        provider, _, number = source.partition(":")
        if provider not in ("anilist", "mal") or not number.isdecimal() or not isinstance(targets, dict):
            continue
        links = anibridge_links(targets)
        if set(links) - {"mal"}:
            index[(f"{provider}_id", int(number))] = links
    add_links_by_anidb(document, index)
    count = sum(1 for field, _ in index if field == "anilist_id")
    if count < MIN_ANIBRIDGE_ENTRIES:
        raise SanityError(f"AniBridge's file links only {count} entries (expected at least {MIN_ANIBRIDGE_ENTRIES})")
    return index


def site_link(row, site):
    """(show, season, offset) as the row has it for a site; show or season is None when missing."""
    show = row.get("tvdb_id") if site == "tvdb" else (row.get("themoviedb_id") or {}).get("tv")
    return show, (row.get("season") or {}).get(site), (row.get("episode_offset") or {}).get(site) or 0


def contradicts(row, links):
    """True when Fribb and AniBridge disagree about anything they both state for this anime."""
    if None not in (row.get("mal_id"), links.get("mal")) and row["mal_id"] != links["mal"]:
        return True
    movies = (row.get("themoviedb_id") or {}).get("movie")
    if movies and "movie" in links and links["movie"] not in movies:
        return True
    for site in SITES:
        if site not in links:
            continue
        show, season, offset = site_link(row, site)
        if show is not None and show != links[site][0]:
            return True
        if show is not None and season is not None and (season, offset) != links[site][1:]:
            return True
        # An offset with no season counts through the whole show, which is not AniBridge's numbering.
        if season is None and offset and offset != links[site][2]:
            return True
    return False


def fill_gaps(rows, index, overrides=()):
    """Adds the links Fribb lacks from AniBridge. Returns the new rows and the keys of those changed.

    - Fribb wins: nothing it states is ever replaced, and when the two disagree about an anime,
      AniBridge is not used for that anime at all.
    - Anivio's fixes win: an anime whose fix sets a link, or removes it, gets nothing from AniBridge.
      A fix's own link must never end up beside AniBridge's season for some other show.
    - Series get a TheTVDB or TMDB id only together with its season (1 or more) and episode offset.
      Films get a TMDB film id only.
    - A season spot that another anime in the list already holds is left alone, so a sequel or a
      special can't pick up another entry's artwork and episodes.
    """
    fixed = {
        (field, fix[field]) for fix in overrides if fix.get("remove") or LINK_FIELDS & set(fix)
        for field in ("anilist_id", "mal_id") if fix.get(field) is not None
    }
    known = {(field, row[field]) for row in rows for field in ("anilist_id", "mal_id") if row.get(field) is not None}
    result = [dict(row) for row in rows]
    for (field, number), links in index.items():
        if field == "anilist_id" and (field, number) not in known and ("mal_id", links.get("mal")) not in known:
            result.append({"anilist_id": number, **({"mal_id": links["mal"]} if "mal" in links else {})})

    holders = {}
    for position, row in enumerate(result):
        for site in SITES:
            show, season, offset = site_link(row, site)
            if show is not None and season:
                holders.setdefault((site, show, season, offset), set()).add(position)

    changed = []
    for position, row in enumerate(result):
        if row.get("anilist_id") is None and row.get("mal_id") is None:
            continue
        key = row_key(row)
        links = index.get(key)
        if links is None or contradicts(row, links):
            continue
        # Fribb sometimes has the same anime twice, once by AniList id and once by MAL id.
        mal = row.get("mal_id") or links.get("mal")
        if key in fixed or ("mal_id", mal) in fixed:
            continue
        before = json.dumps(row, sort_keys=True)
        is_movie = row.get("type") == "MOVIE"
        tmdb = row.get("themoviedb_id") or {}
        if "movie" in links and not tmdb.get("movie") and (is_movie or "type" not in row):
            row["themoviedb_id"] = {**tmdb, "movie": [links["movie"]]}
        for site in SITES:
            if is_movie or site not in links or (site == "tmdb" and tmdb.get("movie")):
                continue
            show, season, offset = links[site]
            if site_link(row, site)[1] is not None:
                continue
            others = holders.get((site, show, season, offset), set()) - {position}
            if any(mal is None or result[other].get("mal_id") != mal for other in others):
                continue
            if site == "tvdb":
                row["tvdb_id"] = show
            else:
                row["themoviedb_id"] = {**(row.get("themoviedb_id") or {}), "tv": show}
            row["season"] = {**(row.get("season") or {}), site: season}
            offsets = {name: value for name, value in (row.get("episode_offset") or {}).items() if name != site}
            if offset:
                offsets[site] = offset
            row.pop("episode_offset", None)
            if offsets:
                row["episode_offset"] = offsets
            holders.setdefault((site, show, season, offset), set()).add(position)
        if json.dumps(row, sort_keys=True) != before:
            changed.append(key)
    return result, changed


def anibridge_warning(document, now=None):
    """A line to show when AniBridge has stopped updating, or None. Old links are still good links."""
    stamp = (document.get("$meta") or {}).get("generated_on") if isinstance(document, dict) else None
    try:
        made = datetime.fromisoformat(str(stamp).replace("Z", "+00:00"))
        age = (now or datetime.now(timezone.utc)) - made
    except (TypeError, ValueError):
        return "AniBridge's file doesn't say when it was made"
    if age > ANIBRIDGE_STALE_AFTER:
        return f"AniBridge's file is {age.days} days old; check whether it has moved to a new version"
    return None


def usable_links(rows):
    """How many rows the app can use for a series season, and for a film."""
    series = sum(1 for row in rows if any(site_link(row, s)[0] and site_link(row, s)[1] for s in SITES))
    films = sum(1 for row in rows if (row.get("themoviedb_id") or {}).get("movie"))
    return series, films


def build(upstream, overrides, previous=None, allow_shrink=False, anibridge=None):
    if not isinstance(upstream, list) or not all(isinstance(row, dict) for row in upstream):
        raise SanityError("Fribb's file is not a list of anime rows")
    if len(upstream) < MIN_UPSTREAM_ROWS:
        raise SanityError(f"Fribb's file has only {len(upstream)} rows (expected at least {MIN_UPSTREAM_ROWS})")
    rows = [trim(row) for row in upstream if is_useful(row)]
    if len(rows) < MIN_USEFUL_ROWS:
        raise SanityError(f"Fribb's file has only {len(rows)} useful rows (expected at least {MIN_USEFUL_ROWS})")
    if anibridge is not None:
        # Rows Fribb has no link for are the gaps, so they are filled before the useless ones go.
        index = read_anibridge(anibridge)
        everything = [trim(row) for row in upstream]
        filled, changed = fill_gaps(everything, index, overrides)
        filled = [row for row in filled if is_useful(row)]
        before, after = usable_links(rows), usable_links(filled)
        print(
            f"AniBridge filled {len(changed)} anime: rows {len(rows)} -> {len(filled)}, "
            f"with a series season {before[0]} -> {after[0]}, with a film id {before[1]} -> {after[1]}"
        )
        rows = filled
    if previous is not None and not allow_shrink:
        before = sum(1 for row in previous if isinstance(row, dict) and is_useful(row))
        if before and len(rows) < before * (1 - MAX_SHRINK):
            raise SanityError(
                f"The new lists would shrink the copy from {before} to {len(rows)} useful rows; "
                "run the workflow by hand with allow_shrink if that is expected"
            )
    rows = [row for row in apply_overrides(rows, overrides) if is_useful(row)]
    rows.sort(key=lambda row: (row.get("anilist_id") is None, row.get("anilist_id") or 0, row.get("mal_id") or 0))
    seen = set()
    unique = []
    for row in rows:
        key = row_key(row)
        if key not in seen:
            seen.add(key)
            unique.append(row)
    return unique


def load_json(path, what):
    try:
        return json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        raise InputError(f"{what} ({path}) could not be read: {error}") from error


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--upstream")
    parser.add_argument("--anibridge")
    parser.add_argument("--overrides")
    parser.add_argument("--previous")
    parser.add_argument("--out")
    parser.add_argument("--allow-shrink", action="store_true")
    parser.add_argument("--check-overrides")
    args = parser.parse_args(argv)
    try:
        if args.check_overrides:
            entries = validate_overrides(load_json(args.check_overrides, "Overrides"))
            print(f"{args.check_overrides}: {len(entries)} fix(es), all valid")
            return 0
        if not (args.upstream and args.overrides and args.out):
            parser.error("--upstream, --overrides and --out are required")
        overrides = validate_overrides(load_json(args.overrides, "Overrides"))
        upstream = load_json(args.upstream, "Fribb's file")
        anibridge = load_json(args.anibridge, "AniBridge's file") if args.anibridge else None
        previous = None
        if args.previous and Path(args.previous).is_file():
            previous = load_json(args.previous, "The published copy")
            if not isinstance(previous, list):
                previous = None
        rows = build(upstream, overrides, previous, args.allow_shrink, anibridge)
        warning = anibridge_warning(anibridge) if args.anibridge else None
        if warning:
            print(f"::warning::{warning}", file=sys.stderr)
    except InputError as error:
        print(f"::error::{error}".replace("\n", "%0A"), file=sys.stderr)
        return 1
    except SanityError as error:
        print(f"::error::Not updating the copy: {error}", file=sys.stderr)
        return 2
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(rows, separators=(",", ":"), ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Wrote {len(rows)} rows ({out.stat().st_size} bytes) with {len(overrides)} fix(es) to {out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
