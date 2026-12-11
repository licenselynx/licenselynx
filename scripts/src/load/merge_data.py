#
# Copyright (c) Siemens AG 2025 ALL RIGHTS RESERVED
#
import argparse
import json
import os
from collections.abc import Iterator
from itertools import chain

# Set the working directory to the script's directory
script_dir = os.path.dirname(os.path.abspath(__file__))

DATA_DIR = os.path.abspath(os.path.join(script_dir, '../../../data'))

QUOTE_TRANSLATION = str.maketrans({
    quote: "'" for quote in "\u2018\u2019\u201a\u201b\u2032\uff07\u201c\u201d\u201e\u201f\u2033\u00ab\u00bb\uff02"
})


def normalize_license_name(license_name: str) -> str:
    """Normalize lookup keys using quotes, trimming, and Unicode lowercase."""
    return license_name.translate(QUOTE_TRANSLATION).strip().lower()


def _read_license_files(data_dir: str) -> Iterator[tuple[str, dict]]:
    for filename in sorted(os.listdir(data_dir)):
        if not filename.endswith('.json'):
            continue
        filepath = os.path.join(data_dir, filename)
        with open(filepath, 'r', encoding='utf-8') as f:
            license_data = json.load(f)
        yield filepath, license_data


def _stable_names(license_data: dict) -> Iterator[str]:
    yield license_data["canonical"]["id"]
    for aliases in (license_data.get("aliases") or {}).values():
        yield from aliases


def _add_mapping(mapping: dict, identifier: str, canonical: dict, scope: str, filepath: str):
    key = normalize_license_name(identifier)
    if not key:
        raise ValueError(f"Empty normalized lookup key for {scope} mapping in {filepath!r}: {identifier!r}")
    existing = mapping.get(key)
    if existing is not None and existing != canonical:
        raise ValueError(
            f"Conflicting {scope} mapping for normalized key {key!r} in {filepath!r}: "
            f"{existing!r} and {canonical!r}"
        )
    mapping.setdefault(key, canonical)


def _build_maps_from_dir(data_dir: str) -> tuple[dict, dict]:
    """
    Reads all JSON files in data_dir and returns two dicts:
      - canonical_dict: normalized canonical IDs + all aliases -> canonical object
      - risky_dict: normalized risky entries -> canonical object

    Deduplicates keys with the same target and rejects conflicting targets within
    each map. Canonical objects keep their original casing.
    Skips non-JSON files and subdirectories.
    """
    canonical_dict: dict[str, dict] = {}
    risky_dict: dict[str, dict] = {}

    for filepath, license_data in _read_license_files(data_dir):
        canonical = license_data["canonical"]
        for name in _stable_names(license_data):
            _add_mapping(canonical_dict, name, canonical, "stable", filepath)
        for name in license_data.get("risky") or []:
            _add_mapping(risky_dict, name, canonical, "risky", filepath)

    return canonical_dict, risky_dict


def read_data(data_dir: str) -> dict:
    canonical_dict, risky_dict = _build_maps_from_dir(data_dir)
    overlap = canonical_dict.keys() & risky_dict.keys()
    if overlap:
        raise ValueError(f"Normalized keys present in both stable and risky maps: {sorted(overlap)!r}. Assign each key to one scope.")
    data = {"stableMap": canonical_dict, "riskyMap": risky_dict}
    return data


def _org_directories(data_dir: str) -> Iterator[tuple[str, str]]:
    orgs_path = os.path.join(data_dir, 'orgs')
    if os.path.isdir(orgs_path):
        for org_name in sorted(os.listdir(orgs_path)):
            org_dir = os.path.join(orgs_path, org_name)
            if os.path.isdir(org_dir):
                yield org_name, org_dir


def read_org_data(data_dir: str) -> dict:
    """
    Auto-discovers org subdirectories under data_dir/orgs/ and builds
    one map per org.

    Returns:
        dict with keys matching org directory names (e.g. 'siemens'), each mapping
        normalized canonical IDs + aliases + risky entries -> canonical object.
        Returns empty dict if orgs/ does not exist.
    """
    org_maps: dict = {}
    for org_name, org_dir_path in _org_directories(data_dir):
        canonical_dict, risky_dict = _build_maps_from_dir(org_dir_path)
        for key, canonical in risky_dict.items():
            _add_mapping(canonical_dict, key, canonical, f"organization '{org_name}'", org_dir_path)
        org_maps[org_name] = canonical_dict

    return org_maps


def read_lookup_cases(data_dir: str) -> dict:
    """Map original spellings to expected public lookup results, by scope."""
    stable = read_data(data_dir)["stableMap"]
    stable_cases: dict = {}
    risky_cases: dict = {}
    for _, license_data in _read_license_files(data_dir):
        canonical = license_data["canonical"]
        for name in _stable_names(license_data):
            stable_cases[name] = canonical
        for name in license_data.get("risky") or []:
            risky_cases[name] = canonical

    cases = {"stableMap": stable_cases, "riskyMap": risky_cases}
    for org, org_dir in _org_directories(data_dir):
        org_cases: dict = {}
        for _, license_data in _read_license_files(org_dir):
            canonical = license_data["canonical"]
            for name in chain(_stable_names(license_data), license_data.get("risky") or []):
                org_cases[name] = stable.get(normalize_license_name(name), canonical)
        cases[org] = org_cases

    return cases


def write_data(alias_mapping: dict, output_path: str):
    with open(output_path, 'w', encoding='utf-8') as outfile:
        json.dump(alias_mapping, outfile, separators=(',', ':'))


def merge_data_to_paths(data_dir: str, output_path: str):
    data = read_data(data_dir)
    org_data = read_org_data(data_dir)
    data.update(org_data)

    write_data(data, output_path)


def main(argv=None):
    parser = argparse.ArgumentParser()
    output = parser.add_mutually_exclusive_group(required=True)
    output.add_argument('--output', '-o', help='Path for merged data JSON')
    output.add_argument('--lookup-cases', help='Path for integration test cases using original spellings')
    args = parser.parse_args(argv)

    if args.lookup_cases is not None:
        write_data(read_lookup_cases(DATA_DIR), args.lookup_cases)
    else:
        merge_data_to_paths(DATA_DIR, args.output)


if __name__ == '__main__':
    main()
