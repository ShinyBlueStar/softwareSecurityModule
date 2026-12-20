#!/usr/bin/env bash
set -euo pipefail
version=0.8.14
central=https://repo.maven.apache.org/maven2
mirror=https://maven-central.storage-download.googleapis.com/maven2
goals=(-B -ntp clean "org.jacoco:jacoco-maven-plugin:$version:prepare-agent" test)

if [[ "${GITHUB_ACTIONS:-}" == true ]]; then
  log=$(mktemp)
  trap 'rm -f "$log"' EXIT
  if ! mvn "${goals[@]}" 2>&1 | tee "$log" >&2; then
    grep -Eiq 'from/to central .*(status code:?[ ]*429|Too Many Requests)' "$log" || exit 1
    echo "Maven Central rate limited the runner. Retrying via the Google mirror." >&2
    sleep 15
    mvn -U -s .github/maven-fallback.xml "${goals[@]}" >&2
  fi
else
  mvn "${goals[@]}" >&2
fi
mkdir -p target/coverage
cli=target/jacococli.jar
artifact=org/jacoco/org.jacoco.cli/$version/org.jacoco.cli-$version-nodeps.jar
curl -fsSL --retry 3 "$central/$artifact" -o "$cli" ||
  curl -fsSL --retry 2 "$mirror/$artifact" -o "$cli"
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
