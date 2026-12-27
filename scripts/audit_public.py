"""Offline publication preflight. Run with Python 3.10+ from a Git checkout.

Inspects the index, optionally reachable history, and explicitly selected files.
Diagnostics contain a category and an opaque file ID, never a matched value.
Pictures, speech and video still require human review. No network requests.
"""
import argparse
import base64
import binascii
import hashlib
import io
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
MAX_MEMBER = 128 * 1024**2
MAX_TOTAL = 512 * 1024**2
BLOCKED = re.compile(
    r"(^|/)(?:\.env(?:\..*)?|local\.properties|keystore\.properties|secrets\.properties|sources\.properties|"
    r"id_(?:rsa|ed25519|ecdsa)|\.netrc|\.git-credentials|credentials\.json)$|"
    r"\.(?:p12|pfx|jks|keystore|dpapi|pem|key|ovpn|kdbx|m3u8?|sqlite3?|db|har|log|pcap(?:ng)?|mobileconfig|hprof|raw|pcm|xml\.gz)$",
    re.I,
)
PATTERNS = {
    "private-key": rb"-----BEGIN (?:RSA |EC |DSA |OPENSSH |ENCRYPTED )?PRIVATE KEY-----",
    "access-token": rb"\b(?:gh[pousr]_[a-zA-Z0-9_-]{24,}|github_pat_[a-zA-Z0-9_]{30,}|"
                    rb"AKIA[A-Z0-9]{16}|AIza[A-Za-z0-9_-]{35}|xox[baprs]-[A-Za-z0-9-]{15,})",
    "bearer": rb"(?i)\bBearer\s+[a-z0-9._~-]{20,}",
    "credential-url": rb"(?i)(?:https?|rtsp)://[^\s:/@$]+:[^/\s@$]+@[a-z0-9.-]+",
    "secret-value": rb"""(?i)\b(?:password|client[_-]?secret|api[_-]?key|access[_-]?token|refresh[_-]?token)\s*[:=]\s*["'][^"'$\s]{8,}["']""",
    "signed-url": rb"(?i)[?&](?:token|t|key|access_token|secret|signature|sign|auth|auth_key)=[a-z0-9+._~%/-]{16,}",
    "home-directory": rb"(?i)(?:[a-z]:[\\/]+users[\\/]+|/(?:users|home)/)[a-z0-9_.-]{2,}[\\/]",
    "private-address": rb"(?<![\d.])(?:10\.\d{1,3}|192\.168|172\.(?:1[6-9]|2\d|3[01]))\.\d{1,3}\.\d{1,3}(?![\d.])",
    "stream-url": (rb"(?i)\b(?:https?|rtsp)://"
                   rb"(?!(?:localhost|127\.0\.0\.1|(?:[a-z0-9.-]+\.)?(?:example\.(?:com|net|org)|invalid|test))\.?(?=[:/]))"
                   rb"[a-z0-9.-]+(?::\d+)?/[^\s\"'<>]{1,1024}\.(?:m3u8?|flv|ts)\b"),
    "email": (rb"(?i)\b[a-z0-9._%+-]{1,64}@"
              rb"(?!(?:users\.noreply\.github\.com|noreply\.github\.com|example\.(?:com|net|org))\b(?!\.[a-z0-9-]))"
              rb"[a-z0-9.-]{1,190}\.[a-z]{2,63}\b"),
}
RULES = [(label, re.compile(expr)) for label, expr in PATTERNS.items()]


def git(*args):
    return subprocess.check_output(["git", "-C", str(ROOT), *args], stderr=subprocess.DEVNULL)


