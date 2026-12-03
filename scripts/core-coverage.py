"""Measure weighted line coverage across all three Java production modules."""

from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
MODULES = {"Attendance": "digital-mess", "Billing": "billing-payment", "Campus": "."}
MINIMUM_PERCENT = 60


def line_counts(module):
    path = ROOT / module / "target" / "site" / "jacoco" / "jacoco.xml"
    if not path.is_file():
        raise SystemExit(f"Missing JaCoCo report at {path.relative_to(ROOT)}")
    root = ElementTree.parse(path).getroot()
    line = root.find("./counter[@type='LINE']")
    if line is None:
        raise SystemExit(f"No line coverage in {path.relative_to(ROOT)}")
    return int(line.attrib["covered"]), int(line.attrib["missed"])


def summarize(name, covered, missed):
    total = covered + missed
    print(f"{name}: {covered}/{total} Java production lines ({covered / total:.2%})")


def main():
    covered_total = missed_total = 0
    for name, module in MODULES.items():
        covered, missed = line_counts(module)
        summarize(name, covered, missed)
        covered_total += covered
        missed_total += missed
    summarize("Combined", covered_total, missed_total)
    if covered_total * 100 < MINIMUM_PERCENT * (covered_total + missed_total):
        raise SystemExit(f"Combined line coverage is below {MINIMUM_PERCENT}%")


if __name__ == "__main__":
    main()
