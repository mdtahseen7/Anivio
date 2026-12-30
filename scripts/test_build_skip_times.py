import contextlib
import importlib.util
import io
import json
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("skip_times", Path(__file__).with_name("build-skip-times.py"))
skip_times = importlib.util.module_from_spec(spec)
spec.loader.exec_module(skip_times)

COLUMNS = "anime_id,episode_number,provider_name,skip_type,votes,start_time,end_time,episode_length,submit_date"
IDS = [{"mal_id": 5_000_000 + n, "anilist_id": 5_000_000 + n} for n in range(skip_times.MIN_ID_ROWS)] + [
    {"mal_id": 52991, "anilist_id": 154587, "kitsu_id": 46474},
]
# Enough other episodes to pass the size check.
PADDING = [f"{9_000_000 + n // 100},{n % 100 + 1},x,op,0,10,100,1420,2026-01-01" for n in range(skip_times.MIN_EPISODES)]


def row(kind="op", start=60, end=150, length=1420, votes=0, episode=1, anime=52991, date="2026-01-01"):
    return f"{anime},{episode},x,{kind},{votes},{start},{end},{length},{date}"


def build(*rows, fixes=(), **options):
    return skip_times.build([COLUMNS, *PADDING, *rows], IDS, skip_times.validate_overrides({"entries": list(fixes)}), **options)


def episode(rows, number=1, mal=52991):
    return next(r for r in rows if r.get("mal") == mal)["episodes"].get(str(number))


class ChoosingTimes(unittest.TestCase):
    def test_row_carries_the_ids_the_app_looks_up(self):
        found = next(r for r in build(row()) if r.get("mal") == 52991)
        self.assertEqual((found["anilist"], found["kitsu"]), (154587, 46474))
        self.assertEqual(found["episodes"], {"1": [["op", 60, 150, 1420]]})

    def test_the_time_most_people_agree_on_wins(self):
        rows = build(row(start=0, end=90, votes=5), row(start=60, end=150), row(start=61, end=151, length=1421))
        self.assertEqual(episode(rows), [["op", 60, 150, 1420]])

    def test_votes_then_date_break_a_tie(self):
        self.assertEqual(episode(build(row(start=0, end=90), row(votes=2))), [["op", 60, 150, 1420]])
        newer = row(start=300, end=390, date="2026-12-01")
        self.assertEqual(episode(build(row(), newer)), [["op", 300, 390, 1420]])

    def test_each_video_length_keeps_its_own_time_best_supported_first(self):
        rows = build(row(length=1440, start=80, end=170), row(), row(start=61, end=151))
        self.assertEqual([times[3] for times in episode(rows)], [1420, 1440])

    def test_openings_endings_and_recaps_are_kept_apart(self):
        rows = build(row("recap", 0, 30), row("mixed-ed", 1300, 1390), row("op"))
        self.assertEqual([times[0] for times in episode(rows)], ["op", "mixed-ed", "recap"])

    def test_impossible_and_voted_down_rows_are_left_out(self):
        bad = [
            row(votes=-1), row(start=60, end=62), row(start=0, end=900), row(start=1400, end=1500),
            row("ed", 90, 180), row(episode="24.5"), row(episode=0), row("preview"), row(start="nan"),
        ]
        self.assertFalse(any(r.get("mal") == 52991 for r in build(*bad)))


