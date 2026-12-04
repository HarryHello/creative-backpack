#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mapfile -d '' sources < <(find common/src -name '*.java' -print0)
javac --release 21 -Xlint:all -Werror -d "$out" "${sources[@]}"
java -cp "$out" io.github.harryhello.creativebackpack.core.BackpackInventoryTest
java -cp "$out" io.github.harryhello.creativebackpack.core.SidebarButtonPlacementTest
java -cp "$out" io.github.harryhello.creativebackpack.core.CatalogPageCacheTest
java -cp "$out" io.github.harryhello.creativebackpack.core.ChestBackpackLayoutTest
