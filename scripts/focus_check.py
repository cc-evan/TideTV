"""Repeat a D-pad test on the six-channel offline demo of a disposable Android TV.

Use a 1920x1080 TV emulator, density 320, font scale 1.0, grid view.
Focus the second card (balloons) before running. For the older UI add --classic.
Only aggregate frame timings and the test result are printed.
"""

import argparse
import re
import subprocess
import time
from xml.etree import ElementTree as ET

APP = "tv.tide.live"
NAMES = ["海岸灯塔", "云上漫游", "山间列车", "极光之夜", "风车花田", "星际旅程"]
ROUTE = [22, 20, 21, 21, 19, 22]
DUMP = "/data/local/tmp/tide-focus.xml"


def exercise(device, classic):
    if not re.fullmatch(r"emulator-\d+", device):
        raise ValueError("Only use an isolated Android TV emulator.")

    def adb(*args):
        return subprocess.check_output(
            ["adb", "-s", device, *map(str, args)], timeout=20
        ).decode("utf-8", "replace").strip()

    def shell(*args):
        return adb("shell", *args)

    if not any(shell("getprop", prop) == "1" for prop in ("ro.kernel.qemu", "ro.boot.qemu")):
        raise RuntimeError("Expected an emulator.")

    def read_field(node, name):
        for child in node.iter("node"):
            if child.get("resource-id") == f"{APP}:id/{name}":
                return child.get("text")
        return None

    def check():
        for _ in range(3):
            if "dumped" in shell("uiautomator", "dump", DUMP):
                break
            time.sleep(.5)
        else:
            raise RuntimeError("Could not read the test UI.")
        root = ET.fromstring(adb("exec-out", "cat", DUMP))
        app = [n for n in root.iter("node") if n.get("package") == APP]
        active = next((n for n in app if n.get("focused") == "true"), None)
        if active is None or not any(n.get("text") == "离线体验" for n in app):
            raise RuntimeError("Open the offline demo in TideTV.")
        if read_field(active, "name") != NAMES[1]:
            raise RuntimeError("Expected focus on the second demo card.")
        if not classic and read_field(root, "spotName") != NAMES[1]:
            raise RuntimeError("Check that the spotlight is enabled and matches focus.")

    def stats(label):
        report = shell("dumpsys", "gfxinfo", APP)
        metrics = [s.strip() for s in report.splitlines()
                   if re.search(r"^Total frames rendered|^Janky frames|^\d+th percentile", s)]
        print(label, ", ".join(metrics), flush=True)

    try:
        check()
        pid = shell("pidof", APP)
        if not pid:
            raise RuntimeError("The app must be running.")
        shell("dumpsys", "gfxinfo", APP, "reset")
        for i in range(5):
            for key in ROUTE:
                shell("input", "keyevent", key)
                time.sleep(.43)
            if i == 2:
                check()
        time.sleep(.8)
        stats("walk")
        check()

        shell("dumpsys", "gfxinfo", APP, "reset")
        for _ in range(15):
            shell("input", "keyevent", *ROUTE)
            time.sleep(.1)
        time.sleep(.75)
        stats("burst")
        check()
        if shell("pidof", APP) != pid:
            raise RuntimeError("TideTV restarted during the test.")
        print("PASS 30 spaced and 90 rapid directional presses, focus at 002, same process")
    finally:
        shell("rm", "-f", DUMP)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--device", required=True)
    parser.add_argument("--classic", action="store_true", help="Check the 1.2.0 layout.")
    args = parser.parse_args()
    exercise(args.device, args.classic)
