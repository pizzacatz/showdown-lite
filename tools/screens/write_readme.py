"""Writes docs/screens/screens.json and README.md from the notes capture.sh made beside each screenshot.

usage: python3 tools/screens/write_readme.py NOTES.json OUT_DIR APP_VERSION
"""
import json, os, sys

notes, out, version = json.load(open(sys.argv[1])), sys.argv[2], sys.argv[3]

# The screenshots are kept as 256-colour PNGs: a third of the size, and the app's flat colours lose nothing.
# (Without Pillow they are left as the emulator wrote them.)
try:
    from PIL import Image
    for n in notes:
        f = os.path.join(out, n['file'])
        Image.open(f).convert('RGB').quantize(256, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE).save(f, 'PNG', optimize=True)
except ImportError:
    pass
SRC = 'app/src/main/java/dev/showdown/lite/'
manifest = {
    "app_version": version,
    "device": "Android emulator, 945 x 1943 px, default text size, dark theme unless a screen says light",
    "data": "tools/screens/gen_fixtures.py (seeded, invented) and tools/screens/fixtures/battle.json (one recorded battle)",
    "regenerate": "tools/screens/capture.sh",
    "screens": notes,
}
json.dump(manifest, open(os.path.join(out, 'screens.json'), 'w'), ensure_ascii=False, indent=1)
open(os.path.join(out, 'screens.json'), 'a').write('\n')

md = ["# Screens\n",
      f"What Showdown Lite {version} looks like, screen by screen, for anyone (or any agent) who needs to see the app "
      "without running it. Each screenshot has a note on how you reach it, what it shows and which source files draw it. "
      "The same notes are in [`screens.json`](screens.json) for tools.\n",
      "The data is invented: the player \"Alder\", the opponents, the teams, the 127 battles and the calls come from a "
      "seeded generator, and the battle is one recording replayed by a stand-in server. None of it is anyone's real play.\n",
      "## Regenerating\n",
      "```sh\n# with an Android emulator running (it erases the app's data there; it refuses a real phone)\ntools/screens/capture.sh\n```\n",
      "The script builds the release APK if there is none, installs it, loads the fixture data, starts the stand-in "
      "server, walks the screens in a fixed order and rewrites every file in this folder. It needs `adb`, Python 3 and "
      "the `websockets` package; with Pillow installed the images are also shrunk to 256 colours.\n",
      "| Fixed | By |\n|---|---|\n"
      "| Settings, teams, history, calls | `tools/screens/gen_fixtures.py`: a fixed seed and a fixed \"now\" (2026-12-14 12:00 UTC) |\n"
      "| The battle | `tools/screens/fixtures/battle.json`, replayed by `tools/screens/fake_server.py` |\n"
      "| Clock, status bar, screen size, text size | set on the emulator for the run, then put back |\n"
      "| The order of taps | `tools/screens/capture.sh` |\n",
      "Run twice, 17 of the 30 files come out identical byte for byte. The other 13 differ slightly: the ten battle "
      "screens, because the scene is Pokémon Showdown's own web scene (its backdrop, animation frame and sprites are "
      "not under the script's control); the two scrolled pages, which can stop a few pixels apart; and the review "
      "sheet, where the text cursor blinks. The content of every screen is the same each run.\n",
      "To record a different battle, see `tools/screens/record_battle.py` (it needs a local Pokémon Showdown server).\n",
      "## The screens\n"]
for s in notes:
    md.append(f"### {s['title']}\n")
    md.append(f"<img src=\"{s['file']}\" width=\"320\" alt=\"{s['title']}\">\n")
    md.append(f"- **File:** `{s['file']}`\n- **Reached by:** {s['reached_by']}\n- **Shows:** {s['shows']}\n"
              f"- **Source:** " + ", ".join(f"[`{f}`](../../{SRC}{f})" for f in s['source']) + "\n")
open(os.path.join(out, 'README.md'), 'w').write("\n".join(md))
