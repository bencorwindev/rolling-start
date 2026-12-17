#!/usr/bin/env python3
"""Turns the raw Wikidata download into the game's name files.

  names/<ISO code>.txt   [male], [female] and [surname] sections, "Name<TAB>weight"
  names/blocklist.txt    full names of real racing drivers, never generated

Names are cleaned (Latin alphabet, no digits or brackets) and merged. Distinctive
racing surnames are left out: a surname is dropped when racing drivers make up at
least a quarter of the people found with it. Every country needs at least
1,000,000 first-and-last-name combinations for each gender; a country short of
that is topped up from related countries, whose names get half the country's
own weight in total.

Run: python3 tools/names/build_pools.py --cache <download cache> --out src/main/resources/names
"""
import argparse
import json
import os
import sys
import unicodedata
from collections import Counter

MIN_COMBINATIONS = 1_000_000
RACING_SHARE = 0.25

ARABIC = ["EGY", "JOR", "LBN", "KWT", "OMN", "IRQ", "SYR", "TUN", "DZA"]

# Surnames rare outside racing that the automatic rule misses; always left out
ICONIC_RACING_SURNAMES = {"Senna", "Lauda", "Mansell", "Prost", "Villeneuve", "Hulme", "Coulthard",
                          "Häkkinen", "Hakkinen", "Montoya", "Tsunoda", "Palou"}

RELATED = {
    "ARG": ["ESP", "ITA"], "AUS": ["GBR", "NZL"], "AUT": ["DEU", "CHE"], "AZE": ["TUR", "RUS"],
    "BEL": ["NLD", "FRA"], "BHR": ["SAU", "ARE", "QAT", "KWT", "OMN"] + ARABIC, "BRA": ["PRT"], "CAN": ["USA", "GBR", "FRA"],
    "CHN": ["SGP", "MYS"], "DNK": ["SWE"], "FIN": ["SWE"], "FRA": ["BEL", "CHE"], "DEU": ["AUT", "CHE"],
    "HUN": ["AUT"], "IND": ["MYS", "SGP"], "ITA": ["CHE"], "JPN": [], "MAR": ["DZA", "TUN", "SAU", "FRA"],
    "MYS": ["SGP", "IND", "CHN"], "MEX": ["ESP", "ARG"], "MCO": ["FRA", "ITA"], "NLD": ["BEL", "DEU"],
    "NZL": ["AUS", "GBR"], "PRT": ["BRA"], "QAT": ["SAU", "ARE", "BHR", "KWT", "OMN"] + ARABIC, "RUS": ["AZE"],
    "SAU": ["ARE", "QAT", "BHR", "KWT", "OMN"] + ARABIC + ["MAR"], "SGP": ["CHN", "MYS", "IND"], "ZAF": ["GBR", "NLD"], "KOR": ["PRK"],
    "ESP": ["MEX", "ARG"], "SWE": ["DNK", "FIN"], "CHE": ["DEU", "FRA", "ITA"], "TUR": ["AZE"],
    "POL": ["DEU"], "SMR": ["ITA"],   # 2.1
    "GBR": ["AUS", "NZL", "USA"], "ARE": ["SAU", "QAT", "BHR", "KWT", "OMN"] + ARABIC, "USA": ["CAN", "GBR"],
}


def is_clean(name):
    if not name or len(name) < 2 or len(name) > 20 or name[0] in " -'" or name[-1] in " -'":
        return False
    for ch in name:
        if ch in " -'":
            continue
        if not ch.isalpha() or "LATIN" not in unicodedata.name(ch, ""):
            return False
    return name[0].isupper() and name.count(" ") <= 1 and not name.isupper()


def cleaned(pairs):
    counts = Counter()
    for label, count in pairs:
        label = label.strip().replace("’", "'")
        if is_clean(label):
            counts[label] += count
    return counts


def settle_genders(lists):
    """A first name recorded for both genders stays only where it's at least 5 times as common
    (data-entry slips like a man's name listed once for a woman)."""
    male, female = lists["male"], lists["female"]
    for name in set(male) & set(female):
        if male[name] >= 5 * female[name]:
            del female[name]
        elif female[name] >= 5 * male[name]:
            del male[name]


