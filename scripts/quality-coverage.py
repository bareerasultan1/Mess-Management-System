"""Read line and branch counters from attendance, billing, and campus JaCoCo reports."""

import argparse
from pathlib import Path
from xml.etree import ElementTree


MEASURES = ("LINE", "BRANCH")
CAMPUS = "com/giki/mess/campus/"
CORE_PACKAGES = (
    ("com/mess/adapter", "com/mess/domain", "com/mess/observer", "com/mess/service"),
    tuple("com/giki/mess/" + name for name in ("api", "billing", "common", "observer", "payment")),
    tuple(CAMPUS + name for name in ("alerts", "contract", "domain", "feedback", "inventory", "menu")),
)


def measure(nodes, kind):
    covered = total = 0
    for node in nodes:
        counter = node.find(f"counter[@type='{kind}']")
        if counter is not None:
            hits = int(counter.attrib["covered"])
            covered += hits
            total += hits + int(counter.attrib["missed"])
    return f"{covered}/{total} ({covered / total:.2%})" if total else "no counters"


def print_row(label, nodes):
    print(label, *(measure(nodes, kind) for kind in MEASURES), sep=" | ")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reports", type=Path, nargs=3, metavar="JACOCO_XML")
    paths = parser.parse_args().reports
    modules = [ElementTree.parse(path).getroot() for path in paths]
    print("Scope | Line | Branch")
    core = []
    for label, report, prefixes in zip(("Attendance", "Billing", "Campus"), modules, CORE_PACKAGES):
        print_row(label, [report])
        packages = [node for node in report.findall("package")
                    if any(node.attrib["name"] == prefix or node.attrib["name"].startswith(prefix + "/")
                           for prefix in prefixes)]
        if not packages:
            parser.error(f"{label} has no matching packages. Check report order.")
        core.extend(packages)
    print_row("Overall Java production", modules)
    print_row("Core package subset", core)
    for name in ("menu", "alerts", "feedback", "contract"):
        node = modules[2].find(f"package[@name='{CAMPUS + name}']")
        if node is None:
            parser.error(f"Missing campus package {name}")
        print_row(f"Campus {name}", [node])


if __name__ == "__main__":
    main()
