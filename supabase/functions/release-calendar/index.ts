import { createClient } from 'npm:@supabase/supabase-js@2';

const day = 86_400_000;
const cache = new Map<string, { expires: number; data: unknown }>();
const inFlight = new Map<string, Promise<unknown>>();
let retryAfter = 0;
const api = 'https://animeschedule.net/api/v3';
const posterBase = 'https://img.animeschedule.net/production/assets/public/img/';
const routePattern = /^[a-z0-9][a-z0-9-]{0,199}$/;

function json(status: number, data: unknown) {
  return Response.json(data, { status, headers: { 'Cache-Control': 'private, no-store' } });
}

function object(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : {};
}

function text(value: unknown, limit = 300): string | null {
  return typeof value === 'string' ? value.trim().slice(0, limit) || null : null;
}

function positiveInt(value: unknown): number | null {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0 ? value : null;
}

function externalId(value: unknown, site: 'anilist' | 'mal'): number | null {
  const link = text(value);
  if (!link) return positiveInt(value);
  const pattern = site === 'anilist'
    ? /^(?:(?:https?:\/\/)?(?:www\.)?anilist\.co\/anime\/)?(\d+)(?:[/?#].*)?$/i
    : /^(?:(?:https?:\/\/)?(?:www\.)?myanimelist\.net\/anime\/)?(\d+)(?:[/?#].*)?$/i;
  const number = link.match(pattern)?.[1];
  return number ? positiveInt(Number(number)) : null;
}

function ids(record: Record<string, unknown>) {
  const websites = object(record.websites);
  const aniListId = externalId(websites.aniList ?? record.aniList, 'anilist');
  const malId = externalId(websites.mal ?? record.mal, 'mal');
  return { aniListId, malId };
}

function utcWeek(epochMs: number) {
  const thursday = new Date(epochMs);
  thursday.setUTCHours(0, 0, 0, 0);
  thursday.setUTCDate(thursday.getUTCDate() + 4 - (thursday.getUTCDay() || 7));
  const year = thursday.getUTCFullYear();
  const week = Math.floor((thursday.getTime() - Date.UTC(year, 0, 1)) / (7 * day)) + 1;
  return { year, week };
}

async function upstream(path: string, token: string, ttl: number): Promise<unknown> {
  const cached = cache.get(path);
  if (cached && cached.expires > Date.now()) return cached.data;
  const active = inFlight.get(path);
  if (active) return active;
  if (retryAfter > Date.now()) throw new Error('rate_limited');

  const pending = (async () => {
    const response = await fetch(api + path, {
      headers: { Authorization: 'Bearer ' + token },
      signal: AbortSignal.timeout(8_000),
    });
    if (response.status === 429) {
      const reset = Number(response.headers.get('X-RateLimit-Reset')) * 1000;
      retryAfter = Math.max(Date.now() + 60_000, reset || 0);
      throw new Error('rate_limited');
    }
    if (response.status === 404 && path.startsWith('/anime/')) return null;
    if (!response.ok) throw new Error('upstream_unavailable');
    const data = await response.json();
    cache.set(path, { expires: Date.now() + ttl, data });
    if (cache.size > 480) cache.delete(cache.keys().next().value!);
    return data;
  })();
  inFlight.set(path, pending);
  try {
    return await pending;
  } finally {
    inFlight.delete(path);
  }
}

function timetableRow(value: unknown) {
  const item = object(value);
  const route = text(item.route, 200);
  const title = text(item.english) ?? text(item.title) ?? text(item.romaji);
  const episode = positiveInt(item.episodeNumber);
  const firstEpisode = positiveInt(item.subtractedEpisodeNumber);
  const rawDate = text(item.episodeDate, 40);
  const delayed = item.airingStatus === 'delayed-air' || String(item.status).toLowerCase() === 'delayed';
  const originalDate = delayed ? text(item.delayedFrom, 40) ?? rawDate : null;
  const proposedDate = delayed ? text(item.delayedUntil, 40) : rawDate;
  const plannedAtMs = originalDate && !originalDate.startsWith('0001-') ? Date.parse(originalDate) : NaN;
  const airAtMs = proposedDate && !proposedDate.startsWith('0001-') ? Date.parse(proposedDate) : NaN;
  const airType = text(item.airType, 8);
  const image = text(item.imageVersionRoute, 200);
  if (!route || !routePattern.test(route) || !title || !airType || !['raw', 'sub', 'dub'].includes(airType)) return null;
  if (item.donghua === true || (typeof item.lengthMin === 'number' && item.lengthMin > 0 && item.lengthMin < 15)) return null;
  const formats = Array.isArray(item.mediaTypes) ? item.mediaTypes.map(value => object(value).route) : [];
  if (formats.includes('tv-short') || formats.includes('music')) return null;
  return {
    route, title, episode, firstEpisode, airType, delayed,
    airAtMs: Number.isFinite(airAtMs) ? airAtMs : null,
    plannedAtMs: Number.isFinite(plannedAtMs) ? plannedAtMs : null,
    names: [text(item.title), text(item.english), text(item.romaji), text(item.native)].filter(Boolean),
    poster: image && /^[a-z0-9_./-]+$/i.test(image) && !image.includes('..') ? posterBase + image : null,
    type: formats.includes('movie') ? 'movie' : 'series',
    ...ids(item),
  };
}

Deno.serve(async (request) => {
  if (request.method !== 'POST') return json(405, { error: 'method_not_allowed' });
  const token = Deno.env.get('ANIMESCHEDULE_TOKEN');
  const url = Deno.env.get('SUPABASE_URL');
  const key = Deno.env.get('SUPABASE_ANON_KEY');
  if (!token || !url || !key) return json(503, { error: 'not_configured' });
  const session = request.headers.get('Authorization')?.match(/^Bearer (\S+)$/i)?.[1];
  if (!session) return json(401, { error: 'session_required' });
  const auth = createClient(url, key, { auth: { persistSession: false, autoRefreshToken: false } });
  const { data, error } = await auth.auth.getUser(session);
  if (error || !data.user) return json(401, { error: 'session_required' });

  try {
    const body = object(await request.json().catch(() => null));
    if (body.action === 'resolve') {
      if (!Array.isArray(body.routes) || body.routes.length > 8) return json(400, { error: 'invalid_routes' });
      const routes = [...new Set(body.routes)];
      if (routes.some(route => typeof route !== 'string' || !routePattern.test(route))) return json(400, { error: 'invalid_routes' });
      const matches = [];
      for (const route of routes) {
        const record = object(await upstream('/anime/' + route, token, 6 * 60 * 60_000));
        if (record.route === route) matches.push({ route, ...ids(record) });
      }
      return json(200, { matches });
    }
    const start = positiveInt(body.startMs);
    const end = positiveInt(body.endMs);
    if (body.action !== 'week' || !start || !end || end - start < 6.8 * day || end - start > 7.2 * day ||
        Math.abs(start - Date.now()) > 70 * day) return json(400, { error: 'invalid_week' });
    const weeks = [utcWeek(start), utcWeek(end - 1)];
    const paths = [...new Set(weeks.map(({ year, week }) => '/timetables?tz=UTC&year=' + year + '&week=' + week))];
    const schedules = await Promise.all(paths.map(path => upstream(path, token, 15 * 60_000)));
    if (schedules.some(schedule => !Array.isArray(schedule))) throw new Error('invalid_timetable');
    const inWeek = (time: number | null) => time !== null && time >= start && time < end;
    const entries = schedules.flatMap(schedule => (schedule as unknown[]).map(timetableRow))
      .filter(row => row && (inWeek(row.airAtMs) || inWeek(row.plannedAtMs) ||
        (row.delayed && row.airAtMs === null && row.plannedAtMs === null)))
      .map(row => row && { ...row, plannedAtMs: inWeek(row.plannedAtMs) ? row.plannedAtMs : null });
    return json(200, { entries });
  } catch (error) {
    return json(error instanceof Error && error.message === 'rate_limited' ? 429 : 502, { error: 'schedule_unavailable' });
  }
});
