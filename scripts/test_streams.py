"""Generate a local-only test playlist for a test device connected via adb reverse.

Run with Python 3.10+ and ffmpeg on PATH. The files live under app/build only.
Serve the resulting directory with python -m http.server 19821 --bind 127.0.0.1.
"""
import gzip
import subprocess
from datetime import datetime, timedelta, timezone
from pathlib import Path


def generate(root: Path):
    root.mkdir(parents=True, exist_ok=True)
    channels = ["蓝色星球", "极地探索", "山川纪行", "城市漫步", "光影实验", "飞行日志", "运动现场", "信号中断"]
    playlist = ['#EXTM3U url-tvg="guide.xml.gz"']
    start = datetime.now(timezone.utc).replace(minute=0, second=0, microsecond=0)
    xml = ['<?xml version="1.0" encoding="UTF-8"?><tv>']
    for i, name in enumerate(channels, 1):
        group = "自然" if i <= 3 else "综合"
        playlist.extend([f'#EXTINF:-1 tvg-id="test{i}" group-title="{group}",{name}', f"{i}.m3u8"])
        xml.append(f'<channel id="test{i}"><display-name>{name}</display-name></channel>')
        for n in range(-2, 36):
            a = start + timedelta(hours=n)
            b = a + timedelta(hours=1)
            xml.append(f'<programme channel="test{i}" start="{a:%Y%m%d%H%M%S} +0000" '
                       f'stop="{b:%Y%m%d%H%M%S} +0000"><title>{name} · 第 {n+3} 集</title></programme>')
        # Channel 8 deliberately has no media to exercise bounded retries.
        if i < len(channels) and not (root / f"{i}.m3u8").exists():
            subprocess.run([
                "ffmpeg", "-hide_banner", "-loglevel", "error", "-nostdin",
                "-f", "lavfi", "-i", f"testsrc2=size=480x270:rate=24,hue=h={i * 45}",
                "-f", "lavfi", "-i", "anullsrc=r=44100:cl=stereo",
                "-t", "90", "-c:v", "libx264", "-preset", "veryfast",
                "-pix_fmt", "yuv420p", "-g", "48", "-sc_threshold", "0",
                "-c:a", "aac", "-f", "hls", "-hls_time", "2", "-hls_list_size", "0",
                "-hls_segment_filename", f"{i}-%d.ts", f"{i}.m3u8",
            ], cwd=root, check=True)
    (root / "playlist.m3u").write_text("\n".join(playlist) + "\n", encoding="utf-8")
    (root / "guide.xml.gz").write_bytes(gzip.compress(("".join(xml) + "</tv>").encode()))


if __name__ == "__main__":
    generate(Path(__file__).resolve().parents[1] / "app" / "build" / "test-streams")
