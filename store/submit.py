import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from asc import call

APP = "6843765090"
EDITABLE = ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED")


def err(out):
    e = (out.get("errors") or [{}])[0]
    return e.get("detail") or e.get("title")


def main(build):
    _, vers = call("GET", f"/v1/apps/{APP}/appStoreVersions?filter%5Bplatform%5D=IOS&limit=10")
    v = next((x for x in vers["data"] if x["attributes"]["appStoreState"] in EDITABLE), None)
    if not v:
        sys.exit("no editable iOS version")
    _, builds = call("GET", f"/v1/builds?filter%5Bapp%5D={APP}&filter%5Bversion%5D={build}&filter%5BpreReleaseVersion.platform%5D=IOS&limit=5")
    b = next((x for x in builds.get("data", []) if x["attributes"]["processingState"] == "VALID"), None)
    if not b:
        sys.exit(f"build {build} not ready")
    s, out = call("PATCH", f"/v1/appStoreVersions/{v['id']}", {"data": {"type": "appStoreVersions", "id": v["id"],
                  "attributes": {"releaseType": "MANUAL"},
                  "relationships": {"build": {"data": {"type": "builds", "id": b["id"]}}}}})
    if s >= 400:
        sys.exit(f"attach failed: {err(out)}")
    print(f"build {build} attached to {v['attributes']['versionString']}, manual release")
    if "--attach-only" in sys.argv:
        return
    _, subs = call("GET", f"/v1/apps/{APP}/reviewSubmissions?filter%5Bplatform%5D=IOS&filter%5Bstate%5D=READY_FOR_REVIEW&limit=5")
    sub = (subs.get("data") or [None])[0]
    if not sub:
        s, out = call("POST", "/v1/reviewSubmissions", {"data": {"type": "reviewSubmissions", "attributes": {"platform": "IOS"},
                      "relationships": {"app": {"data": {"type": "apps", "id": APP}}}}})
        if s >= 400:
            sys.exit(f"submission failed: {err(out)}")
        sub = out["data"]
    s, out = call("POST", "/v1/reviewSubmissionItems", {"data": {"type": "reviewSubmissionItems",
                  "relationships": {"reviewSubmission": {"data": {"type": "reviewSubmissions", "id": sub["id"]}},
                                    "appStoreVersion": {"data": {"type": "appStoreVersions", "id": v["id"]}}}}})
    if s >= 400 and "already" not in (err(out) or "").lower():
        sys.exit(f"adding version failed: {err(out)}")
    s, out = call("PATCH", f"/v1/reviewSubmissions/{sub['id']}", {"data": {"type": "reviewSubmissions", "id": sub["id"], "attributes": {"submitted": True}}})
    print("submitted for App Review" if s < 400 else f"submit failed: {err(out)}")
    sys.exit(0 if s < 400 else 1)


if __name__ == "__main__":
    main(sys.argv[1])
