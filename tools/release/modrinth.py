#!/usr/bin/env python3
"""Publishes one GitHub release of VelocityConduit on Modrinth (.github/workflows/modrinth.yml runs it).

It uploads the release's jar as a Modrinth version (its GitHub release notes become the changelog), marks it as
running on the server only, then copies docs/modrinth/DESCRIPTION.md to the project page, so the page follows the
repository. Safe to run again: a version that is already on Modrinth is not uploaded twice.

Environment:
  MODRINTH_TOKEN       a Modrinth personal access token (scopes: Create versions, Read versions, Write versions,
                       Read projects, Write projects)
  MODRINTH_PROJECT_ID  the project's ID or slug
  TAG                  the release tag, for example v1.6.1
  JAR                  the jar to upload
  RELEASE_JSON         `gh release view <tag> --json name,body,isPrerelease` of that release
  DESCRIPTION          the page text (optional; docs/modrinth/DESCRIPTION.md)
  MODRINTH_VERSION_TYPE  release, beta or alpha for every version (optional; the open beta sets beta). Without it a
                       version with a "-" (1.7.0-beta.1) is a beta and any other a release. A version already on
                       Modrinth is changed to it too.
  MODRINTH_API         another API base, for example https://staging-api.modrinth.com/v2 (optional)

With --dry-run nothing is written: it prints what it would send (it still reads Modrinth's list of game versions).
"""

import json
import os
import sys
import urllib.error
import urllib.request
import uuid

API = os.environ.get("MODRINTH_API", "https://api.modrinth.com/v2").rstrip("/")
# The version's environment (where it runs) is only in the v3 API, next to v2.
API_V3 = API[:-3] + "/v3" if API.endswith("/v2") else API
# A Velocity plugin runs on the proxy: Modrinth's "server only".
ENVIRONMENT = "server_only"
# Velocity proxies every Minecraft release from 1.7.2 on; Modrinth lists a version's game versions explicitly.
OLDEST_GAME_VERSION = "1.7.2"


def user_agent(version):
    return "AnyaChann/VelocityConduit/" + version + " (GitHub Actions release)"


def call(method, path, version, token=None, body=None, content_type=None, base=None, soft=False):
    request = urllib.request.Request((base or API) + path, data=body, method=method)
    request.add_header("User-Agent", user_agent(version))
    if token:
        request.add_header("Authorization", token)
    if content_type:
        request.add_header("Content-Type", content_type)
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            text = response.read().decode("utf-8")
            return response.status, (json.loads(text) if text.strip() else None)
    except urllib.error.HTTPError as error:
        detail = error.read().decode("utf-8", "replace")
        message = "Modrinth answered %s %s with %s: %s" % (method, path, error.code, detail[:500])
        if soft:
            print("::warning::" + message)
            return error.code, None
        raise SystemExit("::error::" + message)


def game_versions(version):
    """Every Minecraft release from 1.7.2 on, oldest first, as Modrinth names them."""
    _, tags = call("GET", "/tag/game_version", version)
    releases = [tag for tag in tags if tag.get("version_type") == "release"]
    oldest = next((tag for tag in releases if tag.get("version") == OLDEST_GAME_VERSION), None)
    if oldest is None:
        raise SystemExit("::error::Modrinth lists no game version " + OLDEST_GAME_VERSION)
    chosen = [tag for tag in releases if tag.get("date", "") >= oldest["date"]]
    chosen.sort(key=lambda tag: tag["date"])
    return [tag["version"] for tag in chosen]


def multipart(fields, files):
    boundary = "----vc" + uuid.uuid4().hex
    parts = []
    for name, value in fields.items():
        parts.append(("--%s\r\nContent-Disposition: form-data; name=\"%s\"\r\n\r\n" % (boundary, name)).encode("utf-8"))
        parts.append(value.encode("utf-8"))
        parts.append(b"\r\n")
    for name, (filename, content, kind) in files.items():
        parts.append(("--%s\r\nContent-Disposition: form-data; name=\"%s\"; filename=\"%s\"\r\nContent-Type: %s\r\n\r\n"
                      % (boundary, name, filename, kind)).encode("utf-8"))
        parts.append(content)
        parts.append(b"\r\n")
    parts.append(("--%s--\r\n" % boundary).encode("utf-8"))
    return b"".join(parts), "multipart/form-data; boundary=" + boundary


NAME_LIMIT = 64


