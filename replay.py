"""Read turn cues from a local replay of the calibrated yellow-seat layout.

Run with Python 3, Pillow, and ffmpeg. Timestamps use seconds from video start.
Coordinates are normalized from the supplied 720 x 1640 portrait recording.
"""

import argparse
import io
import subprocess
from pathlib import Path

from PIL import Image


# Both dice matter: a gray flat die can still be the active player's die.
DICE_BOXES = ((184, 1270, 316, 1403), (400, 371, 541, 511))
RESULT_BOX = (32, 433, 686, 1280)
REFERENCE_TIMES = {
    "roll": (5.0, 49.5),
    "select": (8.5, 43.0),
    "wait": (15.0, 45.0, 46.0, 47.5),
    "finished": (310.0,),
}


def frame_at(video: Path, seconds: float) -> Image.Image:
    raw = subprocess.check_output(
        ["ffmpeg", "-v", "error", "-ss", str(seconds), "-i", str(video),
         "-frames:v", "1", "-f", "image2pipe", "-vcodec", "png", "-"]
    )
    if not raw:
        raise ValueError(f"No frame at {seconds:g}s")
    with Image.open(io.BytesIO(raw)) as image:
        return image.convert("RGB").resize((720, 1640))


def signature(image: Image.Image, boxes: tuple) -> bytes:
    return b"".join(
        image.crop(box).resize((24, 24), Image.Resampling.BILINEAR).tobytes()
        for box in boxes
    )


def distance(first: bytes, second: bytes) -> float:
    return sum(abs(a - b) for a, b in zip(first, second)) / len(first)


def die_cues(die: bytes) -> tuple[bool, bool]:
    pixels = list(zip(die[::3], die[1::3], die[2::3]))
    bright = sum(min(pixel) >= 160 for pixel in pixels)
    outline = sum(g >= 100 and g - b >= 30 and 2 * g - r - b >= 35
                  for r, g, b in pixels)
    return bright >= 100, outline >= 20


class ReplayReader:
    def __init__(self, calibration: Path):
        self.templates = {
            label: [
                signature(frame_at(calibration, seconds),
                          (RESULT_BOX,) if label == "finished" else DICE_BOXES)
                for seconds in times
            ]
            for label, times in REFERENCE_TIMES.items()
        }

    def classify(self, frame: Image.Image) -> str:
        result = signature(frame, (RESULT_BOX,))
        if distance(result, self.templates["finished"][0]) < 12:
            return "finished"

        dice = signature(frame, DICE_BOXES)
        midpoint = len(dice) // 2
        own_bright, own_outline = die_cues(dice[:midpoint])
        opponent_bright, opponent_outline = die_cues(dice[midpoint:])
        if opponent_bright or opponent_outline:
            return "unclear" if own_bright or own_outline else "wait"
        if own_bright:
            return "roll"
        if own_outline:
            return "select"

        ranked = sorted(
            (min(distance(dice, reference) for reference in templates), label)
            for label, templates in self.templates.items()
            if label != "finished"
        )
        (best_distance, label), (next_distance, _) = ranked[:2]
        if label != "wait" or best_distance > 30 or next_distance - best_distance < 3:
            return "unclear"
        return label


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("calibration", type=Path, help="Original reference recording")
    parser.add_argument("--video", type=Path, help="Recording to inspect")
    parser.add_argument("--at", nargs="+", type=float, required=True)
    arguments = parser.parse_args()
    reader = ReplayReader(arguments.calibration)
    video = arguments.video or arguments.calibration
    for seconds in arguments.at:
        print(f"{seconds:6.1f}s  {reader.classify(frame_at(video, seconds))}")


if __name__ == "__main__":
    main()
