import { test } from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { existsSync } from "node:fs";
import { PGlite } from "@electric-sql/pglite";

const name = "supabase/migrations/0013_delete_account_leftovers.sql";
const file = [new URL(`../../${name}`, import.meta.url), new URL(`../${name}`, import.meta.url)].find((url) => existsSync(url));
const leaver = "11111111-1111-4111-8111-111111111111";
const friend = "22222222-2222-4222-8222-222222222222";
const id = (n) => `aaaaaaaa-aaaa-4aaa-8aaa-00000000000${n}`;

test("deleting an account removes its watch party data and imported history, and nobody else's", async () => {
  const db = new PGlite();
  try {
    await db.exec(`
      create role anon; create role authenticated; create schema auth;
      create table auth.users(id uuid primary key);
      insert into auth.users values('${leaver}'),('${friend}');
    `);
    const sql = await readFile(file, "utf8");
    await db.exec(sql);
    // Without the watch party tables, deleting an account still works.
    await db.exec(`insert into auth.users values('${id(9)}');delete from auth.users where id='${id(9)}';`);
    await db.exec(`
      create table watch_parties(id uuid primary key,host_member_id uuid);
      create table watch_party_members(id uuid primary key,party_id uuid references watch_parties(id) on delete cascade,user_id uuid not null);
      create table watch_party_messages(id bigserial primary key,party_id uuid references watch_parties(id) on delete cascade,member_id uuid not null);
      create table imported_watch_progress(id bigserial primary key,claimed_by uuid references auth.users(id) on delete set null);
      insert into watch_parties values('${id(1)}','${id(3)}'),('${id(2)}','${id(5)}');
      insert into watch_party_members values
        ('${id(3)}','${id(1)}','${leaver}'),('${id(4)}','${id(1)}','${friend}'),
        ('${id(5)}','${id(2)}','${friend}'),('${id(6)}','${id(2)}','${leaver}');
      insert into watch_party_messages(party_id,member_id) values
        ('${id(1)}','${id(4)}'),('${id(2)}','${id(5)}'),('${id(2)}','${id(6)}');
      insert into imported_watch_progress(claimed_by) values('${leaver}'),('${friend}'),(null);
    `);
    await db.exec(sql);
    await db.exec(`delete from auth.users where id='${leaver}'`);
    const rows = async (query) => (await db.query(query)).rows;
    assert.deepEqual(await rows("select id from watch_parties"), [{ id: id(2) }]);
    assert.deepEqual(await rows("select id from watch_party_members"), [{ id: id(5) }]);
    assert.deepEqual(await rows("select member_id from watch_party_messages"), [{ member_id: id(5) }]);
    assert.deepEqual(await rows("select claimed_by from imported_watch_progress order by id"), [{ claimed_by: friend }, { claimed_by: null }]);
  } finally {
    await db.close();
  }
});
