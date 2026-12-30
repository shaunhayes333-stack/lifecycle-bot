"""Check the LIVE dashboard orbit in the disposable, wallet-free Android smoke emulator."""
import os
from pathlib import Path
import re
import struct
import subprocess
import time
import xml.etree.ElementTree as ET

PKG = "com.lifecyclebot.aate"
CONFIG = "shared_prefs/bot_config.xml"
TRANSIENT_HIERARCHY_FAILURES = []
TRANSIENT_SCREENSHOT_FAILURES = []


def adb(*args, data=None, timeout=35):
    # Do not leak an earlier uiautomator stderr line into a later PASS verdict.
    # Callers still receive CalledProcessError with stderr attached, so hierarchy()
    # can retain every transient failure in the evidence artifact.
    return subprocess.run(["adb", *args], input=data, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, check=True, timeout=timeout).stdout


def record_hierarchy_failure(exc):
    raw = getattr(exc, "stderr", b"") or getattr(exc, "output", b"") or b""
    if isinstance(raw, bytes):
        raw = raw.decode(errors="replace")
    detail = " ".join(str(raw).split())[:500]
    label = f"{type(exc).__name__}"
    if isinstance(exc, subprocess.CalledProcessError):
        label += f"(exit={exc.returncode})"
    TRANSIENT_HIERARCHY_FAILURES.append(f"{label}: {detail or '-'}")
    evidence = Path(os.environ["GITHUB_WORKSPACE"]) / "device_checks_8418" / "motion_hierarchy_transients.log"
    evidence.parent.mkdir(parents=True, exist_ok=True)
    evidence.write_text("\n".join(TRANSIENT_HIERARCHY_FAILURES) + "\n")


def hierarchy():
    # Android can return a null accessibility root during the first activity transition.
    # Remove the previous dump so every observation, especially after sampling, is fresh.
    path = "/sdcard/motion.xml"
    adb("shell", "rm", "-f", path)
    try:
        adb("shell", "uiautomator", "dump", path)
        raw = adb("exec-out", "cat", path)
        root = ET.fromstring(raw)
    except (ET.ParseError, subprocess.CalledProcessError, subprocess.TimeoutExpired) as exc:
        record_hierarchy_failure(exc)
        return {}
    evidence = Path(os.environ["GITHUB_WORKSPACE"]) / "device_checks_8418" / "motion_ui.xml"
    evidence.write_bytes(raw)
    nodes = list(root.iter("node"))
    if any(node.get("text") == "Let app always run in background?" for node in nodes):
        for node in nodes:
            if node.get("text") == "Allow" and node.get("package") != PKG:
                tap(node)
                return {}
    return {node.get("resource-id", "").split("/")[-1]: node for node in nodes if node.get("package") == PKG}


def bounds(node):
    return tuple(map(int, re.findall(r"-?\d+", node.get("bounds", ""))))


def tap(node):
    left, top, right, bottom = bounds(node)
    adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def running_ring(nodes):
    control = nodes.get("btnToggle")
    mode = nodes.get("tvMode")
    ring = nodes.get("heroHealthRing")
    if (control is not None and control.get("text", "").lower() == "stop bot"
            and mode is not None and mode.get("text", "").startswith("LIVE")
            and ring is not None and ring.get("content-desc", "").startswith("Portfolio win rate")):
        return bounds(ring)
    return None


def raw_orbit_pixels(img, box):
    # Android raw RGBA screenshots carry a 12- or 16-byte header. Never accept a
    # partial payload (9862 received 25 KB of an expected 800 KB frame).
    if len(img) < 12:
        raise ValueError(f"Truncated screenshot header: {len(img)} bytes")
    w, h, fmt = struct.unpack_from("<III", img)
    header = len(img) - 4 * w * h
    left, top, right, bottom = box
    if fmt not in (1, 2) or header not in (12, 16) or not (0 <= left < right <= w and 0 <= top < bottom <= h):
        raise ValueError(f"Unexpected screenshot {w}x{h} format {fmt}, header {header}, ring {box}")
    cx, cy = (left + right) / 2, (top + bottom) / 2
    radius = min(right - left, bottom - top) / 2
    return bytes(img[header + 4 * (y * w + x) + 2] for y in range(top, bottom) for x in range(left, right)
                 if (0.82 * radius)**2 < (x + 0.5 - cx)**2 + (y + 0.5 - cy)**2 < radius**2)


