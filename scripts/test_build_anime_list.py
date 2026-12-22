import importlib.util
import json
import tempfile
import unittest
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
    def run_main(self, upstream, overrides, previous=None):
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

    def test_checked_in_overrides_file_is_valid(self):
        path = Path(__file__).resolve().parent.parent / "data" / "anime-lists" / "overrides.json"
        self.assertEqual(0, anime_list.main(["--check-overrides", str(path)]))


if __name__ == "__main__":
    unittest.main()
