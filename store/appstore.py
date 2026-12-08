import hashlib
import os
import re
import sys
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from asc import call

APP = "6843765090"
CONTACT_SOURCE_APP = "6831418234"
HERE = os.path.dirname(os.path.abspath(__file__))
SETS = [("APP_IPHONE_67", "out/appstore/iphone"), ("APP_IPAD_PRO_3GEN_129", "out/appstore/ipad")]


def apple_section(md):
    return md.split("\n## App Store\n", 1)[1].split("\n## ", 1)[0]


def block(md, title):
    m = re.search(rf"^### {re.escape(title)}\n\n```\n(.*?)```", md, re.S | re.M)
    return m.group(1).strip()


def row(md, field):
    m = re.search(rf"^\| {re.escape(field)} \| (.*?) \|$", md, re.M)
    return m.group(1).strip()


def check(res, what):
    s, out = res
    if s >= 400:
        e = (out.get("errors") or [{}])[0]
        print(f"  ! {what}: {e.get('detail') or e.get('title')}")
    else:
        print(f"  ok {what}")
    return out


def upload_shot(set_id, path):
    data = open(path, "rb").read()
    name = os.path.basename(path)
    out = check(call("POST", "/v1/appScreenshots", {"data": {"type": "appScreenshots", "attributes": {"fileName": name, "fileSize": len(data)},
                "relationships": {"appScreenshotSet": {"data": {"type": "appScreenshotSets", "id": set_id}}}}}), f"reserve {name}")
    if "data" not in out:
        return
    sid = out["data"]["id"]
    for op in out["data"]["attributes"]["uploadOperations"]:
        chunk = data[op["offset"]:op["offset"] + op["length"]]
        req = urllib.request.Request(op["url"], data=chunk, method=op["method"], headers={h["name"]: h["value"] for h in op["requestHeaders"]})
        urllib.request.urlopen(req).read()
    check(call("PATCH", f"/v1/appScreenshots/{sid}", {"data": {"type": "appScreenshots", "id": sid,
          "attributes": {"uploaded": True, "sourceFileChecksum": hashlib.md5(data).hexdigest()}}}), f"commit {name}")


def app_info(md):
    _, infos = call("GET", f"/v1/apps/{APP}/appInfos")
    info = infos["data"][0]["id"]
    print("App info")
    check(call("PATCH", f"/v1/appInfos/{info}", {"data": {"type": "appInfos", "id": info, "relationships": {
        "primaryCategory": {"data": {"type": "appCategories", "id": row(md, "Primary category").upper()}},
        "secondaryCategory": {"data": {"type": "appCategories", "id": row(md, "Secondary category").upper()}}}}}), "categories")
    _, locs = call("GET", f"/v1/appInfos/{info}/appInfoLocalizations")
    for loc in locs["data"]:
        if loc["attributes"]["locale"] == "en-US":
            check(call("PATCH", f"/v1/appInfoLocalizations/{loc['id']}", {"data": {"type": "appInfoLocalizations", "id": loc["id"], "attributes": {
                "subtitle": row(md, "Subtitle"), "privacyPolicyUrl": row(md, "Privacy policy URL")}}}), "subtitle and privacy URL")
    s, ar = call("GET", f"/v1/appInfos/{info}/ageRatingDeclaration")
    if s < 400:
        skip = ("kidsAgeBand", "ageRatingOverride", "koreaAgeRatingOverride", "ageRatingOverrideV2", "developerAgeRatingInfoUrl", "gracRatingClassificationNumber")
        attrs = {}
        for k, v in ar["data"]["attributes"].items():
            if isinstance(v, bool):
                attrs[k] = False
            elif (isinstance(v, str) or v is None) and k not in skip:
                attrs[k] = "NONE"
        for _ in range(30):
            res = call("PATCH", f"/v1/ageRatingDeclarations/{ar['data']['id']}", {"data": {"type": "ageRatingDeclarations", "id": ar["data"]["id"], "attributes": attrs}})
            detail = (res[1].get("errors") or [{}])[0].get("detail", "") if res[0] >= 400 else ""
            m = re.search(r"attribute '(\w+)'\. Expected a BOOLEAN", detail)
            if not m:
                break
            attrs[m.group(1)] = False
        check(res, "age rating 4+")
    check(call("PATCH", f"/v1/apps/{APP}", {"data": {"type": "apps", "id": APP, "attributes": {
        "contentRightsDeclaration": "DOES_NOT_USE_THIRD_PARTY_CONTENT"}}}), "content rights")


