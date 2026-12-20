#!/usr/bin/env bash
set -euo pipefail
version=0.8.14
mvn -B -ntp clean "org.jacoco:jacoco-maven-plugin:$version:prepare-agent" test >&2
mkdir -p target/coverage
cli=target/jacococli.jar
curl -fsSL --retry 3 "https://repo.maven.apache.org/maven2/org/jacoco/org.jacoco.cli/$version/org.jacoco.cli-$version-nodeps.jar" -o "$cli"
echo "811c7f8c6b358c5d68a8973cfa867f6892be7a671b697a4b13c4b447e6daf75c  $cli" | shasum -a 256 -c - >&2
args=()
for module in ssm-* ssm-domain/ssm-*; do
  if [[ -d "$module/src/main/java" ]]; then
    args+=(--classfiles "$module/target/classes" --sourcefiles "$module/src/main/java")
  fi
  if [[ -d "$module/src/test/java" ]]; then
    args+=("$module/target/jacoco.exec")
  fi
done
java -jar "$cli" report "${args[@]}" --xml target/coverage/jacoco.xml --html target/coverage >&2
python3 .github/summary.py
