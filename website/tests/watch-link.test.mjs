import { test } from "node:test";
import assert from "node:assert/strict";
import { parseWatchLink, watchAppUrl } from "../src/watch-link.mjs";

test("shared episode links open the same episode in the app", () => {
  const link = parseWatchLink(
    "?type=series&id=anilist%3A21&season=1&episode=5&title=Frieren%3A%20Beyond%20Journey%27s%20End",
  );
  assert.deepEqual(link, {
    type: "series",
    id: "anilist:21",
    season: 1,
    episode: 5,
    title: "Frieren: Beyond Journey's End",
  });
  assert.equal(
    watchAppUrl(link),
    "anivio://meta?type=series&id=anilist%3A21&season=1&episode=5",
  );
});

test("title links, short episode keys and other catalogue types", () => {
  assert.equal(
    watchAppUrl(parseWatchLink("?type=movie&id=tt0111161")),
    "anivio://meta?type=movie&id=tt0111161",
  );
  assert.deepEqual(parseWatchLink("?id=anilist:21&ep=7"), {
    type: "series",
    id: "anilist:21",
    season: undefined,
    episode: 7,
    title: undefined,
  });
  assert.equal(parseWatchLink("?type=tv&id=tt0944947").type, "series");
  assert.equal(parseWatchLink("?type=manga&id=mangadex:abc").type, "manga");
  // Unknown words pass through as catalogue types; prototype keys are never aliases.
  assert.equal(parseWatchLink("?type=constructor&id=tt0944947").type, "constructor");
  assert.equal(parseWatchLink("?type=__proto__&id=tt0944947"), undefined);
  // A movie has no episodes, so an episode on a movie link is dropped.
  assert.equal(
    watchAppUrl(parseWatchLink("?type=movie&id=tt0111161&season=1&episode=2")),
    "anivio://meta?type=movie&id=tt0111161",
  );
});

test("links that name nothing openable are rejected or trimmed", () => {
  assert.equal(parseWatchLink(""), undefined);
  assert.equal(parseWatchLink("?type=series"), undefined);
  assert.equal(parseWatchLink("?id=anilist:21"), undefined);
  assert.equal(parseWatchLink("?type=..%2Fseries&id=tt0944947"), undefined);
  assert.equal(parseWatchLink("?type=series&id=tt09%0A44947"), undefined);
  assert.equal(parseWatchLink(`?type=series&id=${"1".repeat(201)}`), undefined);
  const link = parseWatchLink("?type=series&id=tt0944947&season=2&episode=-3");
  assert.equal(link.episode, undefined);
  assert.equal(link.season, undefined);
  assert.equal(watchAppUrl(link), "anivio://meta?type=series&id=tt0944947");
  assert.equal(
    parseWatchLink(`?type=series&id=tt0944947&title=${"a".repeat(300)}`).title.length,
    200,
  );
  assert.equal(
    parseWatchLink("?type=series&id=tt0944947&title=One%E2%80%AE%20Piece%00").title,
    "One Piece",
  );
  assert.equal(parseWatchLink("?type=series&id=tt0944947&title=%E2%80%AE").title, undefined);
});
