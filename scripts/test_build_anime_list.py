import contextlib
import importlib.util
import io
import json
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path

spec = importlib.util.spec_from_file_location("anime_list", Path(__file__).with_name("build-anime-list.py"))
anime_list = importlib.util.module_from_spec(spec)
spec.loader.exec_module(anime_list)

ICEBLADE_TWO = {
    "type": "TV", "anidb_id": 20065, "anilist_id": 212503, "anime-planet_id": "x", "imdb_id": ["tt25531288"],
    "kitsu_id": 50723, "mal_id": 64254, "themoviedb_id": {"tv": 200777}, "tvdb_id": 419502,
    "season": {"tvdb": 2, "tmdb": 2},
}


def filler(count, start=1_000_000):
    """Rows that pass the size checks: half useful, half not."""
    rows = []
    for n in range(count):
        row = {"type": "TV", "anilist_id": start + n, "mal_id": start + n}
        if n % 2 == 0:
            row.update({"tvdb_id": n + 1, "season": {"tvdb": 1}})
        rows.append(row)
    return rows


UPSTREAM = filler(anime_list.MIN_UPSTREAM_ROWS) + [ICEBLADE_TWO]


def anibridge(entries, padding=anime_list.MIN_ANIBRIDGE_ENTRIES):
    """An AniBridge file big enough to pass the size check, plus the given entries."""
    document = {"$meta": {"schema_version": "3.0.3", "generated_on": "2026-12-21T08:28:59Z"}}
    for n in range(padding):
        document[f"anilist:{5_000_000 + n}"] = {f"tvdb_show:{5_000_000 + n}:s1": {"1-12": "1-12"}}
    document.update(entries)
    return document


def fill(row, targets, others=(), overrides=()):
    """What becomes of one Fribb row when AniBridge has these targets for its AniList id."""
    index = {("anilist_id", row["anilist_id"]): anime_list.anibridge_links(targets)}
    rows, _ = anime_list.fill_gaps([row, *others], index, overrides)
    return rows[0]


def find(rows, anilist_id=None, mal_id=None):
    for row in rows:
        if anilist_id is not None and row.get("anilist_id") == anilist_id:
            return row
        if anilist_id is None and row.get("mal_id") == mal_id:
            return row
    return None


class TrimTest(unittest.TestCase):
    def test_keeps_only_the_fields_the_app_reads(self):
        rows = anime_list.build(UPSTREAM, [])
        self.assertEqual(
            {"type": "TV", "anilist_id": 212503, "mal_id": 64254, "kitsu_id": 50723, "tvdb_id": 419502,
             "themoviedb_id": {"tv": 200777}, "season": {"tvdb": 2, "tmdb": 2}},
            find(rows, 212503),
        )

    def test_drops_rows_with_nothing_to_link(self):
        rows = anime_list.build(UPSTREAM + [{"anilist_id": 5, "kitsu_id": 9}, {"tvdb_id": 3}], [])
        self.assertIsNone(find(rows, 5))
        self.assertTrue(all(anime_list.is_useful(row) for row in rows))

    def test_keeps_mal_only_rows_and_episode_offsets(self):
        mal_only = {"type": "OVA", "mal_id": 77, "tvdb_id": 1, "season": {"tvdb": 0}, "episode_offset": {"tvdb": 2}}
        rows = anime_list.build(UPSTREAM + [mal_only], [])
        self.assertEqual(mal_only, find(rows, mal_id=77))

    def test_output_is_sorted_and_stable(self):
        first = anime_list.build(list(reversed(UPSTREAM)), [])
        second = anime_list.build(UPSTREAM, [])
        self.assertEqual(first, second)


