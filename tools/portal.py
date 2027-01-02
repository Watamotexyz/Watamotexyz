"""Draws the portal of the theme as Android vector drawables.

    python3 tools/portal.py app/src/main/res
"""
import math
import sys
from pathlib import Path

MIDDLE = 54.0  # of a picture of 108 by 108, as launcher icons want it


def edge(angle, seed):
    """How far the bubbling edge goes, around 1."""
    return 1 + 0.035 * math.sin(7 * angle + seed) + 0.025 * math.sin(11 * angle + 2.1 * seed) + 0.018 * math.sin(17 * angle - seed)


def shape(points):
    return "M" + "L".join(f"{x:.1f},{y:.1f}" for x, y in points) + "z"


def at(angle, radius):
    return MIDDLE + radius * math.cos(angle), MIDDLE + radius * math.sin(angle)


def blob(radius, seed, steps=120):
    return shape(at(a, radius * edge(a, seed)) for a in (2 * math.pi * i / steps for i in range(steps)))


def arm(radius, start, turns, width, steps=44):
    """A spiral that is thin at both ends."""
    sides = ([], [])
    for i in range(steps + 1):
        t = i / steps
        angle = start + turns * 2 * math.pi * t
        far = radius * (0.10 + 0.80 * t ** 0.85)
        half = width * radius * math.sin(math.pi * min(1, t * 0.96 + 0.02)) ** 0.8 * (0.35 + 0.65 * t)
        wave = 1 + 0.25 * math.sin(9 * t * math.pi + start)
        sides[0].append(at(angle, far + half * wave))
        sides[1].append(at(angle, far - half))
    return shape(sides[0] + sides[1][::-1])


def drops(radius):
    """Splashes around the edge."""
    out = ""
    for angle, far, size in ((0.5, 1.13, 0.035), (1.9, 1.15, 0.045), (2.6, 1.12, 0.025), (3.9, 1.14, 0.04), (5.2, 1.13, 0.03), (5.9, 1.16, 0.022)):
        x, y = at(angle, radius * far)
        r = radius * size
        out += f"M{x - r:.1f},{y:.1f}a{r:.1f},{r:.1f} 0,1 0,{2 * r:.1f} 0a{r:.1f},{r:.1f} 0,1 0,{-2 * r:.1f} 0z"
    return out


def portal(radius):
    paths = [
        ("#1E7A2B", blob(radius, 0.4)), ("#1E7A2B", drops(radius)),
        ("#3FB53A", blob(radius * 0.93, 1.7)), ("#7BD63F", blob(radius * 0.80, 3.1)),
    ]
    paths += [("#2C9A35", arm(radius, k * 2 * math.pi / 3, 0.85, 0.085)) for k in range(3)]
    paths += [("#D2F76A", arm(radius, (k + 0.5) * 2 * math.pi / 3, 0.85, 0.050)) for k in range(3)]
    paths += [("#E9FFB0", blob(radius * 0.17, 5.0)), ("#FFFFFF", blob(radius * 0.08, 2.0))]
    return paths


def vector(paths, size, tall=1.0):
    """tall: height for a width of 1"""
    body = "".join(f'    <path android:fillColor="{color}" android:pathData="{data}" />\n' for color, data in paths)
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Made by tools/portal.py -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{size}dp"
    android:height="{size * tall:.0f}dp"
    android:viewportWidth="108"
    android:viewportHeight="{108 * tall:.0f}">
{body}</vector>
"""


def stars(count, tall):
    seed, out = 7, {"#FFFFFF": "", "#B7E4F9": "", "#F0E14A": ""}
    for i in range(count):
        values = []
        for _ in range(3):
            seed = (seed * 1103515245 + 12345) % 2 ** 31
            values.append(seed / 2 ** 31)
        r = 0.25 + 0.4 * values[2]
        color = ("#FFFFFF", "#B7E4F9", "#FFFFFF", "#F0E14A")[i % 4]
        out[color] += f"M{values[0] * 108 - r:.1f},{values[1] * 108 * tall:.1f}a{r:.2f},{r:.2f} 0,1 0,{2 * r:.2f} 0a{r:.2f},{r:.2f} 0,1 0,{-2 * r:.2f} 0z"
    return list(out.items())


def main(res):
    (res / "drawable").mkdir(exist_ok=True)
    (res / "drawable" / "portal.xml").write_text(vector(portal(44), 108))
    sky = [("#0B1026", "M0,0h108v108h-108z")] + stars(26, 1)
    (res / "drawable" / "stars.xml").write_text(vector(stars(40, 2.2), 360, 2.2))
    (res / "mipmap-xxhdpi" / "ic_launcher.xml").write_text(vector(sky + portal(38), 108))


main(Path(sys.argv[1]))
