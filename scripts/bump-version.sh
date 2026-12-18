#!/usr/bin/env bash
set -euo pipefail

gradle_file="${1:-app/build.gradle}"

version_code="$(sed -nE 's/^[[:space:]]*versionCode[[:space:]]+([0-9]+)[[:space:]]*$/\1/p' "$gradle_file" | head -n1)"
version_name="$(sed -nE 's/^[[:space:]]*versionName[[:space:]]+"([^"]+)"[[:space:]]*$/\1/p' "$gradle_file" | head -n1)"

if [[ -z "$version_code" || -z "$version_name" ]]; then
  echo "Could not read versionCode/versionName from $gradle_file" >&2
  exit 1
fi

IFS=. read -r major minor patch <<< "$version_name"
patch="${patch:-0}"

if [[ ! "$major" =~ ^[0-9]+$ || ! "$minor" =~ ^[0-9]+$ || ! "$patch" =~ ^[0-9]+$ ]]; then
  echo "Unsupported versionName: $version_name" >&2
  exit 1
fi

new_code=$((version_code + 1))
new_name="${major}.${minor}.$((patch + 1))"

sed -i -E \
  -e "s/^([[:space:]]*versionCode[[:space:]]+)[0-9]+/\1${new_code}/" \
  -e "s/^([[:space:]]*versionName[[:space:]]+\")[^\"]+\"/\1${new_name}\"/" \
  "$gradle_file"

echo "Bumped versionCode ${version_code} -> ${new_code}, versionName ${version_name} -> ${new_name}"
