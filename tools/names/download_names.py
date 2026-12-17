#!/usr/bin/env python3
"""Builds the game's name pools from Wikidata (CC0).

For each country in the Nationality enum it counts the family names, men's given names and women's given names, keeping
names written in the Latin alphabet (English or multilingual labels, so Japanese,
Chinese, Korean, Russian and Arabic names come through romanized). It also
downloads every racing driver, for the real-name blocklist and to spot distinctive
racing surnames, which are left out of the pools.

Raw query results are cached in --cache, so a rerun only fetches what's missing.
Run: python3 tools/names/download_names.py --cache <dir> --out <dir>
"""
import argparse
import concurrent.futures
import csv
import io
import json
import os
import ssl
import sys
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request

# QLever (University of Freiburg) serves the same Wikidata data and handles counting
# queries far faster than query.wikidata.org, so every person is counted, no sampling.
ENDPOINT = "https://qlever.dev/api/wikidata"
PREFIXES = """PREFIX wd: <http://www.wikidata.org/entity/>
PREFIX wdt: <http://www.wikidata.org/prop/direct/>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
"""
USER_AGENT = "racing-sim-name-builder/0.1 (open-source game; name pool generation)"

# ISO 3166-1 alpha-3 code -> Wikidata items for that citizenship (current state plus
# common historical forms people are recorded under)
COUNTRIES = {
    "ARG": ["Q414"], "AUS": ["Q408"], "AUT": ["Q40", "Q28513"], "AZE": ["Q227"], "BEL": ["Q31"],
    "BHR": ["Q398"], "BRA": ["Q155"], "CAN": ["Q16"], "CHN": ["Q148"], "DNK": ["Q35"],
    "FIN": ["Q33"], "FRA": ["Q142"], "DEU": ["Q183", "Q713750", "Q16957", "Q43287"], "HUN": ["Q28"],
    "IND": ["Q668"], "ITA": ["Q38"], "JPN": ["Q17"], "MAR": ["Q1028"], "MYS": ["Q833"],
    "MEX": ["Q96"], "MCO": ["Q235"], "NLD": ["Q55", "Q29999"], "NZL": ["Q664"], "PRT": ["Q45"],
    "QAT": ["Q846"], "RUS": ["Q159", "Q34266"], "SAU": ["Q851"], "SGP": ["Q334"], "ZAF": ["Q258"],
    "KOR": ["Q884"], "ESP": ["Q29"], "SWE": ["Q34"], "CHE": ["Q39"], "TUR": ["Q43"],
    "GBR": ["Q145", "Q174193", "Q161885"], "ARE": ["Q878"], "USA": ["Q30"],
    "POL": ["Q36"], "SMR": ["Q238"],   # 2.1
}

# Not in the game, but share naming traditions with countries that need topping up
SOURCE_ONLY = {
    "PRK": ["Q423"],                                         # Korean names, for South Korea
    "EGY": ["Q79"], "JOR": ["Q810"], "LBN": ["Q822"], "KWT": ["Q817"], "OMN": ["Q842"],
    "IRQ": ["Q796"], "SYR": ["Q858"], "TUN": ["Q948"], "DZA": ["Q262"],   # Arabic names, for the Gulf states
}

MALE, FEMALE = "Q6581097", "Q6581072"

# Countries whose people on Wikidata carry too few given names: also take the given
# name items tagged with the country's language (counted as one use each)
LANGUAGE_GIVEN_NAMES = {"KOR": "Q9176"}   # Korean
MALE_NAME, FEMALE_NAME, UNISEX_NAME = "Q12308941", "Q11879590", "Q3409032"


def language_given_names(language, name_types):
    values = " ".join("wd:" + t for t in name_types)
    sparql = f"""
SELECT DISTINCT ?name ?label WHERE {{
  VALUES ?type {{ {values} }}
  ?name wdt:P31 ?type ; wdt:P407 wd:{language} .
  OPTIONAL {{ ?name rdfs:label ?en FILTER(LANG(?en) = "en") }}
  OPTIONAL {{ ?name rdfs:label ?mul FILTER(LANG(?mul) = "mul") }}
  BIND(COALESCE(?en, ?mul) AS ?label)
}}"""
    return [(row["label"], 1) for row in query(sparql) if row.get("label")]
TOP = 4000           # most common names kept per list before cleaning


# Some Python installs (notably python.org builds on macOS) ship without CA
# certificates; fall back to the operating system's bundle when one exists.
_CAFILE = os.environ.get("SSL_CERT_FILE") or next((p for p in ("/etc/ssl/cert.pem", "/etc/ssl/certs/ca-certificates.crt") if os.path.exists(p)), None)
SSL_CONTEXT = ssl.create_default_context(cafile=_CAFILE)


