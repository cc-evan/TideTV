"""Create the offline guide with embedded screenshots. Keep the MP4 and APK next to it."""
from pathlib import Path
from base64 import b64encode
import re

ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / "docs"
DIST = ROOT / "dist"


def embed(match):
    path = DOCS / match[1]
    kind = "jpeg" if path.suffix == ".jpg" else path.suffix[1:]
    data = b64encode(path.read_bytes()).decode("ascii")
    return "data:image/" + kind + ";base64," + data


def build():
    html = (DOCS / "guide.html").read_text(encoding="utf-8")
    html = re.sub(r'((?:screenshots|samples)/[\w-]+\.(?:png|webp|jpg))', embed, html)
    for lang in ("en", "ja"):
        subtitle = f"subtitles/guide.{lang}.vtt"
        track = b64encode((DOCS / subtitle).read_bytes()).decode("ascii")
        html = html.replace(subtitle, "data:text/vtt;base64," + track)
    html = html.replace("../dist/", "")
    DIST.mkdir(exist_ok=True)
    (DIST / "TideTV-1.4.2-guide.html").write_text(html, encoding="utf-8")


if __name__ == "__main__":
    build()