class OverridesTest(unittest.TestCase):
    def test_fix_wins_over_fribb_field_by_field(self):
        fix = {"anilist_id": 212503, "season": {"tvdb": 3, "tmdb": 2}, "note": "moved"}
        row = find(anime_list.build(UPSTREAM, [fix]), 212503)
        self.assertEqual({"tvdb": 3, "tmdb": 2}, row["season"])
        self.assertEqual(419502, row["tvdb_id"])
        self.assertNotIn("note", row)

    def test_null_clears_a_field_and_remove_drops_the_row(self):
        rows = anime_list.build(UPSTREAM, [{"anilist_id": 212503, "themoviedb_id": None}])
        self.assertNotIn("themoviedb_id", find(rows, 212503))
        rows = anime_list.build(UPSTREAM, [{"anilist_id": 212503, "remove": True}])
        self.assertIsNone(find(rows, 212503))

    def test_fix_for_an_anime_fribb_lacks_is_added(self):
        new = {"anilist_id": 999, "tvdb_id": 5, "season": {"tvdb": 1}}
        self.assertEqual(new, find(anime_list.build(UPSTREAM, [new]), 999))

    def test_added_row_without_links_is_not_published(self):
        self.assertIsNone(find(anime_list.build(UPSTREAM, [{"anilist_id": 999, "kitsu_id": 4}]), 999))

    def test_fix_by_anilist_id_reaches_a_mal_only_row_with_the_same_mal_id(self):
        mal_only = {"mal_id": 77, "tvdb_id": 1, "season": {"tvdb": 1}}
        rows = anime_list.build(UPSTREAM + [mal_only], [{"anilist_id": 5005, "mal_id": 77}])
        self.assertEqual(77, find(rows, 5005)["mal_id"])
        self.assertEqual(1, sum(1 for row in rows if row.get("mal_id") == 77))

    def test_valid_file_passes(self):
        document = {"entries": [
            {"note": "x", "anilist_id": 1, "tvdb_id": 2, "themoviedb_id": {"movie": [3]},
             "season": {"tvdb": 0}, "episode_offset": {"tmdb": 12}, "type": "MOVIE"},
            {"mal_id": 9, "remove": True},
        ]}
        self.assertEqual(2, len(anime_list.validate_overrides(document)))

    def test_every_mistake_is_named(self):
        document = {"entries": [
            {"tvdb_id": 2},
            {"anilist_id": -1, "seasons": {"tvdb": 2}},
            {"anilist_id": 3, "season": {"tvdb": "2"}, "themoviedb_id": {"tv": "200777"}},
            {"anilist_id": 4, "remove": False, "type": "SHOW"},
            {"anilist_id": 5}, {"anilist_id": 5},
        ]}
        with self.assertRaises(anime_list.InputError) as raised:
            anime_list.validate_overrides(document)
        message = str(raised.exception)
        for expected in (
            'entry 1: needs "anilist_id" or "mal_id"',
            "entry 2: unknown field(s) seasons",
            'entry 2: "anilist_id" must be a positive whole number',
            'entry 3: "season.tvdb" must be a whole number',
            'entry 3: "themoviedb_id.tv" must be a positive whole number',
            'entry 4: "remove" can only be true',
            'entry 4: "type" must be one of',
            "entry 6: anilist_id 5 is already fixed by entry 5",
        ):
            self.assertIn(expected, message)

    def test_wrong_shape_is_rejected(self):
        for document in ([], {"entries": {}}, {}):
            with self.assertRaises(anime_list.InputError):
                anime_list.validate_overrides(document)


class EpisodeShiftTest(unittest.TestCase):
    def test_one_plain_run(self):
        for episodes, shift in (
            ({"1-12": "1-12"}, 0), ({"1-12": "13-24"}, 12), ({"1": "3"}, 2), ({"1-": "1-"}, 0), ({"1-": "14-"}, 13),
        ):
            self.assertEqual(shift, anime_list.episode_shift(episodes), episodes)

    def test_anything_one_season_and_offset_cannot_describe(self):
        for episodes in (
            {}, None, {"1-8": "1-8", "10-17": "9-16"}, {"2-13": "1-12"}, {"1-12": "1-13"}, {"1-12": "1-6,8-13"},
            {"1-51": "1-102|-2"}, {"1-3": "1|3"}, {"1-12": "1-"}, {"1-": "1-12"}, {"1": "1-4"}, {"1-12": "0-11"}, {"x": "1"},
        ):
            self.assertIsNone(anime_list.episode_shift(episodes), episodes)


