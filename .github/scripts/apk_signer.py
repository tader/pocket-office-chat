"""Validate all publisher identities reported by supported Android build tools."""
import re

def require_publisher(report, expected):
    hashes = re.findall(r'^(?:Signer #\d+|V[123](?:\.\d+)? Signer):? certificate SHA-256 digest: ([a-fA-F0-9]{64})$', report, re.MULTILINE)
    if not hashes or {value.lower() for value in hashes} != {expected.lower()}:
        raise ValueError('Chat APK publisher certificate does not match the supported Core publisher')
