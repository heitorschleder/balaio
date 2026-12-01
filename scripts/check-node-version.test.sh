#!/usr/bin/env bash
# Tests for check-node-version.sh. Needs node on PATH. Run: bash scripts/check-node-version.test.sh
set -uo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
script="$here/check-node-version.sh"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
failures=0

fail() { echo "FAIL: $1" >&2; failures=$((failures + 1)); }

# A repository whose pins all agree on Node 22.
good_tree() {
  local root="$tmp/$1"
  mkdir -p "$root/apps/web" "$root/.github/workflows"
  echo "22" > "$root/.nvmrc"
  printf 'FROM node:22-alpine AS deps\nFROM node:22-alpine\n' > "$root/apps/web/Dockerfile"
  echo '{"name":"web","engines":{"node":"^22.13.0"}}' > "$root/apps/web/package.json"
  echo "engine-strict=true" > "$root/apps/web/.npmrc"
  printf 'jobs:\n  web:\n    steps:\n      - uses: actions/setup-node@v4\n        with:\n          node-version-file: .nvmrc\n' \
    > "$root/.github/workflows/ci.yml"
  echo "$root"
}

# expect <name> <root> <exit code> <text expected in the output>
expect() {
  local name="$1" root="$2" code="$3" text="$4" out actual
  out="$(bash "$script" "$root" 2>&1)"
  actual=$?
  [ "$actual" -eq "$code" ] || fail "$name: exit $actual, expected $code. Output: $out"
  case "$out" in *"$text"*) ;; *) fail "$name: output lacks '$text'. Output: $out" ;; esac
}

root="$(good_tree good)"
expect "pins agree" "$root" 0 "node version pins agree: 22"

root="$(good_tree v-prefix)"
echo "v22" > "$root/.nvmrc"
expect ".nvmrc with a v" "$root" 0 "agree: 22"

root="$(good_tree old-docker)"
printf 'FROM node:22-alpine AS deps\nFROM node:20-alpine\n' > "$root/apps/web/Dockerfile"
expect "old Docker base image" "$root" 1 "apps/web/Dockerfile"

root="$(good_tree old-engines)"
echo '{"name":"web","engines":{"node":">=20.9"}}' > "$root/apps/web/package.json"
expect "old engines range" "$root" 1 "apps/web/package.json"

root="$(good_tree no-engines)"
echo '{"name":"web"}' > "$root/apps/web/package.json"
expect "no engines" "$root" 1 "apps/web/package.json"

root="$(good_tree no-strict)"
rm "$root/apps/web/.npmrc"
expect "no engine-strict" "$root" 1 "apps/web/.npmrc"

root="$(good_tree ci-hardcoded)"
printf 'jobs:\n  web:\n    steps:\n      - uses: actions/setup-node@v4\n        with:\n          node-version: "20"\n' \
  > "$root/.github/workflows/ci.yml"
expect "CI with a hardcoded version" "$root" 1 ".github/workflows/ci.yml"

root="$(good_tree no-nvmrc)"
rm "$root/.nvmrc"
expect "no .nvmrc" "$root" 2 ".nvmrc"

root="$(good_tree bad-nvmrc)"
echo "lts/*" > "$root/.nvmrc"
expect ".nvmrc not a version" "$root" 2 ".nvmrc"

expect "this repository" "$here/.." 0 "node version pins agree"

if [ "$failures" -gt 0 ]; then
  echo "$failures check(s) failed" >&2
  exit 1
fi
echo "all check-node-version tests passed"
