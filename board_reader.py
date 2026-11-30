"""Locate single visible pawns on the calibrated 15 by 15 board."""

from pathlib import Path
from replay import frame_at


def patch(image, row, column):
    x = round(50 + column * 44.25)
    y = round(577 + row * 44.25)
    return [image.getpixel((x + dx, y + dy))
            for dy in (-29, -25, -20, -13, -6, 0, 5)
            for dx in (-4, 0, 4)]


def distance(a, b):
    return sum(abs(i - j) for p, q in zip(a, b) for i, j in zip(p, q)) / (3 * len(a))


class BoardReader:
    def __init__(self, calibration):
        self.templates = {
            "yellow": patch(calibration, 8, 2),
            "red": patch(calibration, 6, 10),
        }

    def locate(self, image):
        found = {"yellow": [], "red": []}
        for row in range(15):
            for col in range(15):
                if (6 <= row <= 8) == (6 <= col <= 8):
                    continue
                sample = patch(image, row, col)
                for color, reference in self.templates.items():
                    if distance(sample, reference) < 22:
                        found[color].append((row, col))
        return found


if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("video", type=Path)
    parser.add_argument("seconds", type=float, nargs="+")
    args = parser.parse_args()
    reader = BoardReader(frame_at(args.reference, 60))
    for seconds in args.seconds:
        print(seconds, reader.locate(frame_at(args.video, seconds)))
