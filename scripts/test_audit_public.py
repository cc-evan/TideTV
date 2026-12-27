"""Offline tests for the release preflight. All examples are synthetic."""
import base64
import io
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import audit_public as audit


def archive(name, data):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as package:
        package.writestr(name, data)
    return buf.getvalue()


def findings(name, data):
    review = audit.Review()
    review.inspect(name, name, data)
    return {label for label, _ in review.issues}


class PreflightTest(unittest.TestCase):
    def test_reports_hide_paths_and_values(self):
        marker = "fictional-value"
        review = audit.Review()
        review.inspect(marker, "example.md", f"client_secret = {marker!r}".encode())
        self.assertEqual({"secret-value"}, {label for label, _ in review.issues})
        self.assertNotIn(marker, str(review.issues))
        self.assertRegex(next(iter(review.issues))[1], "^[a-f0-9]{12}$")

    def test_safe_placeholders_and_kotlin_receivers(self):
        receiver = "SomeActivity"
        data = f"this@{receiver}.title\nhttps://sample.test/demo.m3u8\nreader@example.com".encode()
        self.assertFalse(findings("sample.kt", data))

    def test_placeholder_must_end_at_host_boundary(self):
        # The reserved .example suffix keeps the fixture non-routable.
        for host in ("demo.test.example", "localhost.example", "example.org.example"):
            with self.subTest(host=host):
                data = f"https://{host}/video.m3u8".encode()
                self.assertIn("stream-url", findings("sample.md", data))
        email = "{}@{}".format("reader", "example.com.example")
        self.assertIn("email", findings("sample.md", email.encode()))

    def test_utf16_and_embedded_payload(self):
        marker = ("Bearer " + "x" * 32).encode("utf-16")
        self.assertIn("bearer", findings("example.txt", marker))
        html = b"data:image/png;base64," + base64.b64encode(marker)
        self.assertIn("bearer", findings("example.html", html))

    def test_review_nested_names_and_contents_without_extracting(self):
        nested = archive("inner.zip", archive("sample.key", b"placeholder"))
        self.assertIn("private-file", findings("outer.zip", nested))
        email = "{}@{}".format("reader", "mail.example")
        self.assertIn("email", findings("sample.zip", archive(email, b"")))
        self.assertIn("unsafe-path", findings("sample.zip", archive("../outside", b"")))
        self.assertIn("unreadable-archive", findings("sample.apk", b"bad zip"))

    def test_depth_limit_reports_unchecked_archives(self):
        data = archive("example.md", b"example")
        for _ in range(5):
            data = archive("nested.zip", data)
        self.assertIn("archive-depth", findings("outer.zip", data))

    def test_renamed_blob_and_historical_identity(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(audit, "ROOT", Path(tmp)):
            def git(*args):
                subprocess.run(["git", "-C", tmp, *args], check=True, capture_output=True)

            git("init", "-q")
            git("config", "core.hooksPath", "no-hooks")
            git("config", "user.name", "Example")
            git("config", "user.email", "reader@example.com")
            git("config", "commit.gpgSign", "false")
            (Path(tmp) / "test.key").write_text("fictional", encoding="utf8")
            git("add", "-f", "test.key")
            git("commit", "-qm", "Synthetic old filename")
            git("mv", "test.key", "sample.md")
            git("config", "user.email", "example@users.noreply.github.com")
            git("commit", "-qm", "Rename without changing the blob")
            current = audit.Review()
            current.repository(False)
            self.assertFalse(current.issues)
            history = audit.Review()
            history.repository(True)
            labels = {label for label, _ in history.issues}
            self.assertIn("private-file", labels)
            self.assertIn("review-git-identity", labels)


if __name__ == "__main__":
    unittest.main()
