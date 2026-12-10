#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Builds core/src/main/resources/trivia/questions.json from an Open Trivia Database download.

The questions are from the Open Trivia Database (https://opentdb.com), CC BY-SA 4.0. Usage:
  build_bank.py opentdb.json core/src/main/resources/trivia/questions.json
where opentdb.json is a list of the API's results (url3986-decoded).
"""
import hashlib, json, sys

NAMES = {  # shorter, friendlier category names
    "Entertainment: Books": "Books", "Entertainment: Film": "Film", "Entertainment: Music": "Music",
    "Entertainment: Musicals & Theatres": "Musicals & Theatre", "Entertainment: Television": "Television",
    "Entertainment: Video Games": "Video Games", "Entertainment: Board Games": "Board Games",
    "Science & Nature": "Science & Nature", "Science: Computers": "Computers", "Science: Mathematics": "Maths",
    "Science: Gadgets": "Gadgets", "Entertainment: Comics": "Comics",
    "Entertainment: Japanese Anime & Manga": "Anime & Manga", "Entertainment: Cartoon & Animations": "Cartoons",
}
LEVEL = {"easy": 0, "medium": 1, "hard": 2}

src, out = sys.argv[1], sys.argv[2]
seen, bank = set(), []
for q in json.load(open(src)):
    text = q["question"].strip()
    if not text or text in seen or not q["incorrect_answers"]:
        continue
    seen.add(text)
    bank.append({
        "c": NAMES.get(q["category"], q["category"]),
        "d": LEVEL.get(q["difficulty"], 1),
        "q": text,
        "a": q["correct_answer"].strip(),
        "w": [w.strip() for w in q["incorrect_answers"]],
        "i": hashlib.sha256(text.encode()).hexdigest()[:12],
    })
bank.sort(key=lambda x: (x["c"], x["d"], x["q"]))
assert len({b["i"] for b in bank}) == len(bank), "id clash"
json.dump(bank, open(out, "w"), ensure_ascii=False, separators=(",", ":"))
cats = {}
for b in bank:
    cats[b["c"]] = cats.get(b["c"], 0) + 1
print(len(bank), "questions;", ", ".join(f"{c} {n}" for c, n in sorted(cats.items(), key=lambda x: -x[1])))
