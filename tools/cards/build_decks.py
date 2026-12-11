#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Builds core/src/main/resources/play/cards.json (Crimes Against Productivity) from JSON Against Humanity's
cah-all-full.json (CC BY-NC-SA 4.0; see play/LICENSE-cards.txt).
Usage: python3 tools/cards/build_decks.py cah-all-full.json core/src/main/resources/play/cards.json"""
import json, re, sys

BLANK = re.compile(r'(?<![\w])_+(?![\w])')

def clean_text(t):
    return re.sub(r'\s+', ' ', t.replace('\n', ' ').replace('*', '')).strip()

def deck(pack):
    white = sorted({clean_text(w['text']) for w in pack['white'] if clean_text(w['text'])})
    black, seen = [], set()
    for b in pack['black']:
        t, pick = clean_text(b['text']), b.get('pick', 1)
        if pick not in (1, 2) or t in seen:
            continue
        if len(BLANK.findall(t)) not in (0, pick):  # a blank for each answer, or a question
            continue
        seen.add(t)
        black.append({'text': BLANK.sub('_', t), 'pick': pick})
    return {'white': white, 'black': black}

def main(src, out):
    packs = {p['name']: p for p in json.load(open(src))}
    decks = {'clean': deck(packs['CAH: Family Edition (Free Print & Play Public Beta)']), 'spicy': deck(packs['CAH Base Set'])}
    json.dump(decks, open(out, 'w'), ensure_ascii=False, separators=(',', ':'))

if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
