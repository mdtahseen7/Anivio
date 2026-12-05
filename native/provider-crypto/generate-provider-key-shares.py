"""Generate native build inputs. Never print key material or place it in source directories."""

import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import sys


def load_keys():
    env_keys = (
        os.environ.get("ANIVIO_ENVELOPE_KEY_HEX", "").strip(),
        os.environ.get("ANIVIO_SEAL_KEY_HEX", "").strip(),
    )
    if any(env_keys):
        values = env_keys
    else:
        default = Path(__file__).resolve().parents[3] / "Anivio-anime-provider" / ".anivio-keys.json"
        configured = os.environ.get("ANIVIO_PROVIDER_KEYS_FILE")
        path = Path(configured) if configured else default
        if path.is_file():
            try:
                data = json.loads(path.read_text(encoding="utf-8-sig"))
                values = (data.get("envelopeKeyHex"), data.get("sealKeyHex"))
            except (OSError, ValueError, AttributeError):
                raise SystemExit("Could not read the provider keys file.") from None
        elif configured or os.environ.get("ANIVIO_REQUIRE_PROVIDER_KEYS") == "1":
            raise SystemExit("The provider keys file is missing.")
        else:
            return ()
    if not all(isinstance(value, str) and re.fullmatch(r"[0-9a-fA-F]{64}", value) for value in values):
        raise SystemExit("Configure both provider keys as 32-byte hexadecimal values.")
    keys = tuple(bytes.fromhex(value) for value in values)
    if keys[0] == keys[1]:
        raise SystemExit("The envelope and seal keys must be different.")
    return keys


def write_header(path, keys):
    fingerprint = hashlib.sha256(b"anivio-provider-shares-v1" + b"".join(keys)).hexdigest()
    marker = f"/* build input: {fingerprint} */"
    if path.exists() and path.read_text(encoding="ascii").splitlines()[:1] == [marker]:
        return
    parts = [marker, "#pragma once", f"#define ANIVIO_PROVIDER_KEYS_READY {int(bool(keys))}"]
    for slot, key in enumerate(keys):
        first, second = secrets.token_bytes(32), secrets.token_bytes(32)
        third = bytes(key_byte ^ a ^ b for key_byte, a, b in zip(key, first, second))
        for index, share in enumerate((first, second, third)):
            values = ", ".join(f"0x{value:02x}" for value in share)
            parts.append(f"static const volatile unsigned char provider_{slot}_{index}[32] = {{ {values} }};")
    path.parent.mkdir(parents=True, exist_ok=True)
    replacement = path.with_suffix(".tmp")
    replacement.write_text("\n".join(parts) + "\n", encoding="ascii")
    replacement.replace(path)


if __name__ == "__main__":
    write_header(Path(sys.argv[1]), load_keys())
