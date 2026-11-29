#!/usr/bin/env python3
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from datetime import datetime

PKG = "com.terrasync.app"
STAMP = datetime.now().strftime("%Y%m%d_%H%M%S")
OUT_MP4 = f"/sdcard/Movies/TerraSync_Audit_{STAMP}.mp4"
BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


def rish(cmd: str, timeout: int = 12) -> str:
    res = subprocess.run(
        ["rish", "-c", cmd],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        timeout=timeout,
    )
    return res.stdout


def check_shizuku():
    try:
        out = rish("id", timeout=5)
        if "uid=" not in out:
            raise RuntimeError(out)
    except Exception as e:
        print(f"[!] Shizuku (rish) is not ready: {e}")
        print("    Start Shizuku and ensure `rish` is in your Termux PATH.")
        sys.exit(1)


def get_screen_size():
    out = rish("wm size")
    m = re.findall(r"(\d+)x(\d+)", out)
    if not m:
        return 1080, 2400
    w, h = map(int, m[-1])
    return w, h


def calc_record_size(w: int, h: int):
    # Scale to 720p width, rounded to multiples of 16 for hardware encoder safety
    rw = 720
    rh = int(round((h * (rw / w)) / 16.0)) * 16
    return rw, rh


def dump_ui():
    try:
        xml_text = rish(
            "rm -f /data/local/tmp/ts_ui.xml && "
            "uiautomator dump /data/local/tmp/ts_ui.xml >/dev/null 2>&1 && "
            "cat /data/local/tmp/ts_ui.xml",
            timeout=10,
        )
        start = xml_text.find("<?xml")
        if start == -1:
            start = xml_text.find("<hierarchy")
        if start == -1:
            return None
        return ET.fromstring(xml_text[start:])
    except Exception:
        return None


def parse_center(bounds_str: str):
    m = BOUNDS_RE.match(bounds_str or "")
    if not m:
        return None
    x1, y1, x2, y2 = map(int, m.groups())
    if x2 <= x1 or y2 <= y1:
        return None
    return (x1 + x2) // 2, (y1 + y2) // 2, (x1, y1, x2, y2)


def find_nodes(root, id_keys=(), text_keys=(), desc_keys=(), clickable_only=False):
    if root is None:
        return []
    hits = []
    for node in root.iter("node"):
        if clickable_only and node.attrib.get("clickable") != "true":
            continue
        rid = (node.attrib.get("resource-id") or "").lower()
        txt = (node.attrib.get("text") or "").lower()
        dsc = (node.attrib.get("content-desc") or "").lower()
        ok = False
        if id_keys and any(k.lower() in rid for k in id_keys):
            ok = True
        if text_keys and any(k.lower() in txt for k in text_keys):
            ok = True
        if desc_keys and any(k.lower() in dsc for k in desc_keys):
            ok = True
        if ok:
            c = parse_center(node.attrib.get("bounds", ""))
            if c:
                hits.append((c[0], c[1], c[2], node.attrib))
    return hits


def tap(x: int, y: int, pause: float = 1.4):
    rish(f"input tap {x} {y}")
    time.sleep(pause)


def swipe(x1: int, y1: int, x2: int, y2: int, ms: int = 450, pause: float = 1.0):
    rish(f"input swipe {x1} {y1} {x2} {y2} {ms}")
    time.sleep(pause)


def back(pause: float = 1.2):
    rish("input keyevent 4")
    time.sleep(pause)


def tap_match(id_keys=(), text_keys=(), desc_keys=(), pause: float = 1.5, index: int = 0) -> bool:
    root = dump_ui()
    hits = find_nodes(root, id_keys=id_keys, text_keys=text_keys, desc_keys=desc_keys)
    if len(hits) > index:
        x, y, _, _ = hits[index]
        tap(x, y, pause=pause)
        return True
    return False