def orbit_pixels(box):
    # An ADB transport failure is not a stationary frame. Retry at most twice;
    # all five samples must still be real complete frames, or the gate fails.
    last = None
    # A broken exec-out stream can repeat exit 255. The shell protocol without
    # a PTY keeps raw bytes intact and carries stderr separately on this emulator.
    for attempt in range(3):
        transport = ("exec-out",) if attempt == 0 else ("shell", "-T")
        try:
            return raw_orbit_pixels(adb(*transport, "screencap", timeout=5), box)
        except (ValueError, struct.error, subprocess.CalledProcessError, subprocess.TimeoutExpired) as exc:
            last = exc
            stderr = getattr(exc, "stderr", None) or b""
            if isinstance(stderr, bytes):
                stderr = stderr.decode(errors="replace")
            detail = " ".join(stderr.split())[:300]
            TRANSIENT_SCREENSHOT_FAILURES.append(
                f"attempt={attempt + 1} {' '.join(transport)} {type(exc).__name__}: {str(exc)[:300]} stderr={detail or '-'}"
            )
            path = Path(os.environ["GITHUB_WORKSPACE"]) / "device_checks_8418" / "motion_screenshot_transients.log"
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("\n".join(TRANSIENT_SCREENSHOT_FAILURES) + "\n")
            if attempt < 2:
                time.sleep(0.2)
    raise RuntimeError("No complete LIVE screenshot after three attempts") from last


def check_motion():
    TRANSIENT_HIERARCHY_FAILURES.clear()
    TRANSIENT_SCREENSHOT_FAILURES.clear()
    adb("shell", "am", "start", "-W", "-n", PKG + "/com.lifecyclebot.ui.MainActivity")
    deadline = time.monotonic() + 160
    tapped = False
    while time.monotonic() < deadline:
        nodes = hierarchy()
        box = running_ring(nodes)
        if box:
            break
        control = nodes.get("btnToggle")
        if control is not None and control.get("text", "").lower() == "start bot" and not tapped:
            tap(control)
            tapped = True
        time.sleep(1)
    else:
        observed = [(key, node.get("text"), node.get("content-desc")) for key, node in nodes.items()
                    if key in {"btnToggle", "tvMode", "heroHealthRing"}]
        raise RuntimeError(f"LIVE mode, Stop Bot and the visible portfolio ring did not appear together: {observed}; "
                           f"hierarchy transient failures={len(TRANSIENT_HIERARCHY_FAILURES)} "
                           f"last={TRANSIENT_HIERARCHY_FAILURES[-1:]}")
    frames = [orbit_pixels(box)]
    for delay in (0.24, 0.41, 0.62, 0.32):
        time.sleep(delay)
        frames.append(orbit_pixels(box))
    changed = [sum(abs(x-y) > 3 for x, y in zip(a, b)) for a, b in zip(frames, frames[1:])]
    after = hierarchy()
    deadline = time.monotonic() + 30
    while not after and time.monotonic() < deadline:
        time.sleep(1)
        after = hierarchy()
    if sum(n >= 8 for n in changed) < 2 or running_ring(after) != box:
        raise RuntimeError(f"No repeatable motion within the stationary LIVE ring: {box}, changed pixels {changed}")
    print(f"LIVE, Stop Bot visible; ring {box}, successive changed-pixel counts {changed}; "
          f"hierarchy transient failures={len(TRANSIENT_HIERARCHY_FAILURES)} "
          f"screenshot transient failures={len(TRANSIENT_SCREENSHOT_FAILURES)}")


def main():
    if os.environ.get("GITHUB_ACTIONS") != "true" or adb("shell", "getprop", "ro.kernel.qemu").strip() != b"1":
        raise RuntimeError("This test needs the disposable GitHub smoke emulator")
    scale = adb("shell", "settings", "get", "global", "animator_duration_scale").strip().decode()
    adb("shell", "am", "force-stop", PKG)
    original = adb("exec-out", "run-as", PKG, "cat", CONFIG)
    config = ET.fromstring(original)
    for key in ("paper_mode", "auto_trade"):
        entry = config.find(f"boolean[@name='{key}']")
        if entry is None:
            entry = ET.SubElement(config, "boolean", name=key)
        entry.set("value", "false")
    def write_config(data):
        adb("shell", "-T", "run-as", PKG, "sh", "-c", "'cat > " + CONFIG + "'", data=data)
    try:
        write_config(ET.tostring(config))
        adb("shell", "settings", "put", "global", "animator_duration_scale", "1")
        check_motion()
    finally:
        adb("shell", "am", "force-stop", PKG)
        write_config(original)
        if scale == "null":
            adb("shell", "settings", "delete", "global", "animator_duration_scale")
        else:
            adb("shell", "settings", "put", "global", "animator_duration_scale", scale)


if __name__ == "__main__":
    main()