class AniBridgeTest(unittest.TestCase):
    EMPTY = {"type": "TV", "anilist_id": 10, "mal_id": 20}

    def test_fills_ids_season_and_offset_for_both_sites(self):
        row = fill(self.EMPTY, {
            "mal:20": {"1-12": "1-12"}, "anidb:3:R": {"1-12": "1-12"},
            "tvdb_show:7:s2": {"1-12": "1-12"}, "tmdb_show:8:s1": {"1-12": "13-24"},
        })
        self.assertEqual({
            **self.EMPTY, "tvdb_id": 7, "themoviedb_id": {"tv": 8}, "season": {"tvdb": 2, "tmdb": 1},
            "episode_offset": {"tmdb": 12},
        }, row)

    def test_fills_only_the_site_fribb_lacks(self):
        half = {**self.EMPTY, "tvdb_id": 7, "season": {"tvdb": 2}, "episode_offset": {"tvdb": 12}}
        row = fill(half, {"tvdb_show:7:s2": {"1-12": "13-24"}, "tmdb_show:8:s2": {"1-12": "1-12"}})
        self.assertEqual({**half, "themoviedb_id": {"tv": 8}, "season": {"tvdb": 2, "tmdb": 2}}, row)

    def test_fills_a_season_fribb_left_out_for_the_same_show(self):
        row = fill({**self.EMPTY, "themoviedb_id": {"tv": 8}}, {"tmdb_show:8:s1": {"1-100": "1-100"}})
        self.assertEqual({"tmdb": 1}, row["season"])

    def test_nothing_is_used_when_the_two_lists_disagree(self):
        extra = {"tmdb_show:8:s2": {"1-12": "1-12"}}
        base = {**self.EMPTY, "tvdb_id": 7, "season": {"tvdb": 2}}
        for row, targets in (
            (base, {"tvdb_show:9:s2": {"1-12": "1-12"}}),
            (base, {"tvdb_show:7:s1": {"1-12": "1-12"}}),
            (base, {"tvdb_show:7:s2": {"1-12": "13-24"}}),
            (base, {"mal:21": {"1-12": "1-12"}}),
            ({**base, "season": {"tvdb": 0}}, {"tvdb_show:7:s2": {"1-12": "1-12"}}),
            ({**self.EMPTY, "tvdb_id": 7, "episode_offset": {"tvdb": 277}}, {"tvdb_show:7:s8": {"1-12": "1-12"}}),
        ):
            self.assertEqual(row, fill(row, {**extra, **targets}), targets)

    def test_specials_and_entries_spread_over_seasons_are_not_used(self):
        self.assertEqual(self.EMPTY, fill(self.EMPTY, {"tvdb_show:7:s0": {"1-2": "1-2"}}))
        self.assertEqual(self.EMPTY, fill(self.EMPTY, {
            "tvdb_show:7:s1": {"1-12": "1-12"}, "tvdb_show:7:s2": {"13-24": "1-12"},
        }))

    def test_a_spot_another_anime_holds_is_left_alone(self):
        targets = {"tvdb_show:7:s1": {"1-12": "1-12"}}
        season_one = {"type": "TV", "anilist_id": 11, "mal_id": 21, "tvdb_id": 7, "season": {"tvdb": 1}}
        self.assertEqual(self.EMPTY, fill(self.EMPTY, targets, [season_one]))
        # The same anime listed twice by Fribb is not another anime.
        twin = {"type": "TV", "mal_id": 20, "tvdb_id": 7, "season": {"tvdb": 1}}
        self.assertEqual(7, fill({"type": "TV", "anilist_id": 10}, {**targets, "mal:20": {"1": "1"}}, [twin])["tvdb_id"])

    def test_two_gaps_never_get_the_same_spot(self):
        links = anime_list.anibridge_links({"tvdb_show:7:s1": {"1-12": "1-12"}})
        rows, changed = anime_list.fill_gaps(
            [self.EMPTY, {"anilist_id": 11, "mal_id": 21}], {("anilist_id", 10): links, ("anilist_id", 11): links},
        )
        self.assertEqual([("anilist_id", 10)], changed)
        self.assertNotIn("tvdb_id", rows[1])

    def test_films_get_a_film_id_only(self):
        targets = {"tmdb_movie:9": {"1": "1"}, "tvdb_show:7:s1": {"1": "1"}}
        film = {"type": "MOVIE", "anilist_id": 10}
        self.assertEqual({**film, "themoviedb_id": {"movie": [9]}}, fill(film, targets))
        under_series = {**film, "themoviedb_id": {"tv": 5}, "season": {"tmdb": 0}}
        self.assertEqual({**under_series, "themoviedb_id": {"tv": 5, "movie": [9]}}, fill(under_series, targets))
        known = {**film, "themoviedb_id": {"movie": [3]}}
        self.assertEqual(known, fill(known, targets))
        self.assertNotIn("themoviedb_id", fill(film, {"tmdb_movie:9": {"1": "1"}, "tmdb_movie:8": {"1": "1"}}))
        self.assertNotIn("themoviedb_id", fill(self.EMPTY, {"tmdb_movie:9": {"1": "1"}}))

    def test_a_fixed_or_removed_anime_gets_nothing(self):
        targets = {"tvdb_show:7:s2": {"1-12": "1-12"}, "mal:20": {"1-12": "1-12"}}
        for fix in ({"anilist_id": 10, "tvdb_id": 5}, {"mal_id": 20, "season": {"tvdb": 1}}, {"mal_id": 20, "remove": True}):
            self.assertEqual(self.EMPTY, fill(self.EMPTY, targets, overrides=[fix]), fix)
        self.assertEqual(7, fill(self.EMPTY, targets, overrides=[{"anilist_id": 10, "kitsu_id": 5}])["tvdb_id"])

    def test_a_site_known_only_by_anidb_id_is_used_for_the_same_anime(self):
        run = {"1-18": "1-18"}
        show = {"tvdb_show:7:s1": run}
        anidb = {"anilist:10": run, "tvdb_show:7:s1": run, "tmdb_show:8:s1": {"1-8": "1-8"}}

        def links(own=show, **entries):
            document = {"anilist:10": own, **{key.replace("_", ":"): value for key, value in entries.items()}}
            return anime_list.read_anibridge(anibridge(document)).get(("anilist_id", 10))

        self.assertEqual({"tvdb": (7, 1, 0), "tmdb": (8, 1, 0)}, links(anidb_3_R=anidb))
        only = {"tvdb": (7, 1, 0)}
        self.assertEqual(only, links(anidb_3_S=anidb), "specials")
        self.assertEqual(only, links(anidb_3_R={**anidb, "anilist:11": run}), "two seasons in one AniDB entry")
        self.assertEqual(only, links(anidb_3_R={**anidb, "anilist:10": {"13-24": "1-12"}}), "part of an entry")
        self.assertEqual(only, links(anidb_3_R=anidb, anidb_4_R=anidb), "two AniDB entries")
        # What AniBridge says about the AniList entry itself stands, also when it can't be used.
        split = {**show, "tmdb_show:9:s1": {"1-9": "1-9"}, "tmdb_show:9:s2": {"10-18": "1-9"}}
        self.assertEqual(only, links(own=split, anidb_3_R=anidb))

    def test_build_adds_gaps_and_fixes_still_win(self):
        gap = {"type": "TV", "anilist_id": 10, "mal_id": 20, "kitsu_id": 30}
        document = anibridge({
            "anilist:10": {"tvdb_show:7:s2": {"1-12": "1-12"}},
            "anilist:12": {"tvdb_show:900000:s1": {"1-12": "1-12"}, "mal:22": {"1-12": "1-12"}},
            "mal:23": {"tvdb_show:6:s1": {"1-12": "1-12"}},
            "anilist:212503": {"tvdb_show:1:s1": {"1-12": "1-12"}},
        })
        upstream = UPSTREAM + [gap, {"type": "OVA", "mal_id": 23}]
        with contextlib.redirect_stdout(io.StringIO()) as output:
            rows = anime_list.build(upstream, [], anibridge=document)
            fixed = anime_list.build(upstream, [{"anilist_id": 10, "tvdb_id": 5, "season": {"tvdb": 1}}], anibridge=document)
            removed = anime_list.build(upstream, [{"anilist_id": 10, "remove": True}], anibridge=document)
        self.assertIn("AniBridge filled", output.getvalue())
        self.assertEqual({**gap, "tvdb_id": 7, "season": {"tvdb": 2}}, find(rows, 10))
        self.assertEqual({"anilist_id": 12, "mal_id": 22, "tvdb_id": 900000, "season": {"tvdb": 1}}, find(rows, 12))
        self.assertEqual(6, find(rows, mal_id=23)["tvdb_id"])
        self.assertEqual(419502, find(rows, 212503)["tvdb_id"])
        self.assertEqual({"anilist_id": 10, "tvdb_id": 5, "season": {"tvdb": 1}}, find(fixed, 10))
        self.assertIsNone(find(removed, 10))
        without = {anime_list.row_key(row): row for row in anime_list.build(upstream, [])}
        merged = {anime_list.row_key(row): row for row in rows}
        self.assertEqual(without, {key: merged[key] for key in without})

    def test_refuses_a_broken_or_shrunken_file(self):
        for document in ([], {}, {"error": "x"}, anibridge({}, padding=100)):
            with self.assertRaises(anime_list.SanityError):
                anime_list.build(UPSTREAM, [], anibridge=document)

    def test_warns_when_the_file_is_old(self):
        document = anibridge({}, padding=0)
        self.assertIsNone(anime_list.anibridge_warning(document, datetime(2026, 12, 22, tzinfo=timezone.utc)))
        self.assertIn("days old", anime_list.anibridge_warning(document, datetime(2027, 3, 1, tzinfo=timezone.utc)))
        self.assertIn("doesn't say", anime_list.anibridge_warning({}))