def main():
    check_shizuku()
    W, H = get_screen_size()
    rw, rh = calc_record_size(W, H)
    print(f"[*] Screen: {W}x{H} -> Recording at {rw}x{rh}")
    print(f"[*] Output: {OUT_MP4}")

    # Stop TerraSync first so we capture a fresh launch
    rish(f"am force-stop {PKG}")
    time.sleep(0.8)

    rec_cmd = f"screenrecord --size {rw}x{rh} --bit-rate 3500000 --time-limit 120 {OUT_MP4}"
    rec_proc = subprocess.Popen(["rish", "-c", rec_cmd])
    time.sleep(1.0)

    try:
        # 1. Fresh launch + map movement + My Location
        print("[1/8] Launching TerraSync & testing map movement...")
        rish(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1")
        time.sleep(4.0)

        # Double-tap center twice to zoom in smoothly
        cx, cy = W // 2, H // 2
        for _ in range(2):
            rish(f"input tap {cx} {cy} && sleep 0.12 && input tap {cx} {cy}")
            time.sleep(1.4)

        # Pan map right then down-left
        swipe(int(W * 0.72), int(H * 0.48), int(W * 0.28), int(H * 0.48), 450, 1.0)
        swipe(int(W * 0.35), int(H * 0.38), int(W * 0.65), int(H * 0.62), 450, 1.0)

        # Tap My Location button
        tap_match(
            id_keys=("btnMyLocation", "btnLocation", "my_location"),
            desc_keys=("my location", "location", "gps"),
            pause=2.0,
        )

        # 2. Bookmarks, Folder ⋮ menu, open folder & open a Pin Card
        print("[2/8] Opening Bookmarks, folder menu & pin list...")
        opened_bm = tap_match(
            id_keys=("btnBookmarks", "btnFolders", "navBookmarks", "bookmarks"),
            text_keys=("bookmarks", "folders"),
            desc_keys=("bookmarks", "folders"),
            pause=2.0,
        )
        if opened_bm:
            # Scroll Bookmarks briefly
            swipe(cx, int(H * 0.65), cx, int(H * 0.35), 400, 1.2)
            swipe(cx, int(H * 0.35), cx, int(H * 0.65), 400, 1.2)

            # Tap 3-dots menu on first folder (usually right-side icon near y~25%-35% or desc "more"/"menu")
            if tap_match(desc_keys=("more", "options", "menu"), id_keys=("btnMore", "menu"), pause=2.0):
                # Also preview Split / Dispatch Teams dialog from folder menu
                if tap_match(text_keys=("split", "dispatch", "team"), pause=2.0):
                    swipe(cx, int(H * 0.7), cx, int(H * 0.35), 450, 1.4)
                    if not tap_match(text_keys=("cancel",), pause=1.2):
                        back()
                else:
                    back()

            # Open first folder row (tap where "bookmarks" subtitle appears)
            if tap_match(text_keys=("bookmarks",), index=1, pause=2.0):
                swipe(cx, int(H * 0.7), cx, int(H * 0.35), 450, 1.2)
                # Tap first pin in the list to open Pin Card on map
                tap(cx, int(H * 0.32), pause=2.2)

                # 3. Inspect Pin Card & scroll to bottom
                print("[3/8] Inspecting Pin Card...")
                swipe(cx, int(H * 0.80), cx, int(H * 0.30), 500, 1.8)
                back(1.4)
            else:
                back(1.2)

        # 4. Filter Pins & Active Pill
        print("[4/8] Testing Filter Pins & active pill...")
        if tap_match(
            id_keys=("btnStatusFilter", "btnFilter", "filter"),
            desc_keys=("filter",),
            pause=2.0,
        ):
            # Toggle Pending or Done, then scroll to see Team chips
            tap_match(text_keys=("pending",), pause=1.2)
            swipe(cx, int(H * 0.78), cx, int(H * 0.45), 400, 1.4)
            back(1.8)
            # Tap active filter pill to reset
            tap_match(id_keys=("btnSentToggle",), text_keys=("pending", "done", "issue", "unsent"), pause=1.6)

        # 5. Search
        print("[5/8] Testing Search...")
        if tap_match(
            id_keys=("btnSearch", "search"),
            desc_keys=("search",),
            text_keys=("search",),
            pause=1.6,
        ):
            rish("input text 10")
            time.sleep(2.0)
            back(0.8)
            back(1.2)

        # 6. Lasso UI bar
        print("[6/8] Showing Lasso UI...")
        if tap_match(id_keys=("btnLasso", "lasso"), desc_keys=("lasso",), pause=2.0):
            # Turn lasso back off
            tap_match(id_keys=("btnLasso", "lasso"), desc_keys=("lasso",), pause=1.2)

        # 7. Excel/CSV Importer (open Bookmarks -> + -> try selecting an xlsx/csv)
        print("[7/8] Testing Import / Sheet Filter dialog...")
        if tap_match(
            id_keys=("btnBookmarks", "btnFolders", "bookmarks"),
            text_keys=("bookmarks",),
            desc_keys=("bookmarks",),
            pause=1.6,
        ):
            if tap_match(id_keys=("btnAdd", "btnImport", "import"), desc_keys=("import", "add"), text_keys=("+",), pause=2.0):
                # Look for any visible .xlsx or .csv file in picker
                if tap_match(text_keys=(".xlsx", ".csv"), pause=3.0):
                    # Hold on column mapping dialog, then tap Filter Rows -> Zone
                    swipe(cx, int(H * 0.65), cx, int(H * 0.40), 400, 1.4)
                    if tap_match(text_keys=("filter rows", "all rows"), pause=1.6):
                        if tap_match(text_keys=("zone",), pause=2.2):
                            if not tap_match(text_keys=("clear", "cancel"), pause=1.0):
                                back(1.0)
                        else:
                            back(1.0)
                    if not tap_match(text_keys=("cancel",), pause=1.2):
                        back(1.2)
                else:
                    back(1.2)
            back(1.2)

        # 8. Settings + Light/Dark theme switch
        print("[8/8] Testing Settings & theme toggle...")
        if tap_match(
            id_keys=("btnSettings", "settings"),
            desc_keys=("settings", "menu"),
            text_keys=("settings",),
            pause=2.0,
        ):
            swipe(cx, int(H * 0.72), cx, int(H * 0.30), 500, 1.4)
            # Try tapping Theme / Dark / Light row
            if tap_match(text_keys=("dark", "light", "theme", "appearance"), pause=1.8):
                # If a theme chooser dialog popped up, pick opposite option
                tap_match(text_keys=("dark", "night"), pause=1.5)
            back(1.5)
            # Show map in switched theme for 3 seconds
            time.sleep(3.0)

    except KeyboardInterrupt:
        print("\n[!] Interrupted by user — finalizing video cleanly...")
    finally:
        print("[*] Stopping screenrecord cleanly...")
        try:
            rish("pkill -2 screenrecord || killall -2 screenrecord")
        except Exception:
            pass
        try:
            rec_proc.wait(timeout=6)
        except Exception:
            rec_proc.terminate()
        time.sleep(1.5)
        # Notify Android MediaStore so video appears in Gallery immediately
        rish(f"am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://{OUT_MP4} >/dev/null 2>&1")
        print(f"[✓] Done! Video saved to:\n    {OUT_MP4}")


if __name__ == "__main__":
    main()
