from pathlib import Path
from xml.etree import ElementTree as ET

suites = [ET.parse(p).getroot() for p in Path(".").glob("**/target/surefire-reports/TEST-*.xml")]
tests, failures, errors, skipped = [
    sum(int(s.attrib[key]) for s in suites)
    for key in ("tests", "failures", "errors", "skipped")
]
print(f"**{tests - failures - errors - skipped} passed** · {failures} failures · {errors} errors · {skipped} skipped")
if tests <= skipped or failures or errors:
    raise SystemExit("No successful test run")


def coverage(node, metric):
    counter = node.find(f"counter[@type='{metric}']")
    if counter is None:
        return "—"
    hit = int(counter.attrib["covered"])
    total = hit + int(counter.attrib["missed"])
    return f"{hit / total:.1%} ({hit}/{total})"


report = ET.parse("target/coverage/jacoco.xml")
print("\n| Scope | Lines | Branches |\n| --- | ---: | ---: |")
print(f"| All modules | {coverage(report, 'LINE')} | {coverage(report, 'BRANCH')} |")
for item in sorted(report.findall("package/class"), key=lambda c: c.attrib["name"]):
    name = item.attrib["name"].split("/")[-1]
    if name.endswith("ServiceImpl") or name == "VaultRepositoryImpl":
        print(f"| {name} | {coverage(item, 'LINE')} | {coverage(item, 'BRANCH')} |")
