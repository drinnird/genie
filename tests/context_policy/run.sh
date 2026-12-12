#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
kotlinc apps/geniex_chat_android/src/main/java/com/geniex/demo/PerformanceTuning.kt tests/context_policy/ContextTest.kt tests/context_policy/ComputeUnitValue.kt -include-runtime -d "$tmp/test.jar"
java -jar "$tmp/test.jar"
