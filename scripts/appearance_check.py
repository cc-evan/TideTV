"""Exercise personalisation with the local offline demo on an isolated Android TV.

Start on the second tile of the demo at 1920x1080, 320 dpi, normal font, default
auto grid, following the current channel and motion enabled. The test never opens
a subscription, reads a gallery file or confirms any wallpaper selection.
"""
import argparse
import hashlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET


NAMES = ("海岸灯塔", "云上漫游", "山间列车", "极光之夜", "风车花田", "星际旅程")
APP = "tv.tide.live"
UP, DOWN, LEFT, RIGHT, OK, BACK, MENU = 19, 20, 21, 22, 23, 4, 82
DUMP = "/data/local/tmp/tide-appearance.xml"


def exercise(device):
    if not re.fullmatch(r"emulator-\d+", device):
        raise ValueError("Use a disposable emulator only")

    def adb(*args):
        return subprocess.check_output(["adb", "-s", device, *map(str, args)], timeout=20)

    def shell(*args):
        return adb("shell", *args).decode("utf8", "replace").strip()

    def press(*keys, settle=.7):
        shell("input", "keyevent", *keys)
        time.sleep(settle)

    if not any(shell("getprop", key) == "1" for key in ("ro.boot.qemu", "ro.kernel.qemu")):
        raise ValueError("Expected emulator")

    def ui():
        for _ in range(3):
            if "dumped" in shell("uiautomator", "dump", DUMP):
                tree = ET.fromstring(adb("exec-out", "cat", DUMP))
                return [n for n in tree.iter("node") if n.get("package") == APP]
            time.sleep(.5)
        raise RuntimeError("No TV window returned by uiautomator")

    pid = shell("pidof", APP)

    def tile(index):
        nodes = ui()
        names = [n.get("text") for n in nodes]
        if "离线体验" not in names or not pid or shell("pidof", APP) != pid:
            raise RuntimeError("Expected the same process with the local demo open")
        selected = next((n for n in nodes if n.get("focused") == "true"), None)
        def value(entries, name):
            return next((n.get("text") for n in entries if n.get("resource-id") == APP+":id/"+name), None)
        if selected is None or value(selected.iter(), "name") != NAMES[index] or value(nodes, "spotName") != NAMES[index]:
            raise RuntimeError("Expected focus and large title at card " + str(index+1))
        print("PASS title and focus", index+1, flush=True)

    def has(label):
        if not any(label in n.get("text","") for n in ui()):
            raise RuntimeError("Expected " + label)

    def options():
        press(MENU, settle=1.1)
        has("外观与壁纸")
        press(MENU)
        has("显示设置")
        press(DOWN, DOWN, DOWN, settle=.35)

    def dismiss():
        press(BACK, settle=.5)
        press(BACK, settle=1.1)

    try:
        tile(1)
        press(MENU, settle=1.2)
        has("跟随频道")
        press(RIGHT, RIGHT, RIGHT, RIGHT, settle=1.3)
        has("极光之夜")
        frames = set()
        for _ in range(4):
            raw = adb("exec-out","screencap","-p")
            if not raw.startswith(b"\x89PNG"):
                raise RuntimeError("Failed to capture the emulator")
            frames.add(hashlib.sha256(raw).digest())
            time.sleep(.36)
        if len(frames) < 2:
            raise RuntimeError("Motion not detected, check device and app motion settings")
        print("PASS moving preview", len(frames), "distinct samples", flush=True)
        press(BACK, settle=1.1)
        tile(1)
        options()
        has("自动")
        press(RIGHT)
        has("横向海报")
        dismiss()
        tile(1)
        for _ in range(3):
            for _ in range(4):
                press(RIGHT,settle=.38)
            tile(5)
            for _ in range(4):
                press(LEFT,settle=.38)
            tile(1)
        press(OK,settle=2.0)
        if "PlayerActivity" not in shell("dumpsys", "activity", "top"):
            raise RuntimeError("Did not open the player")
        press(BACK,settle=1.15)
        tile(1)
        options()
        has("横向海报")
        press(LEFT)
        has("自动")
        dismiss()
        tile(1)
        print("PASS 24 horizontal moves, same process, player return, grid restored")
    finally:
        shell("rm","-f",DUMP)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--device", required=True)
    exercise(parser.parse_args().device)
