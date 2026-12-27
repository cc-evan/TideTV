"""Exercise the local live_lab.py fixture on a disposable Android TV emulator.

Open /playlist.m3u with only its six channels and display Playback information
before invoking this script. No app install, private URLs or device data export.
"""
import argparse
import re
import subprocess
import time
from statistics import median
from xml.etree import ElementTree as ET

NAMES = [s + "频道" for s in ("海岸", "旅行", "山川", "极地", "风光", "探索")]


def run(serial, rounds, interval=3.0):
    if not re.fullmatch(r"emulator-\d+", serial):
        raise ValueError("Tests are restricted to emulator serials.")
    def shell(*args):
        return subprocess.check_output(["adb", "-s", serial, "shell", *map(str, args)],
                                       timeout=18).decode("utf-8", "replace").strip()
    def press(code):
        shell("input", "keyevent", code)
    def inspect():
        # Never log the hierarchy. Only allow channels from the local fixture.
        # UiTestAutomationBridge can report a null root during an OS window change.
        # Only retry a missing dump. Never repeat key presses or ignore a failed assertion.
        for attempt in range(3):
            output = shell("uiautomator", "dump", "/data/local/tmp/tide-soak.xml")
            if "dumped" in output:
                break
            if attempt < 2:
                time.sleep(.5)
        else:
            raise RuntimeError("Failed to read emulator UI after three attempts.")
        root = ET.fromstring(shell("cat", "/data/local/tmp/tide-soak.xml"))
        value = next((n.get("text", "") for n in root.iter("node")
                      if n.get("package") == "tv.tide.live" and
                      "协议　HTTP · 本机" in n.get("text", "").splitlines()), "")
        name = next((x for x in NAMES if "频道　"+x in value), None)
        if not name or "状态　播放中" not in value:
            raise RuntimeError("Expected Playback information for local live_lab.py")
        match = re.search(r"首帧　(\d+) ms（([^）]+)）", value)
        if not match: raise RuntimeError("No measured frame")
        pss = int(re.search(r"\bTOTAL\s+(\d+)", shell("dumpsys", "meminfo", "tv.tide.live"))[1])
        if shell("pidof", "tv.tide.live") != pid:
            raise RuntimeError("App process changed during inspection.")
        return NAMES.index(name), int(match[1]), match[2], pss

    if shell("getprop", "ro.kernel.qemu") != '1' and shell("getprop", "ro.boot.qemu") != '1':
        raise RuntimeError("Expected an emulator")
    pid = shell("pidof", "tv.tide.live")
    if not pid: raise RuntimeError("Start TideTV on the emulator")
    expected, _, _, baseline = inspect()
    pss_list = [baseline]
    start = time.monotonic()
    print("step,seconds,channel,frame_ms,mode,pss_kib", flush=True)
    print(f"0,0,{expected+1},-,baseline,{baseline}", flush=True)
    press(4)
    steps = 0
    for cycle in range(rounds):
        # Same net displacement. Alternate cold direction changes with repeated zaps.
        directions = ([1]*7 + [-1]*5 if cycle % 2 == 0 else [1,-1]*4 + [1,1,1,-1])
        for delta in directions:
            press(20 if delta > 0 else 19)
            expected = (expected + delta) % len(NAMES)
            steps += 1
            time.sleep(interval)
        if shell("pidof", "tv.tide.live") != pid:
            raise RuntimeError("App process changed")
        press(165)
        time.sleep(.48)
        actual, ms, mode, pss = inspect()
        press(4)
        if actual != expected:
            raise RuntimeError(f"expected {expected+1}, got {actual+1}, step {steps}")
        pss_list.append(pss)
        print(f"{steps},{time.monotonic()-start:.1f},{actual+1},{ms},{mode},{pss}", flush=True)
    print(f"PASS {steps} presses, {rounds} checkpoints, same process; "
          f"PSS samples min/median/max KiB = {min(pss_list)}/{median(pss_list)}/{max(pss_list)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--device", required=True)
    parser.add_argument("--rounds", type=int, default=12)
    parser.add_argument("--interval", type=float, default=3.0, help="Seconds between channel changes (0.25 to 10).")
    args = parser.parse_args()
    if not 1 <= args.rounds <= 100: raise SystemExit("Choose 1–100 rounds.")
    if not 0.25 <= args.interval <= 10: raise SystemExit("Choose an interval from 0.25 to 10 seconds.")
    run(args.device, args.rounds, args.interval)
