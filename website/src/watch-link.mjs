// Shared title/episode links: https://anivio.eu.cc/watch?type=series&id=anilist%3A21&season=1&episode=5
// The app builds these (buildMetaShareUrl in AppUrlBridge.kt) and parses the same query keys, so
// keep both sides in step. Only the query is forwarded to the app; it is never trusted as HTML.
// A Map, not an object literal, so keys like "constructor" can't reach Object.prototype.
const mediaTypes = new Map([
  ["movie", "movie"],
  ["movies", "movie"],
  ["film", "movie"],
  ["films", "movie"],
  ["series", "series"],
  ["show", "series"],
  ["shows", "series"],
  ["tv", "series"],
  ["tvshow", "series"],
  ["tvshows", "series"],
]);
const catalogueType = /^[A-Za-z][A-Za-z0-9_-]{0,23}$/;
const maxIdLength = 200;
const maxTitleLength = 200;

/** @param {URLSearchParams} params @param {...string} keys */
const text = (params, ...keys) => {
  for (const key of keys) {
    const value = params.get(key)?.trim();
    if (value) return value;
  }
  return "";
};
/** @param {string} value */
const linkNumber = (value) =>
  /^\d{1,6}$/.test(value) ? Number(value) : undefined;

/**
 * @typedef {{ type: string, id: string, season?: number, episode?: number, title?: string }} WatchLink
 */

/**
 * Reads a /watch query. Returns undefined when it names no openable title.
 * @param {string} search
 * @returns {WatchLink | undefined}
 */
export function parseWatchLink(search) {
  const params = new URLSearchParams(search);
  const id = text(params, "id");
  if (!id || id.length > maxIdLength || /[\s\p{Cc}]/u.test(id)) return undefined;
  let episode = linkNumber(text(params, "episode", "ep"));
  let season = episode === undefined ? undefined : linkNumber(text(params, "season"));
  const rawType = text(params, "type");
  const type =
    mediaTypes.get(rawType.toLowerCase()) ??
    (catalogueType.test(rawType) ? rawType : episode === undefined ? "" : "series");
  if (!type) return undefined;
  if (type === "movie") episode = season = undefined;
  // Shown as plain text; control and format characters (bidi overrides) are dropped so a
  // crafted link can't reorder or hide parts of the heading.
  const title = text(params, "title")
    .replace(/\s+/g, " ")
    .replace(/[\p{Cc}\p{Cf}]/gu, "")
    .trim()
    .slice(0, maxTitleLength);
  return { type, id, season, episode, title: title || undefined };
}

/**
 * The anivio:// link that opens a parsed /watch link in the app.
 * @param {WatchLink} link
 */
export function watchAppUrl({ type, id, season, episode }) {
  const query = new URLSearchParams({ type, id });
  if (episode !== undefined) {
    if (season !== undefined) query.set("season", String(season));
    query.set("episode", String(episode));
  }
  return `anivio://meta?${query}`;
}
