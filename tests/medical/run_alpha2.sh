#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
p=apps/geniex_chat_android/src/main/java/com/geniex/demo/medical
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
python3 tests/medical/make_alpha2_fixture.py "$tmp"
kotlinc "$p"/*.kt tests/medical/jvm_stubs/*.kt tests/medical/Alpha2RepositoryTest.kt tests/medical/MedicalEvidenceTest.kt tests/medical/MedicalChatHistoryTest.kt tests/medical/MedicalRegressionTest.kt -nowarn -include-runtime -d "$tmp/tests.jar"
MED_SQL_BRIDGE="$PWD/tests/medical/sql_bridge.py" java -cp "$tmp/tests.jar" com.geniex.demo.medical.Alpha2RepositoryTestKt "$tmp"
java -cp "$tmp/tests.jar" com.geniex.demo.medical.MedicalEvidenceTestKt
java -cp "$tmp/tests.jar" MedicalChatHistoryTestKt
java -cp "$tmp/tests.jar" com.geniex.demo.medical.MedicalRegressionTestKt
python3 tests/medical/test_prepare.py
python3 tests/medical/test_knowledge.py
