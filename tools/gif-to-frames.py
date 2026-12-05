#!/usr/bin/env python3
"""Convert a GIF or video into numbered menu background frames.

Usage:
  python3 tools/gif-to-frames.py <input.gif|input.mp4|...> [out_dir] [fps] [max_width]

Default out_dir: <PrismLauncher instance>/minecraft/config/hhfps/menu_bg_frames
(or pass any folder). Frames are resized to max_width (default 1280) and written as
frame_0000.png ...
"""
import os
import subprocess
import sys
import tempfile

from PIL import Image, ImageSequence

DEFAULT_OUT = "/home/lee/.local/share/PrismLauncher/instances/hhfps/minecraft/config/hhfps/menu_bg_frames"


def main() -> None:
    src = sys.argv[1]
    out_dir = sys.argv[2] if len(sys.argv) > 2 else DEFAULT_OUT
    fps = float(sys.argv[3]) if len(sys.argv) > 3 else 15.0
    max_w = int(sys.argv[4]) if len(sys.argv) > 4 else 1280
    os.makedirs(out_dir, exist_ok=True)

    if src.lower().endswith(".gif"):
        im = Image.open(src)
        frames = [f.convert("RGB") for f in ImageSequence.Iterator(im)]
    else:
        tmp = tempfile.mkdtemp()
        subprocess.run(
            ["ffmpeg", "-y", "-loglevel", "error", "-i", src, "-vf", f"fps={fps}", os.path.join(tmp, "f_%05d.png")],
            check=True,
        )
        frames = [Image.open(os.path.join(tmp, f)).convert("RGB") for f in sorted(os.listdir(tmp)) if f.endswith(".png")]

    n = 0
    for frame in frames:
        if frame.width > max_w:
            h = int(frame.height * max_w / frame.width)
            frame = frame.resize((max_w, h), Image.LANCZOS)
        frame.save(os.path.join(out_dir, f"frame_{n:04d}.png"), optimize=True)
        n += 1
    print(f"wrote {n} frames to {out_dir}")


if __name__ == "__main__":
    main()
