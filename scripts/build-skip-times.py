#!/usr/bin/env python3
"""Builds Anivio's own list of opening, ending and recap times from AniSkip's weekly public export,
with Anivio's hand-made fixes merged in.

The app downloads the result, so the skip buttons work without a connection. It is a text file with
one JSON object per line, so the app can find one anime without reading the rest. The first line
describes the file. Every other line is one anime:

  {"mal":52991,"anilist":154587,"kitsu":46474,"episodes":{"1":[["op",67.8,158.3,1420],...]}}

Each entry is [type, start, end, video length], in seconds. AniSkip's times belong to a video of one
length, so an episode can have several entries of one type, the best supported first. Entries from
data/skip-times/overrides.json have a fifth value, 1: the app puts those above every other source. In
a fix, length 0 means "any length", and an end of 0 means "this episode has none".

The script refuses to write anything when a download looks wrong, so a bad day upstream never replaces
a good copy. Exit codes: 0 written, 1 bad input, 2 sanity check failed.

Usage:
  build-skip-times.py --aniskip FILE --ids FILE --overrides FILE --out FILE
                      [--previous FILE] [--allow-shrink]
  build-skip-times.py --check-overrides FILE
"""

import argparse
import csv
import json
import math
import re
import sys
from collections import defaultdict
from pathlib import Path

HEADER = {
    "format": "anivio-skip-times",
    "version": 1,
    "license": "ODbL-1.0",
    "credit": "Skip times from AniSkip (https://aniskip.com), available under the ODbL 1.0.",
}
COLUMNS = {"anime_id", "episode_number", "skip_type", "votes", "start_time", "end_time", "episode_length", "submit_date"}

# One button per kind; "mixed" is an opening or ending with story playing under it.
KINDS = {"op": "op", "mixed-op": "op", "ed": "ed", "mixed-ed": "ed", "recap": "recap"}
KIND_ORDER = ("op", "ed", "recap")
MIN_SECONDS = 5
MAX_SECONDS = {"op": 300, "ed": 300, "recap": 900}
# An "ending" before this point is an opening filed under the wrong name. It would also bring up the
# next-episode card in the middle of the episode.
EARLIEST_ENDING = 0.5

# Submissions whose videos differ by no more than this describe the same video.
SAME_LENGTH = 2.0
# Submissions that start and end this close to each other agree.
AGREES = 3.0

# On 23 Dec 2026 the export had 77,925 rows for 34,157 episodes, and Fribb's list 40,000 rows.
MIN_EPISODES = 20_000
MIN_ID_ROWS = 20_000
MAX_UNREADABLE = 0.05
MAX_SHRINK = 0.10

OVERRIDE_TIMES = {"opening": "op", "ending": "ed", "recap": "recap"}
OVERRIDE_FIELDS = {"note", "mal_id", "anilist_id", "episode", "length"} | set(OVERRIDE_TIMES)
CLOCK = re.compile(r"(?:(\d+):)?(\d+):(\d{2}(?:\.\d+)?)")


class InputError(Exception):
    pass


class SanityError(Exception):
    pass


def is_id(value):
    return isinstance(value, int) and not isinstance(value, bool) and value > 0


def seconds(value):
    """Seconds from 95, 95.5, "1:35" or "1:01:35", or None when it is none of those."""
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        return float(value) if math.isfinite(value) and value >= 0 else None
    match = CLOCK.fullmatch(value) if isinstance(value, str) else None
    if not match or float(match[3]) >= 60 or (match[1] and int(match[2]) >= 60):
        return None
    return int(match[1] or 0) * 3600 + int(match[2]) * 60 + float(match[3])


def number(value):
    """One decimal is plenty for a skip button, and whole numbers need none."""
    rounded = round(value, 1)
    return int(rounded) if rounded == int(rounded) else rounded


