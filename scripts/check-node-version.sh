#!/usr/bin/env bash
# Checks that every place the repository picks a Node version agrees with .nvmrc:
#   - apps/*/Dockerfile      FROM node:<major>...
#   - apps/*/package.json    engines.node "^<major>.x.y"
#   - apps/*/.npmrc          engine-strict=true, so `npm ci` on another Node stops with "notsup"
#   - .github/workflows/*    no hardcoded node-version (use node-version-file: .nvmrc)
#
# Usage: scripts/check-node-version.sh [repo root]   (needs node on PATH)
# Exit codes: 0 all agree, 1 a pin disagrees (one line per problem), 2 .nvmrc missing or unreadable.
set -uo pipefail

root="${1:-$(cd "$(dirname "$0")/.." && pwd)}"
nvmrc="$root/.nvmrc"

if [ ! -f "$nvmrc" ]; then
  echo "missing .nvmrc in $root" >&2
  exit 2
fi
major="$(head -n 1 "$nvmrc" | tr -d '[:space:]' | sed 's/^v//' | cut -d. -f1)"
case "$major" in
  '' | *[!0-9]*)
    echo ".nvmrc must start with a Node major version (e.g. 22), found: $(head -n 1 "$nvmrc")" >&2
    exit 2
    ;;
esac

problems=0
problem() { echo "$1" >&2; problems=$((problems + 1)); }

for dockerfile in "$root"/apps/*/Dockerfile; do
  [ -f "$dockerfile" ] || continue
  rel="${dockerfile#"$root"/}"
  while read -r tag; do
    case "$tag" in
      "$major" | "$major"[.-]*) ;;
      *) problem "$rel: FROM node:$tag, expected node:$major" ;;
    esac
  done < <(sed -nE 's/^[[:space:]]*FROM[[:space:]]+(--[^[:space:]]+[[:space:]]+)*node:([^[:space:]]+).*/\2/Ip' "$dockerfile")
done

for package in "$root"/apps/*/package.json; do
  [ -f "$package" ] || continue
  rel="${package#"$root"/}"
  range="$(node -e 'const p = JSON.parse(require("fs").readFileSync(process.argv[1], "utf8")); process.stdout.write((p.engines && p.engines.node) || "")' "$package")"
  case "$range" in
    "^$major."*) ;;
    *) problem "$rel: engines.node is \"$range\", expected \"^$major.x.y\"" ;;
  esac
  npmrc="$(dirname "$package")/.npmrc"
  if ! grep -qE '^[[:space:]]*engine-strict[[:space:]]*=[[:space:]]*true[[:space:]]*$' "$npmrc" 2>/dev/null; then
    problem "${npmrc#"$root"/}: needs engine-strict=true"
  fi
done

for workflow in "$root"/.github/workflows/*.yml "$root"/.github/workflows/*.yaml; do
  [ -f "$workflow" ] || continue
  rel="${workflow#"$root"/}"
  if grep -nE '^[[:space:]]*node-version[[:space:]]*:' "$workflow" >/dev/null; then
    problem "$rel: hardcoded node-version, use node-version-file: .nvmrc"
  fi
done

if [ "$problems" -gt 0 ]; then
  exit 1
fi
echo "node version pins agree: $major"
