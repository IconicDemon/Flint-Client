#!/bin/bash
# The full matrix in priority order (VulkanMod first, then one line per family, then the rest), all into one results folder.
# usage: run-all.sh OUT [BUILD_LOG]   (BUILD_LOG: build-lines.sh output; each line waits for its "BUILD <line>")
OUT=$1; BL=${2:+--wait-build $2}
M="node ${FLINT_QA:-$HOME/FlintQA}/scripts/compat/run-matrix.mjs --out $OUT $BL"
$M --lines 1.21.11,26.1.2,1.21.1,1.21.10,1.19.2 --sets vulkan
$M --lines 26.3,1.21.11,1.21.1,1.19.2,1.8.9 --sets sodium-iris,perf,ornithe
$M --lines 26.3,1.21.11,1.21.1,1.19.2 --sets sodium-extras
$M --lines 26.2,26.1.2,1.21.10,1.19 --sets sodium-iris,perf,sodium-extras
$M --lines 26.3,26.2,26.1.2,1.21.11,1.21.10,1.21.1,1.19.2,1.19,1.8.9 --fetch-only
