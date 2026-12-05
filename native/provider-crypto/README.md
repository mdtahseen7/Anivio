# Encrypted provider bundles

Full builds read the provider keys from the sibling `Anivio-anime-provider/.anivio-keys.json` checkout. To use another location, set `ANIVIO_PROVIDER_KEYS_FILE`. A build system can instead supply both `ANIVIO_ENVELOPE_KEY_HEX` and `ANIVIO_SEAL_KEY_HEX` through its secret environment. Set `ANIVIO_REQUIRE_PROVIDER_KEYS=1` to reject a build with missing keys. Keyless builds still support plain JavaScript providers.

The generator writes randomized key shares into native build output directories. Android Full packages the NDK library, iOS Full builds the helper through cinterop, and Windows Desktop packages the JNI DLL. Keep the input file, generated headers, and private build artifacts out of source control.

Official bundle contents are authenticated with AES-GCM and decrypted in memory. The JavaScript unseal function is registered only after successful envelope authentication. The plugin cache stores the original encrypted bundle. Client hardware must be able to decrypt bundles, so native obfuscation raises the cost of static extraction but cannot prevent a determined native reverse engineer from recovering a key.
