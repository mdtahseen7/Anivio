# Legacy device links

The [Anivio website](../website/README.md) handles TV and device sign-in at
[anivio.eu.cc/link](https://anivio.eu.cc/link). New installs only need the website.

If an older build points to a separate Vercel host, serve this redirect there
until those builds are retired. It forwards only the pairing code, including
codes from older fragment links. It collects no credentials.
