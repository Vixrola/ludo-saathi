"""Locate visible pawns on the calibrated 15 by 15 board."""

from collections import Counter
from pathlib import Path
from replay import frame_at


def patch(image, row, column, stacked=False):
    x = round(50 + column * 44.25)
    y = round(577 + row * 44.25)
    offsets_x = (-10, -7, -4, 0, 4, 7, 10) if stacked else (-4, 0, 4)
    offsets_y = (-22, -19, -15, -11, -5, 0, 4) if stacked else (-29, -25, -20, -13, -6, 0, 5)
    return [image.getpixel((x + dx, y + dy))
            for dy in offsets_y
            for dx in offsets_x]


def distance(a, b):
    return sum(abs(i - j) for p, q in zip(a, b) for i, j in zip(p, q)) / (3 * len(a))


class BoardReader:
    def __init__(self, calibration, highlighted=None):
        self.yellow_pairs = [patch(calibration, 13, 6, stacked=True)]
        self.templates = {
            "yellow": [patch(calibration, 8, 2)],
            "red": [patch(calibration, 6, 10)],
        }

        if highlighted is not None:
            self.yellow_pairs.append(patch(highlighted, 13, 6, stacked=True))
            self.templates["yellow"].append(patch(highlighted, 1, 6))
            self.templates["red"].append(patch(highlighted, 14, 6))

    def locate(self, image):
        found = {"yellow": [], "red": []}
        for row in range(15):
            for col in range(15):
                if (6 <= row <= 8) == (6 <= col <= 8):
                    continue
                pair = patch(image, row, col, stacked=True)
                if any(distance(pair, ref) < 17 for ref in self.yellow_pairs):
                    found["yellow"].extend([(row, col)] * 2)
                    continue
                sample = patch(image, row, col)
                for color, references in self.templates.items():
                    if any(distance(sample, ref) < 22 for ref in references):
                        found[color].append((row, col))
        return found

    def locate_replay(self, video, seconds):
        current = self.locate(frame_at(video, seconds))
        if seconds < 0.25:
            return current
        before = self.locate(frame_at(video, seconds - 0.25))
        try:
            after = self.locate(frame_at(video, seconds + 0.25))
        except ValueError:
            return current
        for color, positions in current.items():
            prior, following = Counter(before[color]), Counter(after[color])
            # Restore a flickering pawn only across matching board layouts.
            if prior == following and Counter(positions) <= prior:
                current[color] = sorted(prior.elements())
        return current


if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    parser.add_argument("video", type=Path)
    parser.add_argument("seconds", type=float, nargs="+")
    args = parser.parse_args()
    reader = BoardReader(frame_at(args.reference, 60), frame_at(args.reference, 62))
    for seconds in args.seconds:
        print(seconds, reader.locate_replay(args.video, seconds))
