"""Fail on drift from the current Android policy bodies; never rewrite either source."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[2]
android = (root / "app/src/main/java/com/tianxian/fruit/data/StabilityPolicies.kt").read_text(encoding="utf-8")
shared = (root / "shared-core/src/commonMain/kotlin/com/tianxian/fruit/data/AndroidBaselinePolicies.kt").read_text(encoding="utf-8")
names = ("InventoryCostTracker", "DraftRefreshPolicy", "SyncStatusPolicy", "SyncTablePolicy", "SyncQueueSql")

def declaration(source, name):
    result = re.findall(r"^internal (?:class|object) " + name + r" \{[\s\S]*?^\}", source, re.M)
    if len(result) != 1:
        raise SystemExit(f"FAIL {name}: expected exactly one declaration, got {len(result)}")
    return result[0]

for name in names:
    if declaration(android, name) != declaration(shared, name):
        raise SystemExit(f"FAIL {name}: Android/shared drift")
    print(f"PASS {name}: exact Android source parity")
