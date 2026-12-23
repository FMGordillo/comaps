#!/usr/bin/env bash
set -euo pipefail

usage() {
  echo "Usage: $0 <version> [YYYY-MM-DD]" >&2
  exit 1
}

if [ $# -lt 1 ] || [ $# -gt 2 ]; then
  usage
fi

version="${1#v}"
release_date="${2:-$(date -u +%Y-%m-%d)}"

if [ -z "$version" ]; then
  usage
fi

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
fragments_dir="$repo_root/changelog.d"
changelog_file="$repo_root/CHANGELOG.md"

if [ ! -d "$fragments_dir" ]; then
  echo "No changelog.d directory found at $fragments_dir" >&2
  exit 1
fi

collect_type() {
  local type="$1"
  local heading="$2"
  local entries=""
  local f line

  for f in "$fragments_dir"/*."$type".md; do
    [ -e "$f" ] || continue
    consumed+=("$f")
    while IFS= read -r line || [ -n "$line" ]; do
      line="${line#"${line%%[![:space:]]*}"}"
      line="${line%"${line##*[![:space:]]}"}"
      [ -z "$line" ] && continue
      case "$line" in
        "- "*|"* "*) entries="${entries}${line}"$'\n' ;;
        *)           entries="${entries}- ${line}"$'\n' ;;
      esac
    done < "$f"
  done

  if [ -n "$entries" ]; then
    section="${section}"$'\n'"### ${heading}"$'\n\n'"${entries}"
  fi
}

LC_ALL=C
consumed=()
section="## [${version}] - ${release_date}"$'\n'

collect_type "added" "Added"
collect_type "changed" "Changed"
collect_type "fixed" "Fixed"
collect_type "removed" "Removed"

if [ "${#consumed[@]}" -eq 0 ]; then
  echo "No changelog fragments found in $fragments_dir" >&2
  exit 0
fi

tmp_file="$(mktemp "${changelog_file}.XXXXXX")"
trap 'rm -f -- "$tmp_file"' EXIT

if [ ! -f "$changelog_file" ]; then
  cat > "$tmp_file" << 'HEADER'
# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
HEADER
  printf '\n%s' "$section" >> "$tmp_file"
else
  inserted=0
  while IFS= read -r line || [ -n "$line" ]; do
    if [ "$inserted" -eq 0 ] && [[ "$line" == "## "* ]]; then
      printf '%s\n' "$section" >> "$tmp_file"
      inserted=1
    fi
    printf '%s\n' "$line" >> "$tmp_file"
  done < "$changelog_file"

  if [ "$inserted" -eq 0 ]; then
    printf '\n%s' "$section" >> "$tmp_file"
  fi
fi

mv -- "$tmp_file" "$changelog_file"
rm -f -- "${consumed[@]}"

echo "Updated $changelog_file for ${version} (${#consumed[@]} fragment(s) consumed)."
