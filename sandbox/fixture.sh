#!/bin/sh
set -eu

IFS= read -r original
cd "${1:-/work}"
cp -R "${2:-/fixture-repository}/." .

baseline=$(git show HEAD:README.md)
test "$original" = "$baseline"
printf 'Updated %s\n' "${baseline#Pending }" > README.md

test "$(git diff --name-only HEAD)" = "README.md"
test "$(cat README.md)" = "Updated documentation"
cat README.md