def version_name(release_name, version):
    """The release's title, cut to Modrinth's limit for a version name (64 characters) at a word, with an ellipsis."""
    name = (release_name or "").strip() or "VelocityConduit " + version
    if len(name) <= NAME_LIMIT:
        return name
    # a whole clause reads best: up to the last comma or semicolon that fits
    for separator in (", ", "; "):
        clause = name.rfind(separator, 0, NAME_LIMIT)
        if clause > len("VelocityConduit " + version):
            return name[:clause]
    cut = name[:NAME_LIMIT - 1].rstrip()
    space = cut.rfind(" ")
    if space > len("VelocityConduit " + version):
        cut = cut[:space]
    return cut.rstrip(" ,;:—-") + "…"


def main():
    dry_run = "--dry-run" in sys.argv[1:]
    tag = os.environ["TAG"]
    version = tag[1:] if tag.startswith("v") else tag
    token = os.environ.get("MODRINTH_TOKEN", "")
    project = os.environ.get("MODRINTH_PROJECT_ID", "")
    if not dry_run and (not token or not project):
        raise SystemExit("::error::MODRINTH_TOKEN and MODRINTH_PROJECT_ID are both needed")
    jar = os.environ["JAR"]
    with open(os.environ["RELEASE_JSON"], encoding="utf-8") as handle:
        release = json.load(handle)
    description_path = os.environ.get("DESCRIPTION", "")

    prerelease = bool(release.get("isPrerelease"))
    channel = os.environ.get("MODRINTH_VERSION_TYPE", "").strip().lower()
    if channel and channel not in ("release", "beta", "alpha"):
        raise SystemExit("::error::MODRINTH_VERSION_TYPE is '%s'; it can be release, beta or alpha" % channel)
    if not channel:
        channel = ("alpha" if "alpha" in version else "beta") if prerelease else "release"
    data = {
        "project_id": project or "<project>",
        "name": version_name(release.get("name"), version),
        "version_number": version,
        "changelog": release.get("body") or "",
        "dependencies": [],
        "game_versions": game_versions(version),
        "version_type": channel,
        "loaders": ["velocity"],
        "featured": False,
        "status": "listed",
        "file_parts": ["jar"],
        "primary_file": "jar",
    }

    if dry_run:
        shown = dict(data)
        shown["game_versions"] = "%d versions, %s to %s" % (len(data["game_versions"]), data["game_versions"][0], data["game_versions"][-1])
        shown["changelog"] = data["changelog"][:200] + ("…" if len(data["changelog"]) > 200 else "")
        print("would upload %s (%d bytes) as:" % (os.path.basename(jar), os.path.getsize(jar)))
        print(json.dumps(shown, indent=2, ensure_ascii=False))
        if description_path:
            print("would set the page text from %s (%d characters)" % (description_path, len(open(description_path, encoding="utf-8").read())))
        return

    _, existing = call("GET", "/project/%s/version" % project, version, token)
    found = next((entry for entry in existing or [] if entry.get("version_number") == version), None)
    if found:
        version_id = found.get("id")
        print("::notice::Modrinth already has %s; nothing uploaded." % version)
        # the channel follows MODRINTH_VERSION_TYPE, so the open beta (and its end) reaches versions already there
        if found.get("version_type") != channel:
            status, _ = call("PATCH", "/version/%s" % version_id, version, token, json.dumps({"version_type": channel}).encode("utf-8"),
                             "application/json", soft=True)
            if status < 300:
                print("::notice::%s is now a %s version." % (version, channel))
    else:
        with open(jar, "rb") as handle:
            content = handle.read()
        body, kind = multipart({"data": json.dumps(data)}, {"jar": (os.path.basename(jar), content, "application/java-archive")})
        _, created = call("POST", "/version", version, token, body, kind)
        version_id = created.get("id") if created else None
        print("::notice::Published %s on Modrinth (version id %s)." % (version, version_id or "?"))

    # where it runs: the proxy only (needs the "Write versions" scope; without it, a warning)
    if version_id:
        status, _ = call("PATCH", "/version/%s" % version_id, version, token, json.dumps({"environment": ENVIRONMENT}).encode("utf-8"),
                         "application/json", base=API_V3, soft=True)
        if status < 300:
            print("::notice::%s is marked as running on the server only." % version)

    if description_path:
        with open(description_path, encoding="utf-8") as handle:
            page = handle.read()
        call("PATCH", "/project/%s" % project, version, token, json.dumps({"body": page}).encode("utf-8"), "application/json")
        print("::notice::The Modrinth page text now follows %s." % description_path)


if __name__ == "__main__":
    main()
