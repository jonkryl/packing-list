"""Check APK badging and the decoded AAB manifest agree with the requested release."""
import os
import re
import xml.etree.ElementTree as ET
from pathlib import Path

package = "com.jonkryl.packinglist"
version_code = os.environ["VERSION_CODE"]
version_name = os.environ["VERSION_NAME"]
badging = Path("release-output/package.txt").read_text()
match = re.search(r"package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging)
if not match or match.groups() != (package, version_code, version_name):
    raise SystemExit("APK package or version does not match the requested release")
for label, expected in (("sdkVersion", "24"), ("targetSdkVersion", "36")):
    if f"{label}:'{expected}'" not in badging:
        raise SystemExit(f"APK {label} is not {expected}")
namespace = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse("release-output/aab-manifest.xml").getroot()
if (manifest.get("package"), manifest.get(namespace + "versionCode"), manifest.get(namespace + "versionName")) != (package, version_code, version_name):
    raise SystemExit("AAB package or version does not match the requested release")
uses_sdk = manifest.find("uses-sdk")
if uses_sdk is None or uses_sdk.get(namespace + "minSdkVersion") != "24" or uses_sdk.get(namespace + "targetSdkVersion") != "36":
    raise SystemExit("AAB min/target SDK does not match 24/36")
expected_permissions = {
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.INTERNET",
    "com.google.android.finsky.permission.BIND_GET_INSTALL_REFERRER_SERVICE",
    "com.google.android.gms.permission.AD_ID",
    package + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}
aab_permissions = {
    permission.get(namespace + "name")
    for permission in manifest
    if permission.tag.startswith("uses-permission")
}
apk_permissions = set(re.findall(r"^uses-permission(?:-sdk-\d+)?: name='([^']+)'", badging, re.MULTILINE))
for kind, permissions in (("AAB", aab_permissions), ("APK", apk_permissions)):
    if permissions != expected_permissions:
        raise SystemExit(
            f"{kind} permissions differ from the release allowlist. "
            f"Missing: {sorted(expected_permissions - permissions)}. "
            f"Unexpected: {sorted(permissions - expected_permissions)}."
        )
print("APK and AAB package, version, min/target SDK and advertising ID policy verified")