def query(sparql, attempts=3, expect=()):
    url = ENDPOINT + "?" + urllib.parse.urlencode({"query": PREFIXES + sparql})
    request = urllib.request.Request(url, headers={"Accept": "text/csv", "User-Agent": USER_AGENT})
    delay = 5
    for attempt in range(attempts):
        try:
            with urllib.request.urlopen(request, timeout=120, context=SSL_CONTEXT) as response:
                rows = list(csv.DictReader(io.StringIO(response.read().decode("utf-8"))))
            if expect and any(any(row.get(column) in (None, "") for column in expect) for row in rows):
                raise ValueError("malformed response (likely a server timeout)")
            return rows
        except (urllib.error.HTTPError, urllib.error.URLError, TimeoutError, ValueError, csv.Error) as error:
            print(f"    retry {attempt + 1} after {error}", file=sys.stderr)
            time.sleep(delay)
            delay *= 2
    raise RuntimeError("query failed: " + sparql[:120])


def counted_names(countries, prop, gender=None):
    return _counted_names(countries, prop, gender)


def _counted_names(countries, prop, gender):
    values = " ".join("wd:" + c for c in countries)
    gender_clause = f"?p wdt:P21 wd:{gender} ." if gender else ""
    sparql = f"""
SELECT ?name ?label ?c WHERE {{
  {{ SELECT ?name (COUNT(?p) AS ?c) WHERE {{
      VALUES ?country {{ {values} }}
      ?p wdt:P27 ?country ; wdt:{prop} ?name .
      {gender_clause}
  }} GROUP BY ?name ORDER BY DESC(?c) LIMIT {TOP} }}
  OPTIONAL {{ ?name rdfs:label ?en FILTER(LANG(?en) = "en") }}
  OPTIONAL {{ ?name rdfs:label ?mul FILTER(LANG(?mul) = "mul") }}
  BIND(COALESCE(?en, ?mul) AS ?label)
}}"""
    return [(row["label"], int(row["c"])) for row in query(sparql, expect=("c",)) if row.get("label")]


def racing_drivers():
    sparql = """
SELECT ?p ?label ?fnLabel WHERE {
  ?p wdt:P106/wdt:P279* wd:Q378622 .
  OPTIONAL { ?p rdfs:label ?en FILTER(LANG(?en) = "en") }
  OPTIONAL { ?p rdfs:label ?mul FILTER(LANG(?mul) = "mul") }
  BIND(COALESCE(?en, ?mul) AS ?label)
  OPTIONAL { ?p wdt:P734 ?fn . OPTIONAL { ?fn rdfs:label ?fnLabel FILTER(LANG(?fnLabel) = "en") } }
}"""
    return query(sparql)


def is_clean(name):
    """A plausible single name in the Latin alphabet: letters, with spaces, hyphens or apostrophes inside."""
    if not name or len(name) < 2 or len(name) > 20 or name[0] in " -'" or name[-1] in " -'":
        return False
    for ch in name:
        if ch in " -'":
            continue
        if not ch.isalpha() or "LATIN" not in unicodedata.name(ch, ""):
            return False
    return name[0].isupper() and name.count(" ") <= 1


def cached(cache, key, fetch):
    path = os.path.join(cache, key + ".json")
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    data = fetch()
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
    time.sleep(1)   # be gentle with the public endpoint
    return data


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--cache", required=True)
    parser.add_argument("--out", required=True)
    args = parser.parse_args()
    os.makedirs(args.cache, exist_ok=True)

    tasks = []
    for code, items in {**COUNTRIES, **SOURCE_ONLY}.items():
        tasks.append((code + "_surname", lambda items=items: counted_names(items, "P734")))
        tasks.append((code + "_male", lambda items=items: counted_names(items, "P735", MALE)))
        tasks.append((code + "_female", lambda items=items: counted_names(items, "P735", FEMALE)))
    # Three queries at a time stays well within the endpoint's limit of five per client
    def attempt(task):
        key, fetch = task
        try:
            return cached(args.cache, key, fetch)
        except RuntimeError as error:   # left uncached, so a later run retries it
            print(f"SKIPPED {key}: {error}", file=sys.stderr)
            return None
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
        for (key, _), data in zip(tasks, pool.map(attempt, tasks)):
            print(f"{key}: {'skipped' if data is None else len(data)}", file=sys.stderr)

    def load(key):
        path = os.path.join(args.cache, key + ".json")
        if not os.path.exists(path):
            return []
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    raw = {code: {kind: load(f"{code}_{kind}") for kind in ("surname", "male", "female")} for code in {**COUNTRIES, **SOURCE_ONLY}}
    for code, language in LANGUAGE_GIVEN_NAMES.items():
        raw[code]["male_extra"] = cached(args.cache, code + "_male_extra", lambda: language_given_names(language, [MALE_NAME, UNISEX_NAME]))
        raw[code]["female_extra"] = cached(args.cache, code + "_female_extra", lambda: language_given_names(language, [FEMALE_NAME, UNISEX_NAME]))
    print("racing drivers", file=sys.stderr)
    drivers = cached(args.cache, "racing_drivers", racing_drivers)

    with open(os.path.join(args.cache, "raw_all.json"), "w", encoding="utf-8") as f:
        json.dump({"countries": raw, "sources": sorted(SOURCE_ONLY), "drivers": drivers}, f, ensure_ascii=False)
    print("downloaded; run build_pools.py next", file=sys.stderr)


if __name__ == "__main__":
    main()
