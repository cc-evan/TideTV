"""Loopback-only fixtures for the Android TV release tests. No third-party media.

python scripts/live_lab.py
adb -s emulator-5592 reverse tcp:19821 tcp:19821
Enter http://127.0.0.1:19821/playlist.m3u in TideTV's subscription field.
Use /routes.txt to test alternate routes, /stress.m3u for the large guide.
"""
from __future__ import annotations

from datetime import datetime, timedelta, timezone
import gzip
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import re
import subprocess
from time import monotonic, sleep
from urllib.parse import urlsplit

PROJECT = Path(__file__).resolve().parents[1]
RAW = PROJECT / "app/src/main/assets/trial"
ROOT = PROJECT / "app/build/stream-lab"
HOST = "http://127.0.0.1:19821"
SCENES = [
    ("beacon", "海岸", "黄昏帆影"), ("balloon", "旅行", "云端日记"),
    ("rail", "山川", "列车之旅"), ("aurora", "极地", "漫游北境"),
    ("wind", "风光", "花田漫步"), ("orbit", "探索", "土星之环"),
]
START = monotonic()
TAG = '"tidetv-test-v2"'


def prepare():
    ROOT.mkdir(parents=True, exist_ok=True)
    for i, (key, _, _) in enumerate(SCENES, 1):
        video = RAW / (key + ".mp4")
        if all((ROOT / f"{i}-{n}.ts").is_file() and
               (ROOT / f"{i}-{n}.ts").stat().st_mtime >= video.stat().st_mtime
               for n in range(2)):
            continue
        subprocess.run([
            "ffmpeg", "-hide_banner", "-loglevel", "error", "-nostdin", "-y", "-i", str(video),
            "-f", "lavfi", "-i", "anullsrc=r=44100:cl=stereo", "-t", "8",
            "-c:v", "copy", "-c:a", "aac", "-f", "hls", "-hls_time", "4",
            "-hls_list_size", "0", "-hls_segment_filename", f"{i}-%d.ts", f"{i}.m3u8",
        ], check=True, cwd=ROOT)
        assert (ROOT / f"{i}-1.ts").is_file()
    # H.264 plus a silent Layer II track. Keep the device decoder test reproducible.
    if not (ROOT / "7-1.ts").is_file():
        subprocess.run([
            "ffmpeg", "-hide_banner", "-loglevel", "error", "-nostdin", "-y",
            "-i", str(RAW / "orbit.mp4"), "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo",
            "-t", "8", "-c:v", "copy", "-c:a", "mp2", "-b:a", "192k", "-f", "hls",
            "-hls_time", "4", "-hls_list_size", "0", "-hls_segment_filename", "7-%d.ts", "7.m3u8"
        ], check=True, cwd=ROOT)



def build_guide():
    start = datetime.now(timezone.utc).replace(minute=0, second=0, microsecond=0)
    xml = ['<?xml version="1.0" encoding="UTF-8"?><tv>']
    for i, (_, name, title) in enumerate(SCENES, 1):
        xml.append(f'<channel id="tidelab{i}"><display-name>{name}</display-name></channel>')
        for n in range(-4, 72):
            a = start + timedelta(hours=n)
            b = a + timedelta(hours=1)
            xml.append(f'<programme channel="tidelab{i}" start="{a:%Y%m%d%H%M%S} +0000" '
                       f'stop="{b:%Y%m%d%H%M%S} +0000"><title>{title} · 第 {n+5} 集</title></programme>')
    return gzip.compress(("".join(xml) + "</tv>").encode())


def playlist(count=6):
    out = ['#EXTM3U url-tvg="guide.xml.gz"']
    for n in range(count):
        i = n % len(SCENES) + 1
        group = ("自然" if n < 3 else "人文") if count == 6 else f"频道组 {n % 100:03d}"
        title = SCENES[i-1][1] + ("频道" if count == 6 else f" {n+1:05}")
        out.extend([f'#EXTINF:-1 tvg-id="tidelab{i}" group-title="{group}",{title}',
                    f"{i}.m3u8?channel={n+1}"])
    return ("\n".join(out) + "\n").encode()