class Review:
    def __init__(self):
        self.issues = set()
        self.checked = 0
        self.budget = MAX_TOTAL

    def flag(self, title, category):
        file_id = hashlib.sha256(title.encode("utf-8", "replace")).hexdigest()[:12]
        self.issues.add((category, file_id))

    def path(self, title, name):
        norm = name.replace("\\", "/")
        self.scan(title, "entry-name", norm.encode("utf-8", "replace"))
        if BLOCKED.search(norm):
            self.flag(title, "private-file")
        if (re.match(r"^(?:[A-Za-z]:|/)", norm) or
                any(part.lower() in {"..", "output", "tmp", ".git", ".gradle"}
                    for part in PurePosixPath(norm).parts)):
            self.flag(title, "unsafe-path")

    def inspect(self, title, name, data, depth=0):
        self.checked += 1
        self.path(title, name)
        if len(data) > MAX_MEMBER:
            self.flag(title, "size-limit")
            return
        if (name.lower().endswith((".zip", ".apk", ".jar", ".aab", ".aar")) or
                data.startswith(b"PK\x03\x04")):
            if depth >= 5:
                self.flag(title, "archive-depth")
                return
            try:
                with zipfile.ZipFile(io.BytesIO(data)) as z:
                    if z.comment:
                        self.scan(title, name, z.comment)
                    for info in z.infolist():
                        child = title + "!" + info.filename
                        self.path(child, info.filename)
                        if info.comment:
                            self.scan(title, name, info.comment)
                        if info.external_attr >> 28 == 10:
                            self.flag(title, "archive-symlink")
                            continue
                        if info.is_dir():
                            continue
                        self.budget -= info.file_size
                        if info.file_size > MAX_MEMBER or self.budget < 0 or info.flag_bits & 1:
                            self.flag(child, "unreviewed-archive-member")
                            continue
                        self.inspect(child, info.filename, z.read(info), depth + 1)
            except (zipfile.BadZipFile, RuntimeError, NotImplementedError, OSError):
                self.flag(title, "unreadable-archive")
            return
        if name.lower().endswith((".html", ".htm")):
            def embedded(match):
                raw = match[2]
                self.budget -= len(raw)
                if self.budget < 0 or len(raw) > MAX_MEMBER:
                    self.flag(title, "embedded-size-limit")
                else:
                    try:
                        self.inspect(title + "@" + str(match.start()),
                                     "embedded." + match[1].decode("ascii"),
                                     base64.b64decode(raw, validate=True), depth + 1)
                    except (binascii.Error, UnicodeError):
                        self.flag(title, "invalid-embedded-image")
                return b""
            data = re.sub(rb"data:image/(png|webp|gif|jpe?g);base64,([A-Za-z0-9+/=]+)",
                          embedded, data)
        self.scan(title, name, data)

    def scan(self, title, name, data):
        if data.startswith((b"\xff\xfe", b"\xfe\xff")):
            data = data.decode("utf16", "replace").encode()
        binary = b"\0" in data[:8192]
        # A media bitstream needs visual/metadata review. Scan headers and trailers
        # for embedded markers without interpreting compressed data as arbitrary text.
        if binary and name.lower().endswith((".mp4", ".gif", ".webp", ".jpg", ".jpeg", ".png")):
            data = data[:32768] + data[-32768:]
        if binary and name.lower().endswith((".xml", ".arsc")):
            data = data.replace(b"\0", b"")
        if name.lower().endswith((".kt", ".kts")):
            data = re.sub(rb"\b(this|super|return)@(?=[A-Za-z_]\w*\.)", rb"\1.", data)
        for label, pattern in RULES:
            if binary and label == "email":
                continue
            if pattern.search(data):
                self.flag(title, label)

    def repository(self, history):
        items = {}
        for line in git("ls-files", "-s", "-z").rstrip(b"\0").split(b"\0"):
            if not line:
                continue
            props, path = line.split(b"\t", 1)
            mode, sha, stage = props.split()
            name = path.decode("utf8", "replace")
            self.path(name, name)
            if stage != b"0" or mode not in (b"100644", b"100755"):
                self.flag(name, "unreviewed-git-entry")
                continue
            items[sha] = name
        if history:
            if git("rev-parse", "--is-shallow-repository").strip() == b"true":
                self.flag("git", "incomplete-history")
            for row in git("rev-list", "--objects", "--all").splitlines():
                sha, _, raw = row.partition(b" ")
                name = raw.decode("utf8", "replace") or "revision"
                items.setdefault(sha, name)
        with subprocess.Popen(["git", "-C", str(ROOT), "cat-file", "--batch"],
                              stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL) as proc:
            for sha, name in items.items():
                proc.stdin.write(sha + b"\n")
                proc.stdin.flush()
                header = proc.stdout.readline().split()
                if len(header) != 3 or header[0] != sha:
                    raise RuntimeError("incomplete Git object")
                size = int(header[2])
                if size > MAX_MEMBER:
                    raise RuntimeError("Git object exceeds audit limit")
                data = proc.stdout.read(size)
                if len(data) != size or proc.stdout.read(1) != b"\n":
                    raise RuntimeError("truncated Git object")
                if header[1] == b"tree":
                    # A blob may be reused or renamed. Check each historical name
                    # even when rev-list emits only one path for the blob itself.
                    offset = 0
                    while offset < len(data):
                        end = data.index(b"\0", offset)
                        mode, child = data[offset:end].split(b" ", 1)
                        label = child.decode("utf-8", "replace")
                        identity = sha.decode() + ":" + label
                        self.path(identity, label)
                        if mode not in (b"40000", b"100644", b"100755"):
                            self.flag(identity, "unreviewed-git-entry")
                        offset = end + 1 + len(sha) // 2
                    if offset != len(data):
                        raise RuntimeError("truncated Git tree")
                if header[1] in (b"commit", b"tag"):
                    headers = data.partition(b"\n\n")[0]
                    identities = re.findall(rb"(?m)^(?:author|committer|tagger) .*? <([^<>]*)> ", headers)
                    expected = 2 if header[1] == b"commit" else 1
                    if len(identities) != expected or any(
                        not re.fullmatch(rb"(?:[a-z0-9+._-]+@users\.noreply\.github\.com|noreply@github\.com)", addr, re.I)
                        for addr in identities
                    ):
                        self.flag(sha.decode(), "review-git-identity")
                if header[1] in (b"blob", b"commit", b"tag"):
                    self.inspect(name + "#" + sha.decode(), name, data)
            proc.stdin.close()
            if proc.wait():
                raise RuntimeError("Git read failure")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--history", action="store_true", help="include reachable Git objects")
    parser.add_argument("--asset", type=Path, action="append", default=[],
                        help="inspect one local release file, repeatable")
    args = parser.parse_args()
    review = Review()
    review.repository(args.history)
    for p in args.asset:
        if p.is_symlink() or not p.is_file() or p.stat().st_size > MAX_MEMBER:
            review.flag(p.name, "asset-unreadable-or-large")
            continue
        review.inspect(p.name, p.name, p.read_bytes())
    print(f"Checked {review.checked} items. Findings: {len(review.issues)}.")
    for label, file_id in sorted(review.issues):
        print(label, file_id)
    print("Review images, QR codes, video, audio and metadata separately before publication.")
    return int(bool(review.issues))


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, RuntimeError, ValueError, subprocess.SubprocessError):
        sys.exit("Audit did not finish. Check the local files and Git checkout.")