def read_rows(lines):
    """The usable submissions as {(mal id, episode): {kind: [submission, ...]}}, and how many rows
    could not be read. Rows voted down, and times that can't be real, are left out."""
    reader = csv.DictReader(lines)
    if not COLUMNS <= set(reader.fieldnames or ()):
        raise SanityError(f"AniSkip's file lacks the column(s) {', '.join(sorted(COLUMNS - set(reader.fieldnames or ())))}")
    episodes = defaultdict(lambda: defaultdict(list))
    total = unreadable = 0
    for row in reader:
        total += 1
        try:
            anime, episode = int(row["anime_id"]), float(row["episode_number"])
            votes = int(row["votes"])
            start, end, length = (float(row[key]) for key in ("start_time", "end_time", "episode_length"))
        except (TypeError, ValueError):
            unreadable += 1
            continue
        kind = KINDS.get(row["skip_type"])
        if kind is None or anime <= 0 or votes < 0:
            continue
        # Recap episodes such as 24.5 have no number in the app.
        if episode < 1 or episode != int(episode):
            continue
        if not all(map(math.isfinite, (start, end, length))) or start < 0 or end > length + SAME_LENGTH:
            continue
        if not MIN_SECONDS <= end - start <= MAX_SECONDS[kind]:
            continue
        if kind == "ed" and start < length * EARLIEST_ENDING:
            continue
        episodes[(anime, int(episode))][kind].append({
            "type": row["skip_type"], "start": start, "end": min(end, length), "length": length,
            "votes": votes, "date": row["submit_date"] or "",
        })
    if not total or unreadable > total * MAX_UNREADABLE:
        raise SanityError(f"{unreadable} of the {total} rows in AniSkip's file could not be read")
    return episodes


def best_times(submissions):
    """One entry for each video length, best supported first: the submission that most others agree
    with, then the most votes, then the newest."""
    groups = []
    for submission in sorted(submissions, key=lambda s: (s["length"], s["start"], s["end"])):
        if groups and submission["length"] - groups[-1][0]["length"] <= SAME_LENGTH:
            groups[-1].append(submission)
        else:
            groups.append([submission])
    chosen = []
    for group in groups:
        def rank(one, group=group):
            support = sum(
                abs(one["start"] - other["start"]) <= AGREES and abs(one["end"] - other["end"]) <= AGREES
                for other in group
            )
            return support, one["votes"], one["date"], -one["start"]
        best = max(group, key=rank)
        chosen.append((rank(best), best))
    chosen.sort(key=lambda item: item[0], reverse=True)
    return [
        [best["type"], number(best["start"]), number(best["end"]), round(best["length"])] for _, best in chosen
    ]


def override_episodes(value):
    """[5] for 5, [1, 2, 3] for [1, 3], or None when it is neither."""
    if is_id(value):
        return [value]
    if isinstance(value, list) and len(value) == 2 and all(map(is_id, value)) and value[0] <= value[1] <= value[0] + 2_000:
        return list(range(value[0], value[1] + 1))
    return None


def validate_overrides(document):
    """Returns the fixes, or raises InputError listing every problem found."""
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
        ids = [(field, entry[field]) for field in ("mal_id", "anilist_id") if entry.get(field) is not None]
        if not ids:
            errors.append(f'{where}: needs "mal_id" or "anilist_id" to say which anime it is')
        for field, value in ids:
            if not is_id(value):
                errors.append(f'{where}: "{field}" must be a positive whole number')
        episodes = override_episodes(entry.get("episode"))
        if episodes is None:
            errors.append(f'{where}: "episode" must be a number such as 5, or a first and last episode such as [1, 12]')
        length = entry.get("length")
        if length is not None and not seconds(length):
            errors.append(f'{where}: "length" must look like "23:40"')
        times = [name for name in OVERRIDE_TIMES if name in entry]
        if not times:
            errors.append(f'{where}: needs at least one of {", ".join(OVERRIDE_TIMES)}')
        for name in times:
            if entry[name] is None:
                continue
            pair = entry[name] if isinstance(entry[name], list) and len(entry[name]) == 2 else [None, None]
            start, end = map(seconds, pair)
            if start is None or end is None:
                errors.append(f'{where}: "{name}" must look like ["1:07", "2:37"], or null for none')
            elif end <= start:
                errors.append(f'{where}: "{name}" must end after it starts')
            elif length is not None and seconds(length) and end > seconds(length):
                errors.append(f'{where}: "{name}" ends after the video does')
        for field, value in ids:
            for name in times:
                for episode in episodes or []:
                    key = (field, str(value), episode, name)
                    if key in seen:
                        errors.append(f"{where}: the {name} of episode {episode} is already fixed by entry {seen[key] + 1}")
                        break
                    seen[key] = index
    if errors:
        raise InputError("\n".join(errors))
    return document["entries"]


def read_ids(rows):
    """Fribb's rows by MAL id. The app looks an anime up by its AniList, MAL or Kitsu id."""
    if not isinstance(rows, list) or len(rows) < MIN_ID_ROWS:
        raise SanityError("Fribb's file is not a list or is far shorter than usual")
    return {row["mal_id"]: row for row in rows if isinstance(row, dict) and is_id(row.get("mal_id"))}