def pricing():
    print("Pricing")
    s, sched = call("GET", f"/v1/apps/{APP}/appPriceSchedule/manualPrices?limit=1")
    if s < 400 and sched.get("data"):
        print("  ok price already set")
    else:
        _, pts = call("GET", f"/v1/apps/{APP}/appPricePoints?filter%5Bterritory%5D=USA&limit=200")
        free = next(p for p in pts["data"] if float(p["attributes"]["customerPrice"]) == 0)
        check(call("POST", "/v1/appPriceSchedules", {
            "data": {"type": "appPriceSchedules", "relationships": {
                "app": {"data": {"type": "apps", "id": APP}},
                "baseTerritory": {"data": {"type": "territories", "id": "USA"}},
                "manualPrices": {"data": [{"type": "appPrices", "id": "${free}"}]}}},
            "included": [{"type": "appPrices", "id": "${free}", "attributes": {"startDate": None},
                          "relationships": {"appPricePoint": {"data": {"type": "appPricePoints", "id": free["id"]}}}}]}), "price free")
    s, av = call("GET", f"/v1/apps/{APP}/appAvailabilityV2")
    if s < 400 and av.get("data"):
        print("  ok availability already set")
        return
    _, terr = call("GET", "/v1/territories?limit=200")
    ids = [t["id"] for t in terr["data"]]
    rel = [{"type": "territoryAvailabilities", "id": f"${{t{i}}}"} for i in range(len(ids))]
    inc = [{"type": "territoryAvailabilities", "id": f"${{t{i}}}", "attributes": {"available": True, "releaseDate": None, "preOrderEnabled": False},
            "relationships": {"territory": {"data": {"type": "territories", "id": t}}}} for i, t in enumerate(ids)]
    check(call("POST", "/v2/appAvailabilities", {
        "data": {"type": "appAvailabilities", "attributes": {"availableInNewTerritories": True},
                 "relationships": {"app": {"data": {"type": "apps", "id": APP}}, "territoryAvailabilities": {"data": rel}}},
        "included": inc}), f"availability in {len(ids)} territories")


def attach(detail_id, path):
    _, old = call("GET", f"/v1/appStoreReviewDetails/{detail_id}/appStoreReviewAttachments")
    for o in old.get("data", []):
        call("DELETE", f"/v1/appStoreReviewAttachments/{o['id']}")
    data = open(path, "rb").read()
    name = os.path.basename(path)
    out = check(call("POST", "/v1/appStoreReviewAttachments", {"data": {"type": "appStoreReviewAttachments",
                "attributes": {"fileName": name, "fileSize": len(data)},
                "relationships": {"appStoreReviewDetail": {"data": {"type": "appStoreReviewDetails", "id": detail_id}}}}}), f"reserve {name}")
    if "data" not in out:
        return
    aid = out["data"]["id"]
    for op in out["data"]["attributes"]["uploadOperations"]:
        chunk = data[op["offset"]:op["offset"] + op["length"]]
        req = urllib.request.Request(op["url"], data=chunk, method=op["method"], headers={h["name"]: h["value"] for h in op["requestHeaders"]})
        urllib.request.urlopen(req).read()
    check(call("PATCH", f"/v1/appStoreReviewAttachments/{aid}", {"data": {"type": "appStoreReviewAttachments", "id": aid,
          "attributes": {"uploaded": True, "sourceFileChecksum": hashlib.md5(data).hexdigest()}}}), f"attach {name}")