class SanityTest(unittest.TestCase):
    def test_refuses_a_file_that_is_not_a_list(self):
        with self.assertRaises(anime_list.SanityError):
            anime_list.build({"error": "rate limited"}, [])

    def test_refuses_a_small_file(self):
        with self.assertRaises(anime_list.SanityError):
            anime_list.build(UPSTREAM[:1000], [])

    def test_refuses_a_big_drop_unless_allowed(self):
        previous = anime_list.build(UPSTREAM, [])
        # Same number of rows, but a quarter of them lose their links.
        shrunk = [
            {k: v for k, v in row.items() if k != "tvdb_id"} if row.get("anilist_id", 0) % 4 == 0 else row
            for row in UPSTREAM
        ]
        with self.assertRaises(anime_list.SanityError):
            anime_list.build(shrunk, [], previous=previous)
        self.assertTrue(anime_list.build(shrunk, [], previous=previous, allow_shrink=True))


class CommandLineTest(unittest.TestCase):
    def run_main(self, upstream, overrides, previous=None, bridge=None):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            (tmp / "up.json").write_text(json.dumps(upstream))
            (tmp / "fix.json").write_text(json.dumps(overrides))
            args = ["--upstream", str(tmp / "up.json"), "--overrides", str(tmp / "fix.json"), "--out", str(tmp / "out.json")]
            out = tmp / "out.json"
            out.write_text("GOOD COPY")
            if previous is not None:
                (tmp / "prev.json").write_text(json.dumps(previous))
                args += ["--previous", str(tmp / "prev.json")]
            if bridge is not None:
                (tmp / "bridge.json").write_text(json.dumps(bridge))
                args += ["--anibridge", str(tmp / "bridge.json")]
            code = anime_list.main(args)
            return code, out.read_text()

    def test_writes_compact_json(self):
        code, text = self.run_main(UPSTREAM, {"entries": []})
        self.assertEqual(0, code)
        self.assertIsNotNone(find(json.loads(text), 212503))

    def test_bad_fix_file_leaves_the_copy_untouched(self):
        code, text = self.run_main(UPSTREAM, {"entries": [{"tvdb_id": 1}]})
        self.assertEqual(1, code)
        self.assertEqual("GOOD COPY", text)

    def test_bad_upstream_leaves_the_copy_untouched(self):
        code, text = self.run_main([{"anilist_id": 1}], {"entries": []})
        self.assertEqual(2, code)
        self.assertEqual("GOOD COPY", text)

    def test_bad_anibridge_file_leaves_the_copy_untouched(self):
        code, text = self.run_main(UPSTREAM, {"entries": []}, bridge={"error": "gone"})
        self.assertEqual(2, code)
        self.assertEqual("GOOD COPY", text)

    def test_checked_in_overrides_file_is_valid(self):
        path = Path(__file__).resolve().parent.parent / "data" / "anime-lists" / "overrides.json"
        self.assertEqual(0, anime_list.main(["--check-overrides", str(path)]))


if __name__ == "__main__":
    unittest.main()
