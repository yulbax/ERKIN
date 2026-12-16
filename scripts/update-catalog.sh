#!/usr/bin/env bash
set -euo pipefail

source="${1:-https://raw.githubusercontent.com/yulbax/ERKIN-rules/release/catalog.json}"
target="$(cd "$(dirname "$0")/.." && pwd)/catalog/catalog.json"

curl -fsSL "$source" -o "$target.tmp"
python3 -I -c 'import json, sys; json.load(open(sys.argv[1], encoding="utf-8"))' "$target.tmp"
mv "$target.tmp" "$target"
echo "catalog/catalog.json updated from $source"
