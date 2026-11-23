#!/usr/bin/env python3
"""Generate golden vectors for `:core:crypto` from the *algorithm*, not from our Kotlin.

Why this file exists: the Kotlin port of Deezer's stream crypto cannot be checked against
live Deezer from CI, and there is no JDK here to run the original Java. So the vectors are
produced by two independent implementations of the documented algorithm:

  * MD5 key derivation and the URL signing pipeline are computed with `hashlib`.
  * Blowfish-CBC (the cipher Java's `Cipher.getInstance("Blowfish/CBC/NoPadding")` uses) is
    computed with OpenSSL's legacy provider, which shares no code with either Java or our
    Kotlin.
  * AES-128-ECB for the URL is also OpenSSL.

That makes the Kotlin test a cross-implementation check. It does NOT prove the app talks to
Deezer correctly - that needs a device - and these values are NOT captured from the app.

The inputs deliberately mirror `Gen.java` (same track ids sort, same PRNG, same file sizes,
same URL tuples) so that a run of the real Java - `Deezer.generateTrackUrl`,
`DeezerDecryptor.getKey/decryptChunk/decryptFile` - can be diffed against this output. When
that is done in CI, any disagreement means one of the two is wrong and must be resolved
before P2 ships.

Usage:  python3 tools/gen_crypto_fixtures.py [--out PATH]
"""

from __future__ import annotations

import subprocess
import sys
import hashlib
import pathlib

SECRET = "g4el58wc0zvf9na1"
IV_HEX = "0001020304050607"           # {0,1,2,3,4,5,6,7}
AES_KEY_HEX = b"jo6aey6haid2Teih".hex()  # the constant in Deezer.java, 16 bytes
MAGIC = 164
CHUNK = 2048

DEFAULT_OUT = "android/core/crypto/src/test/resources/fixtures.properties"

# Same coverage as Gen.java.
KEY_IDS = ["3135556", "1109731", "916424", "0", "-12345", "2147483647", "9007199254740991"]
CHUNK_IDS = ["3135556", "916424"]
FILE_SIZE_ID = "3135556"
FILE_SIZES = [0, 100, 2048, 4096, 6144, 6145, 10000, 20480, 65536, 100003]
URL_CASES = [
    ("3135556", "1a2b3c4d5e6f708192a3b4c5d6e7f809", "8", 1),
    ("3135556", "1a2b3c4d5e6f708192a3b4c5d6e7f809", "8", 3),
    ("916424", "ffeeddccbbaa99887766554433221100", "4", 9),
    ("1109731", "0123456789abcdef0123456789abcdef", "12", 1),
]


def prng(seed: int, n: int) -> bytes:
    """x = x*6364136223846793005 + 1442695040888963407 (64-bit), byte = x >>> 56."""
    x = seed & 0xFFFFFFFFFFFFFFFF
    out = bytearray(n)
    for i in range(n):
        x = (x * 6364136223846793005 + 1442695040888963407) & 0xFFFFFFFFFFFFFFFF
        out[i] = (x >> 56) & 0xFF
    return bytes(out)


def track_key(track_id: str) -> bytes:
    """hex(md5(id)), then byte i = hex[i] ^ hex[i+16] ^ secret[i] (Java builds a String).

    The result is exactly 16 bytes - ASCII, because all three operands are ASCII. Length
    matters: OpenSSL's Blowfish pads keys shorter than 16 bytes to 16, so a short key would
    silently produce different vectors here than in Java.
    """
    digest = hashlib.md5(track_id.encode()).hexdigest()  # lowercase, 32 chars
    key = bytes(
        ord(digest[i]) ^ ord(digest[i + 16]) ^ ord(SECRET[i]) for i in range(16)
    )
    assert len(key) == 16 and all(b < 0x80 for b in key), key
    return key


def _openssl(args: list[str], data: bytes) -> bytes:
    proc = subprocess.run(args, input=data, capture_output=True)
    if proc.returncode != 0:
        raise SystemExit(
            f"openssl failed: {' '.join(args)}\n{proc.stderr.decode(errors='replace')}"
        )
    return proc.stdout


