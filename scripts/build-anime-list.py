#!/usr/bin/env python3
"""Builds Anivio's own copy of Fribb's anime-lists, with Anivio's hand-made fixes merged in.

The output keeps Fribb's field names, so the app reads it with the same parser it uses for Fribb's
own file, and keeps only what the app uses: rows with an AniList or MAL id that link to TheTVDB or
TMDB, and only these fields: type, anilist_id, mal_id, kitsu_id, tvdb_id, themoviedb_id, season,
episode_offset.

Fixes live in data/anime-lists/overrides.json; see data/anime-lists/README.md for the format. A fix
always wins over Fribb's row, so it survives every daily update.

The script refuses to write anything when Fribb's download looks wrong (not a list, far fewer rows
than usual, or far fewer useful rows than the copy already published), so a bad day upstream never
replaces a good copy. Exit codes: 0 written, 1 bad input, 2 sanity check failed.

Usage:
  build-anime-list.py --upstream FILE --overrides FILE --out FILE [--previous FILE] [--allow-shrink]
  build-anime-list.py --check-overrides FILE
"""

import argparse
import json
import sys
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


def build(upstream, overrides, previous=None, allow_shrink=False):
    if not isinstance(upstream, list) or not all(isinstance(row, dict) for row in upstream):
        raise SanityError("Fribb's file is not a list of anime rows")
    if len(upstream) < MIN_UPSTREAM_ROWS:
        raise SanityError(f"Fribb's file has only {len(upstream)} rows (expected at least {MIN_UPSTREAM_ROWS})")
    rows = [trim(row) for row in upstream if is_useful(row)]
    if len(rows) < MIN_USEFUL_ROWS:
        raise SanityError(f"Fribb's file has only {len(rows)} useful rows (expected at least {MIN_USEFUL_ROWS})")
    if previous is not None and not allow_shrink:
        before = sum(1 for row in previous if isinstance(row, dict) and is_useful(row))
        if before and len(rows) < before * (1 - MAX_SHRINK):
            raise SanityError(
                f"Fribb's file would shrink the copy from {before} to {len(rows)} useful rows; "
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
        previous = None
        if args.previous and Path(args.previous).is_file():
            previous = load_json(args.previous, "The published copy")
            if not isinstance(previous, list):
                previous = None
        rows = build(upstream, overrides, previous, args.allow_shrink)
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
