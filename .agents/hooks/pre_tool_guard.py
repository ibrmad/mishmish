#!/usr/bin/env python3
"""Antigravity PreToolUse hook for Mishmish safety and code hygiene.

Reads camelCase protojson hook input from stdin and writes JSON decision to stdout.
Exits 0 cleanly on allow or deny (per hooks.json spec).
"""

import json
import os
import re
import sys


SECRET_PATH_PATTERNS = [
    re.compile(r"(^|/)server/\.env$"),
    re.compile(r"(^|/)\.env(\.local)?$"),
    re.compile(r"(^|/)server/generated/"),
    re.compile(r"(^|/)server/data/"),
    re.compile(r"\.(jks|keystore|pem|key)$", re.IGNORECASE),
    re.compile(r"(^|/)google-services\.json$"),
]

DANGEROUS_CMD_PATTERNS = [
    (re.compile(r"\bgit\s+push\b.*(--force|-f)\b"), "Force-pushing is blocked by workspace hook."),
    (re.compile(r"\bgit\s+add\b.*(-f|--force).*(server/\.env|server/generated|\.keystore|\.jks)"),
     "Refusing to force-stage secret files."),
    (re.compile(r"\brm\s+-rf\s+(/|~|\$HOME)\s*$"), "Refusing destructive root/home delete."),
]

STRING_LITERAL_RE = re.compile(r'"([^"\\]*(?:\\.[^"\\]*)*)"')
PRIVATE_LAN_IP_RE = re.compile(r"\b192\.168\.\d{1,3}\.\d{1,3}\b")
PRIVATE_KEY_HEADER_RE = re.compile(r"-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----")


def deny(reason: str) -> None:
    print(json.dumps({"decision": "deny", "reason": reason}))
    sys.exit(0)


def allow() -> None:
    print(json.dumps({"decision": "allow"}))
    sys.exit(0)


def extract_written_texts(tool_name: str, args: dict) -> list[str]:
    texts: list[str] = []
    if tool_name == "write_file":
        content = args.get("Content")
        if isinstance(content, str):
            texts.append(content)
    elif tool_name == "edit_file":
        rep = args.get("Replacement")
        if isinstance(rep, str):
            texts.append(rep)
        edits = args.get("Edits")
        if isinstance(edits, list):
            for e in edits:
                if isinstance(e, dict) and isinstance(e.get("Replacement"), str):
                    texts.append(e["Replacement"])
    return texts


def check_file_write(tool_name: str, args: dict) -> None:
    path = args.get("Path", "")
    if not isinstance(path, str) or not path:
        allow()

    norm = path.replace("\\", "/")

    # 1. Block editing/creating secret files in the workspace
    if not norm.endswith(".env.example"):
        for pat in SECRET_PATH_PATTERNS:
            if pat.search(norm):
                deny(f"Refusing to modify sensitive/secret path: {os.path.basename(norm)}")

    texts = extract_written_texts(tool_name, args)
    combined = "\n".join(texts)

    # 2. Block private key material in any tracked source file
    if PRIVATE_KEY_HEADER_RE.search(combined) and "pre_tool_guard.py" not in norm:
        deny("Refusing to write private key material into a workspace file.")

    # 3. Block hardcoded private LAN IPs in tracked configs/code (except docs/scratch/tests)
    is_tracked_code = any(seg in norm for seg in ("/android/", "/rust/", "/server/"))
    if is_tracked_code and "/test/" not in norm and "/scratch/" not in norm:
        if PRIVATE_LAN_IP_RE.search(combined):
            deny("Do not hardcode 192.168.x.x LAN IPs in tracked code/configs; use 127.0.0.1 or env vars.")

    # 4. Block raw reqwest::Client outside build_http_client() in chat-core/src/matrix/mod.rs
    if "/rust/crates/" in norm and norm.endswith(".rs") and not norm.endswith("matrix/mod.rs"):
        if re.search(r"reqwest::Client::(new|builder)\(", combined):
            deny("Use build_http_client() in chat-core/src/matrix/mod.rs (webpki-root-certs) instead of raw reqwest::Client.")

    # 5. Block em-dashes and en-dashes in Android Kotlin UI string literals
    if "/android/" in norm and norm.endswith(".kt") and "/test/" not in norm and "/uniffi/" not in norm:
        for text in texts:
            for line in text.splitlines():
                stripped = line.strip()
                if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("/*"):
                    continue
                for match in STRING_LITERAL_RE.finditer(line):
                    lit = match.group(1)
                    if "—" in lit or "–" in lit:
                        deny(f"Avoid em-dash/en-dash in Android UI string: \"{lit[:60]}\"")


def check_command(args: dict) -> None:
    cmd = args.get("CommandLine", "")
    if not isinstance(cmd, str) or not cmd:
        allow()
    for pat, reason in DANGEROUS_CMD_PATTERNS:
        if pat.search(cmd):
            deny(reason)


def main() -> None:
    try:
        payload = json.load(sys.stdin)
    except Exception:
        allow()

    tool_call = payload.get("toolCall") or {}
    tool_name = tool_call.get("name", "")
    args = tool_call.get("args") or {}

    if tool_name in ("write_file", "edit_file"):
        check_file_write(tool_name, args)
    elif tool_name == "run_command":
        check_command(args)

    allow()


if __name__ == "__main__":
    main()