def apply_overrides(anime, overrides, ids):
    """Fixes win: a fix takes the place of all of AniSkip's times for that button in that episode."""
    mal_by_anilist = {}
    for mal, row in ids.items():
        if is_id(row.get("anilist_id")):
            mal_by_anilist.setdefault(row["anilist_id"], mal)
    for entry in overrides:
        mal, anilist = entry.get("mal_id"), entry.get("anilist_id")
        if mal is None:
            mal = mal_by_anilist.get(anilist)
        key = ("mal", mal) if mal is not None else ("anilist", anilist)
        row = anime.setdefault(key, {"mal": mal, "episodes": {}})
        if anilist is not None:
            row["anilist"] = anilist
        length = round(seconds(entry.get("length")) or 0) if entry.get("length") is not None else 0
        for name, kind in OVERRIDE_TIMES.items():
            if name not in entry:
                continue
            start, end = map(seconds, entry[name]) if entry[name] is not None else (0, 0)
            fix = [kind, number(start), number(end), length if entry[name] is not None else 0, 1]
            for episode in override_episodes(entry["episode"]):
                kept = [times for times in row["episodes"].get(episode, []) if KINDS[times[0]] != kind]
                row["episodes"][episode] = [fix] + kept


def build(lines, id_rows, overrides, previous=None, allow_shrink=False):
    ids = read_ids(id_rows)
    submissions = read_rows(lines)
    if len(submissions) < MIN_EPISODES:
        raise SanityError(f"AniSkip's file covers only {len(submissions)} episodes, far fewer than usual")
    anime = {}
    for (mal, episode), kinds in submissions.items():
        row = anime.setdefault(("mal", mal), {"mal": mal, "episodes": {}})
        row["episodes"][episode] = [times for kind in KIND_ORDER for times in best_times(kinds.get(kind, []))]
    apply_overrides(anime, overrides, ids)
    if previous and not allow_shrink:
        before, now = count_episodes(previous), sum(len(row["episodes"]) for row in anime.values())
        if now < before * (1 - MAX_SHRINK):
            raise SanityError(
                f"it would cover {now} episodes, down from {before}; "
                "run the workflow by hand with allow_shrink if that is expected"
            )
    rows = []
    for row in anime.values():
        known = ids.get(row["mal"], {})
        line = {
            "mal": row["mal"],
            "anilist": row.get("anilist") or known.get("anilist_id"),
            "kitsu": known.get("kitsu_id"),
            "episodes": {str(episode): row["episodes"][episode] for episode in sorted(row["episodes"])},
        }
        rows.append({key: value for key, value in line.items() if value is not None})
    rows.sort(key=lambda row: ("mal" not in row, row.get("mal") or row["anilist"]))
    return rows


def count_episodes(text):
    """How many episodes a published copy covers; 0 when it can't be read."""
    try:
        return sum(len(json.loads(line)["episodes"]) for line in text.splitlines()[1:])
    except (ValueError, KeyError, TypeError):
        return 0


def to_text(rows):
    return "".join(json.dumps(row, separators=(",", ":")) + "\n" for row in [HEADER] + rows)


def load_json(path, what):
    try:
        return json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        raise InputError(f"{what} ({path}) could not be read: {error}") from error


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--aniskip")
    parser.add_argument("--ids")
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
        if not (args.aniskip and args.ids and args.overrides and args.out):
            parser.error("--aniskip, --ids, --overrides and --out are required")
        overrides = validate_overrides(load_json(args.overrides, "Overrides"))
        id_rows = load_json(args.ids, "Fribb's file")
        try:
            lines = Path(args.aniskip).read_text(encoding="utf-8").splitlines()
        except (OSError, ValueError) as error:
            raise InputError(f"AniSkip's file ({args.aniskip}) could not be read: {error}") from error
        previous = None
        if args.previous and Path(args.previous).is_file():
            previous = Path(args.previous).read_text(encoding="utf-8", errors="replace")
        rows = build(lines, id_rows, overrides, previous, args.allow_shrink)
    except InputError as error:
        print(f"::error::{error}".replace("\n", "%0A"), file=sys.stderr)
        return 1
    except SanityError as error:
        print(f"::error::Not updating the list: {error}", file=sys.stderr)
        return 2
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(to_text(rows), encoding="utf-8")
    episodes = sum(len(row["episodes"]) for row in rows)
    print(f"Wrote {len(rows)} anime and {episodes} episodes ({out.stat().st_size} bytes) with {len(overrides)} fix(es) to {out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