def drop_rare(counts, partner_size):
    """Drops names seen only once while the list still makes 1,000,000 combinations with its partner list."""
    common = Counter({n: c for n, c in counts.items() if c > 1})
    return common if len(common) * partner_size >= MIN_COMBINATIONS else counts


def top_up(own, related_lists):
    """Adds names from related countries, scaled to half the country's own total weight."""
    result = Counter(own)
    own_total = sum(own.values()) or 1
    extra = Counter()
    for other in related_lists:
        for name, count in other.items():
            if name not in own:
                extra[name] += count
    extra_total = sum(extra.values())
    for name, count in extra.items():
        result[name] += max(1, round(count * own_total * 0.5 / extra_total))
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--cache", required=True)
    parser.add_argument("--out", required=True)
    args = parser.parse_args()
    with open(os.path.join(args.cache, "raw_all.json"), encoding="utf-8") as f:
        raw = json.load(f)

    pools = {code: {kind: cleaned(lists[kind]) for kind in ("male", "female", "surname")}
             for code, lists in raw["countries"].items()}
    for lists in pools.values():
        settle_genders(lists)
    # Language-tagged names come after the gender clean-up, so unisex names stay in both lists
    for code, lists in raw["countries"].items():
        for kind in ("male", "female"):
            for name in cleaned(lists.get(kind + "_extra", [])):
                pools[code][kind].setdefault(name, 1)   # language-tagged names: one use each

    racing_surnames = Counter()
    blocklist = set()
    for row in raw["drivers"]:
        label = (row.get("label") or "").strip()
        if " " in label and not label.startswith("Q"):
            blocklist.add(label)
        surname = (row.get("fnLabel") or "").strip()
        if surname:
            racing_surnames[surname] += 1
    totals = Counter()
    for lists in pools.values():
        totals.update(lists["surname"])
    distinctive = {name for name, racing in racing_surnames.items() if racing >= RACING_SHARE * max(totals[name], racing)}
    distinctive |= ICONIC_RACING_SURNAMES

    os.makedirs(args.out, exist_ok=True)
    report = []
    sources = set(raw.get("sources", []))
    for code, lists in pools.items():
        if code in sources:
            continue
        surnames = Counter({n: c for n, c in lists["surname"].items() if n not in distinctive})
        male, female = lists["male"], lists["female"]
        related = RELATED.get(code, [])
        used = []
        for other in related:
            if len(male) * len(surnames) >= MIN_COMBINATIONS and len(female) * len(surnames) >= MIN_COMBINATIONS:
                break
            used.append(other)
            o = pools[other]
            surnames = top_up(surnames, [Counter({n: c for n, c in o["surname"].items() if n not in distinctive})])
            male = top_up(male, [o["male"]])
            female = top_up(female, [o["female"]])
        surnames = drop_rare(surnames, min(len(male), len(female)))
        male = drop_rare(male, len(surnames))
        female = drop_rare(female, len(surnames))
        combos = (len(male) * len(surnames), len(female) * len(surnames))
        report.append(f"{code}: {len(male)} male x {len(female)} female x {len(surnames)} surnames = "
                      f"{combos[0]:,} / {combos[1]:,}" + (f" (topped up from {', '.join(used)})" if used else ""))
        with open(os.path.join(args.out, code + ".txt"), "w", encoding="utf-8") as f:
            f.write(f"# {code} name pool, built from Wikidata (CC0) by tools/names. Name<TAB>weight.\n")
            for kind, counts in (("male", male), ("female", female), ("surname", surnames)):
                f.write(f"[{kind}]\n")
                for name, count in sorted(counts.items(), key=lambda item: (-item[1], item[0])):
                    f.write(f"{name}\t{count}\n")
    with open(os.path.join(args.out, "blocklist.txt"), "w", encoding="utf-8") as f:
        f.write("# Real racing drivers' full names (Wikidata, CC0); generated names never match these.\n")
        for name in sorted(blocklist):
            f.write(name + "\n")
    print("\n".join(report))
    print(f"blocklist: {len(blocklist):,} real drivers; distinctive racing surnames left out: {len(distinctive):,}")
    short = [line for line in report if any(int(x.replace(",", "")) < MIN_COMBINATIONS for x in line.split(" = ")[1].split(" (")[0].split(" / "))]
    if short:
        print("BELOW 1,000,000:\n" + "\n".join(short), file=sys.stderr)


if __name__ == "__main__":
    main()