class Fixes(unittest.TestCase):
    def test_fix_replaces_that_button_only(self):
        rows = build(row(), row("ed", 1300, 1390), fixes=[{"mal_id": 52991, "episode": 1, "opening": ["1:07", "2:37.5"]}])
        self.assertEqual(episode(rows), [["op", 67, 157.5, 0, 1], ["ed", 1300, 1390, 1420]])

    def test_null_means_no_button(self):
        rows = build(row(), fixes=[{"mal_id": 52991, "episode": 1, "opening": None}])
        self.assertEqual(episode(rows), [["op", 0, 0, 0, 1]])

    def test_a_range_by_anilist_id_finds_the_anime(self):
        fix = {"anilist_id": 154587, "episode": [1, 3], "ending": ["21:50", "23:20"], "length": "23:40"}
        rows = build(row(), fixes=[fix])
        self.assertEqual(episode(rows, 3), [["ed", 1310, 1400, 1420, 1]])
        self.assertEqual(len(episode(rows, 1)), 2)

    def test_an_anime_aniskip_does_not_have_is_added(self):
        rows = build(fixes=[{"anilist_id": 777, "episode": 2, "opening": [0, 90]}])
        self.assertEqual(rows[-1], {"anilist": 777, "episodes": {"2": [["op", 0, 90, 0, 1]]}})

    def test_mistakes_are_named(self):
        cases = {
            "needs \"mal_id\"": {"episode": 1, "opening": [0, 90]},
            "\"episode\" must be": {"mal_id": 1, "opening": [0, 90]},
            "must look like [": {"mal_id": 1, "episode": 1, "opening": ["1:75", "2:00"]},
            "must end after": {"mal_id": 1, "episode": 1, "opening": ["2:00", "1:00"]},
            "after the video": {"mal_id": 1, "episode": 1, "opening": ["2:00", "3:00"], "length": "2:30"},
            "at least one of": {"mal_id": 1, "episode": 1},
            "unknown field": {"mal_id": 1, "episode": 1, "intro": [0, 90]},
        }
        for message, entry in cases.items():
            with self.subTest(message), self.assertRaisesRegex(skip_times.InputError, message.replace("[", r"\[")):
                skip_times.validate_overrides({"entries": [entry]})

    def test_the_same_button_can_only_be_fixed_once(self):
        fixes = [{"mal_id": 1, "episode": [1, 5], "opening": None}, {"mal_id": 1, "episode": 3, "opening": [0, 90]}]
        with self.assertRaisesRegex(skip_times.InputError, "already fixed by entry 1"):
            skip_times.validate_overrides({"entries": fixes})


class SafetyChecks(unittest.TestCase):
    def test_a_short_or_changed_download_is_refused(self):
        with self.assertRaises(skip_times.SanityError):
            skip_times.build([COLUMNS, row()], IDS, [])
        with self.assertRaises(skip_times.SanityError):
            skip_times.build(["<html>", "oops"], IDS, [])
        with self.assertRaises(skip_times.SanityError):
            skip_times.build([COLUMNS, *PADDING], [], [])

    def test_losing_many_episodes_needs_allow_shrink(self):
        big = skip_times.to_text([{"mal": 1, "episodes": {str(n): [] for n in range(40_000)}}])
        with self.assertRaisesRegex(skip_times.SanityError, "down from 40000"):
            build(previous=big)
        self.assertTrue(build(previous=big, allow_shrink=True))

    def test_nothing_is_written_when_the_check_fails(self):
        with tempfile.TemporaryDirectory() as folder:
            files = {name: Path(folder, name) for name in ("aniskip", "ids", "overrides", "out")}
            files["aniskip"].write_text(COLUMNS + "\n" + row(), encoding="utf-8")
            files["ids"].write_text(json.dumps(IDS), encoding="utf-8")
            files["overrides"].write_text('{"entries": []}', encoding="utf-8")
            arguments = [part for name, path in files.items() for part in (f"--{name}", str(path))]
            with contextlib.redirect_stderr(io.StringIO()):
                self.assertEqual(skip_times.main(arguments), 2)
            self.assertFalse(files["out"].exists())

    def test_every_line_is_json_and_the_first_describes_the_file(self):
        lines = skip_times.to_text(build(row())).splitlines()
        self.assertEqual(json.loads(lines[0])["format"], "anivio-skip-times")
        self.assertTrue(lines[1].startswith('{"mal":52991,"anilist":154587,"kitsu":46474,"episodes":{"1":'))
        self.assertEqual(len(lines), len([json.loads(line) for line in lines]))


if __name__ == "__main__":
    unittest.main()