def routes():
    return (
        "容错测试,#genre#\n"
        f"故障转移,{HOST}/unavailable.m3u8#{HOST}/3.m3u8\n"
        f"全部失效,{HOST}/absent.m3u8#{HOST}/other.m3u8\n"
        f"正常线路,{HOST}/4.m3u8#{HOST}/2.m3u8\n"
        f"停滞恢复,{HOST}/stall.m3u8#{HOST}/5.m3u8\n"
    ).encode()


def hls(i):
    first = int((monotonic()-START) / 4)
    body = ["#EXTM3U", "#EXT-X-VERSION:3", "#EXT-X-TARGETDURATION:4",
            f"#EXT-X-MEDIA-SEQUENCE:{first}", f"#EXT-X-DISCONTINUITY-SEQUENCE:{first // 2}"]
    for j in range(first, first + 6):
        if j > first and j % 2 == 0:
            body.append("#EXT-X-DISCONTINUITY")
        body.extend(["#EXTINF:4.000,", f"{i}-{j % 2}.ts?seq={j}"])
    return ("\n".join(body) + "\n").encode()


class Media(BaseHTTPRequestHandler):
    def do_GET(self):
        path = urlsplit(self.path).path
        content_type = "application/vnd.apple.mpegurl"
        etag = None
        if path == "/playlist.m3u":
            if self.headers.get("If-None-Match") == TAG:
                self.send_response(304)
                self.end_headers()
                return
            data, etag = playlist(), TAG
        elif path == "/slow.m3u":
            sleep(5)
            data = playlist()
        elif path == "/latency.m3u":
            # Two target IDs use the same delayed HLS content. From A, only B is adjacent.
            data = ("#EXTM3U\n#EXTINF:-1,起点频道\n1.m3u8\n"
                    "#EXTINF:-1,样本B\nlatency.m3u8?pick=2\n"
                    "#EXTINF:-1,样本C\nlatency.m3u8?pick=3\n").encode()
        elif path == "/latency.m3u8":
            sleep(0.35)
            data = hls(2)
        elif path == "/opaque.m3u":
            data = "#EXTM3U\n#EXTINF:-1,无后缀风光\nlive?id=1\n#EXTINF:-1,无后缀极地\nstream?id=2\n".encode()
        elif path == "/live":
            content_type, data = "application/octet-stream", hls(5)
        elif path == "/stream":
            data = hls(4)
        elif path == "/audio.m3u":
            data = "#EXTM3U\n#EXTINF:-1,星际 MP2\n7.m3u8\n#EXTINF:-1,列车 AAC\n3.m3u8\n".encode()
        elif path == "/stress.m3u":
            data = playlist(10000)
        elif path == "/guide.xml.gz":
            content_type, data = "application/gzip", build_guide()
        elif path == "/routes.txt":
            content_type, data = "text/plain; charset=UTF-8", routes()
        elif path == "/stall.m3u8":
            sleep(25)
            return
        elif path == "/empty.m3u":
            data = b"#EXTM3U\n"
        elif re.fullmatch(r"/[1-7]\.m3u8", path):
            data = hls(path[1])
        elif re.fullmatch(r"/[1-7]-[01]\.ts", path):
            content_type, data = "video/mp2t", (ROOT / path[1:]).read_bytes()
        else:
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-cache")
        if etag:
            self.send_header("ETag", etag)
        self.end_headers()
        try:
            self.wfile.write(data)
        except (ConnectionResetError, BrokenPipeError):
            pass


if __name__ == "__main__":
    prepare()
    with ThreadingHTTPServer(("127.0.0.1", 19821), Media) as lab:
        print(f"Ready: {HOST}/playlist.m3u", flush=True)
        try:
            lab.serve_forever()
        except KeyboardInterrupt:
            pass
