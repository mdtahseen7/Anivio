/**
 * Reads the password reset link that Supabase sends for a request made in the app. Its session is in
 * the URL's fragment, which the site's PKCE client refuses, so the recovery page handles it itself.
 *
 * @param {string} href
 * @returns {{ access_token: string, refresh_token: string } | "expired" | null}
 */
export function readRecoveryLink(href) {
  const url = new URL(href);
  const values = new URLSearchParams(url.hash.slice(1));
  const onRecoveryPage = url.pathname.replace(/\/+$/, "") === "/account/recovery";
  if (onRecoveryPage && (values.has("error_code") || url.searchParams.has("error_code"))) return "expired";
  const access_token = values.get("access_token");
  const refresh_token = values.get("refresh_token");
  if (values.get("type") !== "recovery" || !access_token || !refresh_token) return null;
  return { access_token, refresh_token };
}