def version(md, notes, shots, version_string, video):
    _, vers = call("GET", f"/v1/apps/{APP}/appStoreVersions?filter%5Bplatform%5D=IOS&limit=10")
    _, src = call("GET", f"/v1/apps/{CONTACT_SOURCE_APP}/betaAppReviewDetail")
    contact = {k: src["data"]["attributes"][k] for k in ("contactFirstName", "contactLastName", "contactPhone", "contactEmail")}
    for v in vers["data"]:
        if v["attributes"]["appStoreState"] not in ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED"):
            continue
        print(f"Version {v['attributes']['versionString']}")
        attrs = {"copyright": row(md, "Copyright")}
        if version_string and v["attributes"]["versionString"] != version_string:
            attrs["versionString"] = version_string
        check(call("PATCH", f"/v1/appStoreVersions/{v['id']}", {"data": {"type": "appStoreVersions", "id": v["id"], "attributes": attrs}}),
              "copyright" + (f" and version {version_string}" if "versionString" in attrs else ""))
        _, vl = call("GET", f"/v1/appStoreVersions/{v['id']}/appStoreVersionLocalizations")
        loc = next(x for x in vl["data"] if x["attributes"]["locale"] == "en-US")
        check(call("PATCH", f"/v1/appStoreVersionLocalizations/{loc['id']}", {"data": {"type": "appStoreVersionLocalizations", "id": loc["id"], "attributes": {
            "description": block(md, "Description"), "keywords": row(md, "Keywords"), "promotionalText": block(md, "Promotional text"),
            "supportUrl": row(md, "Support URL"), "marketingUrl": row(md, "Marketing URL")}}}), "description, keywords, promo, URLs")

        s, rd = call("GET", f"/v1/appStoreVersions/{v['id']}/appStoreReviewDetail")
        attrs = {**contact, "demoAccountRequired": False, "notes": notes}
        if s < 400 and rd.get("data"):
            check(call("PATCH", f"/v1/appStoreReviewDetails/{rd['data']['id']}", {"data": {"type": "appStoreReviewDetails", "id": rd["data"]["id"], "attributes": attrs}}), "review details")
        else:
            check(call("POST", "/v1/appStoreReviewDetails", {"data": {"type": "appStoreReviewDetails", "attributes": attrs,
                  "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": v["id"]}}}}}), "review details")

        detail = call("GET", f"/v1/appStoreVersions/{v['id']}/appStoreReviewDetail")[1].get("data")
        if video and detail:
            attach(detail["id"], video)

        if not shots:
            continue
        _, sets = call("GET", f"/v1/appStoreVersionLocalizations/{loc['id']}/appScreenshotSets")
        have = {x["attributes"]["screenshotDisplayType"]: x["id"] for x in sets.get("data", [])}
        for dtype, folder in SETS:
            d = os.path.join(HERE, folder)
            if not os.path.isdir(d):
                print(f"  - no screenshots in {folder}, run make.sh first")
                continue
            if dtype in have:
                _, old = call("GET", f"/v1/appScreenshotSets/{have[dtype]}/appScreenshots")
                for o in old.get("data", []):
                    call("DELETE", f"/v1/appScreenshots/{o['id']}")
                set_id = have[dtype]
            else:
                out = check(call("POST", "/v1/appScreenshotSets", {"data": {"type": "appScreenshotSets", "attributes": {"screenshotDisplayType": dtype},
                            "relationships": {"appStoreVersionLocalization": {"data": {"type": "appStoreVersionLocalizations", "id": loc["id"]}}}}}), f"set {dtype}")
                if "data" not in out:
                    continue
                set_id = out["data"]["id"]
            for f in sorted(os.listdir(d)):
                if f.endswith(".png"):
                    upload_shot(set_id, os.path.join(d, f))


def main():
    md = apple_section(open(os.path.join(HERE, "listing.md")).read())
    notes = open(os.path.join(HERE, "review-notes.md")).read().strip()
    assert len(row(md, "Subtitle")) <= 30
    assert len(row(md, "Keywords")) <= 100
    assert len(block(md, "Promotional text")) <= 170
    assert len(block(md, "Description")) <= 4000
    assert len(notes) <= 4000
    version_string = next((a.split("=", 1)[1] for a in sys.argv if a.startswith("--version=")), None)
    video = next((a.split("=", 1)[1] for a in sys.argv if a.startswith("--video=")), None)
    app_info(md)
    pricing()
    version(md, notes, "--no-shots" not in sys.argv, version_string, video)


if __name__ == "__main__":
    main()
