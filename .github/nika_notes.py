# Nika: writes the release notes of a build. One line per commit: "- <7 characters of the hash> <uk>§§<ru>§§<en>".
# The updater of the app shows the text of the newest commit only, in the language of the phone.
import re
import subprocess
import sys

mode = sys.argv[1] if len(sys.argv) > 1 else "nika"
SEP = "§§"
raw = subprocess.run(["git", "log", "-n", "50", "--pretty=format:%x1e%H%x1f%B"], capture_output=True, text=True).stdout
out = []
for rec in raw.split("\x1e"):
    rec = rec.strip()
    if not rec:
        continue
    head, _, body = rec.partition("\x1f")
    short = head.strip()[:7]
    lines = [l.strip() for l in body.strip().splitlines() if l.strip()]
    if not short or not lines:
        continue
    subject = lines[0]
    ru = ""
    en = ""
    app = ""
    for l in lines[1:]:
        low = l.lower()
        if low.startswith("ru:"):
            ru = l[3:].strip()
        elif low.startswith("en:"):
            en = l[3:].strip()
        elif low.startswith("app:"):
            app = l[4:].strip().lower()
    uk = ""
    if re.search("[іїєґІЇЄҐ]", subject) or (ru and re.search("[\u0400-\u04FF]", subject)):
        uk = subject
    elif re.search("[Ѐ-ӿ]", subject):
        if not ru:
            ru = subject
    elif not en:
        en = subject
    text = "-"
    if (mode == "smartkey") == (app == "smartkey") and (uk or ru or en):
        text = SEP.join([uk, ru, en])
    out.append("- " + short + " " + text)
sys.stdout.buffer.write(("\n".join(out) + "\n").encode("utf-8"))