def blowfish_cbc_decrypt(key: bytes, block: bytes) -> bytes:
    """Blowfish/CBC/NoPadding decryption with IV {0..7}.

    Cross-checked against a from-scratch Blowfish built on the S-boxes that used to live in
    lib/utils/blowfish.dart (deleted as dead code once this check was done; nothing in the app
    ever imported it): both agree byte for byte on the keys this app derives, and the
    from-scratch one passes the classic zero-key known-answer vector
    (0000000000000000 -> 4EF997456198DD78). See docs/native-playback-migration.md.
    """
    assert len(key) == 16, "Blowfish keys under 16 bytes get padded by OpenSSL"
    return _openssl(
        ["openssl", "enc", "-bf-cbc", "-d", "-provider", "legacy", "-provider", "default",
         "-K", key.hex(), "-iv", IV_HEX, "-nopad"],
        block,
    )


def aes_ecb_encrypt(key: bytes, block: bytes) -> bytes:
    return _openssl(
        ["openssl", "enc", "-aes-128-ecb", "-e", "-K", key.hex(), "-nopad"],
        block,
    )


def decrypt_chunk(track_id: str, chunk: bytes) -> bytes:
    """A 2048-byte chunk of an encrypted stream that the app would decrypt."""
    return blowfish_cbc_decrypt(track_key(track_id), chunk)


def decrypt_file(track_id: str, data: bytes) -> bytes:
    """Mirror of DeezerDecryptor.decryptFile: every third *full* 2048-byte chunk."""
    key = track_key(track_id)
    out = bytearray()
    index = 0
    for offset in range(0, len(data), CHUNK):
        chunk = data[offset:offset + CHUNK]
        if len(chunk) == CHUNK and index % 3 == 0:
            out += blowfish_cbc_decrypt(key, chunk)
        else:
            out += chunk
        index += 1
    return bytes(out)


def generate_track_url(track_id: str, md5_origin: str, media_version: str, quality: int) -> str:
    """Mirror of Deezer.generateTrackUrl: md5 + AES-ECB(no padding), hex, CDN host."""
    magic = bytes([MAGIC])
    step1 = (
        md5_origin.encode() + magic + str(quality).encode() + magic
        + track_id.encode() + magic + media_version.encode()
    )
    md5_hex = hashlib.md5(step1).hexdigest()

    step2 = bytearray(md5_hex.encode() + magic + step1 + magic)
    while len(step2) % 16:
        step2.append(0x2E)  # '.'

    encrypted = bytearray()
    for i in range(len(step2) // 16):
        encrypted += aes_ecb_encrypt(bytes.fromhex(AES_KEY_HEX), bytes(step2[i * 16:(i + 1) * 16]))

    return (
        "https://e-cdns-proxy-" + md5_origin[0] + ".dzcdn.net/mobile/1/" + encrypted.hex()
    )


def build() -> str:
    lines = [
        "# Generated by tools/gen_crypto_fixtures.py - do not edit by hand.",
        "# Independent of the Kotlin under test: hashlib for MD5, OpenSSL legacy for Blowfish,",
        "# OpenSSL for AES-128-ECB. Not captured from the app or from Deezer.",
    ]
    for track_id in KEY_IDS:
        lines.append(f"key.{track_id}={track_key(track_id).hex()}")

    for track_id in CHUNK_IDS:
        cipher = prng(int(track_id), CHUNK)
        lines.append(f"chunkIn.{track_id}={cipher.hex()}")
        lines.append(f"chunkOut.{track_id}={decrypt_chunk(track_id, cipher).hex()}")

    for size in FILE_SIZES:
        data = prng(size + 7, size)
        plain = decrypt_file(FILE_SIZE_ID, data)
        lines.append(f"fileIn.{FILE_SIZE_ID}.{size}={hashlib.sha256(data).hexdigest()}")
        lines.append(
            f"fileOut.{FILE_SIZE_ID}.{size}={hashlib.sha256(plain).hexdigest()}"
        )
        lines.append(f"fileSeed.{FILE_SIZE_ID}.{size}={size + 7}")

    for track_id, md5_origin, media_version, quality in URL_CASES:
        url = generate_track_url(track_id, md5_origin, media_version, quality)
        # The CRLF-joined key keeps the tuple readable in the properties file.
        lines.append(f"url.{track_id}.{md5_origin}.{media_version}.{quality}={url}")

    return "\n".join(lines) + "\n"


def main(argv: list[str]) -> int:
    out = pathlib.Path(argv[1] if len(argv) > 1 else DEFAULT_OUT)
    out.parent.mkdir(parents=True, exist_ok=True)
    text = build()
    out.write_text(text)
    print(f"wrote {out} ({len(text.splitlines())} lines)")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
