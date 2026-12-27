import { test } from "node:test";
import assert from "node:assert/strict";
import { readRecoveryLink } from "../src/recovery-link.mjs";

const page = "https://site.example/account/recovery";

test("a reset link requested in the app carries its session in the fragment", () => {
  assert.deepEqual(
    readRecoveryLink(`${page}#access_token=a&expires_in=3600&refresh_token=r&token_type=bearer&type=recovery`),
    { access_token: "a", refresh_token: "r" },
  );
});

test("a used or expired reset link is recognised", () => {
  assert.equal(
    readRecoveryLink(`${page}#error=access_denied&error_code=otp_expired&error_description=Email+link+is+invalid`),
    "expired",
  );
});

test("other links are left to the normal sign-in", () => {
  assert.equal(readRecoveryLink(page), null);
  assert.equal(readRecoveryLink(`${page}?code=pkce`), null);
  assert.equal(
    readRecoveryLink("https://site.example/account#access_token=a&refresh_token=r&type=signup"),
    null,
  );
});
