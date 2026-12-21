#!/usr/bin/env python3
"""
Akari Face - i-upload sa GitHub at kunin ang APK (Ubuntu / Linux / Mac)

Paano gamitin (sa loob ng na-unzip na akari-face-android folder):
    python3 upload-to-github.py

Hindi kailangan ng git. Kailangan lang ng GitHub token (tingnan ang README).
"""
import base64, getpass, io, json, os, re, sys, time, urllib.error, urllib.request, zipfile
from datetime import datetime

ROOT = os.path.dirname(os.path.abspath(__file__))
API = "https://api.github.com"
SKIP = re.compile(r"(^|/)(\.git|build|\.gradle|\.idea)(/|$)|\.zip$|\.apk$|^app/akari-face\.keystore$|^local\.properties$")
G, R, Y, C, M, N = "\033[32m", "\033[31m", "\033[33m", "\033[36m", "\033[35m", "\033[0m"


def fail(msg):
    print(f"\n{R}HINDI NATULOY: {msg}{N}\n")
    sys.exit(1)


def request(method, path, body=None, token=None, raw=False):
    url = path if path.startswith("http") else API + path
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("User-Agent", "akari-face-uploader")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    if data is not None:
        req.add_header("Content-Type", "application/json")
    # not sent again when GitHub redirects to its download storage
    req.add_unredirected_header("Authorization", f"token {token}")
    with urllib.request.urlopen(req, timeout=120) as r:
        payload = r.read()
    return payload if raw else (json.loads(payload) if payload else {})


def main():
    print(f"\n{M}=== Akari Face: Upload sa GitHub + Build APK ==={N}\n")
    user = input("GitHub username: ").strip()
    repo = input("Pangalan ng repository [akari-face-app]: ").strip() or "akari-face-app"
    token = getpass.getpass("GitHub token (hindi ito lalabas sa screen): ").strip()
    if not user or not token:
        fail("Kailangan ang username at token.")
    api = lambda m, p, b=None, raw=False: request(m, p, b, token, raw)

    # 1. token
    try:
        me = api("GET", "/user")
    except urllib.error.HTTPError:
        fail("Mali o expired ang token. Gumawa ng bago (tingnan ang README).")
    if me["login"].lower() != user.lower():
        print(f"{Y}Paalala: ang token ay para kay '{me['login']}', gagamitin iyon.{N}")
    user = me["login"]
    print(f"{G}OK: naka-login bilang {user}{N}")

    # 2. repository
    info = None
    try:
        info = api("GET", f"/repos/{user}/{repo}")
    except urllib.error.HTTPError as e:
        if e.code != 404:
            fail(f"Hindi ma-check ang repository: {e}")
    if not info:
        print(f"Gumagawa ng Private repository '{repo}'...")
        try:
            info = api("POST", "/user/repos", {"name": repo, "private": True, "auto_init": True,
                                                "description": "Akari Face Attendance Android app"})
        except urllib.error.HTTPError:
            fail("Hindi makagawa ng repository. Siguraduhing naka-check ang 'repo' sa token.")
        time.sleep(4)
    branch = info.get("default_branch") or "main"

    try:
        head = api("GET", f"/repos/{user}/{repo}/git/ref/heads/{branch}")["object"]["sha"]
    except urllib.error.HTTPError:
        print("Walang laman ang repository, gumagawa ng unang commit...")
        api("PUT", f"/repos/{user}/{repo}/contents/README.md",
            {"message": "Initial commit", "branch": branch,
             "content": base64.b64encode(f"# {repo}\n".encode()).decode()})
        time.sleep(2)
        head = api("GET", f"/repos/{user}/{repo}/git/ref/heads/{branch}")["object"]["sha"]
    base_tree = api("GET", f"/repos/{user}/{repo}/git/commits/{head}")["tree"]["sha"]
    print(f"{G}OK: repository {user}/{repo} (branch {branch}){N}")

    # 3. all files in ONE commit
    files = []
    for d, dirs, names in os.walk(ROOT):
        for n in names:
            full = os.path.join(d, n)
            rel = os.path.relpath(full, ROOT).replace(os.sep, "/")
            if not SKIP.search(rel):
                files.append((rel, full))
    files.sort()
    if not any(r == ".github/workflows/build.yml" for r, _ in files):
        fail("Wala ang .github/workflows/build.yml sa folder. I-unzip ulit ang project.")
    print(f"Ina-upload ang {len(files)} files...")
    tree = []
    for i, (rel, full) in enumerate(files, 1):
        print(f"  [{i}/{len(files)}] {rel}")
        with open(full, "rb") as fh:
            blob = api("POST", f"/repos/{user}/{repo}/git/blobs",
                       {"content": base64.b64encode(fh.read()).decode(), "encoding": "base64"})
        tree.append({"path": rel, "mode": "100755" if rel.endswith(".py") else "100644", "type": "blob", "sha": blob["sha"]})
    try:
        new_tree = api("POST", f"/repos/{user}/{repo}/git/trees", {"base_tree": base_tree, "tree": tree})
        commit = api("POST", f"/repos/{user}/{repo}/git/commits",
                     {"message": f"Akari Face app upload {datetime.now():%Y-%m-%d %H:%M}",
                      "tree": new_tree["sha"], "parents": [head]})
        api("PATCH", f"/repos/{user}/{repo}/git/refs/heads/{branch}", {"sha": commit["sha"], "force": False})
    except urllib.error.HTTPError as e:
        fail("Hindi na-save ang files. Kadalasan: kulang ang token, i-check ang 'workflow' sa token "
             f"(kailangan para sa .github/workflows). Detalye: {e}")
    sha = commit["sha"]
    print(f"{G}OK: na-upload na lahat (commit {sha[:7]}){N}")

    # 4. wait for the build
    print(f"\n{C}Hinihintay ang build sa GitHub Actions (mga 3-5 minuto)...{N}")
    run = None
    for _ in range(120):
        time.sleep(10)
        try:
            runs = api("GET", f"/repos/{user}/{repo}/actions/runs?head_sha={sha}&per_page=1")
        except urllib.error.HTTPError:
            continue
        if runs.get("total_count"):
            run = runs["workflow_runs"][0]
            print(f"  {datetime.now():%H:%M:%S}  status: {run['status']}")
            if run["status"] == "completed":
                break
        else:
            print(f"  {datetime.now():%H:%M:%S}  naghihintay na magsimula...")
    if not run:
        fail(f"Hindi nagsimula ang build. Buksan ang https://github.com/{user}/{repo}/actions at i-check kung naka-enable ang Actions.")
    if run["status"] != "completed":
        fail(f"Matagal ang build. Tingnan sa {run['html_url']}")

    out_dir = os.path.expanduser("~/Desktop") if os.path.isdir(os.path.expanduser("~/Desktop")) else os.getcwd()
    if run["conclusion"] == "success":
        arts = api("GET", f"/repos/{user}/{repo}/actions/runs/{run['id']}/artifacts")
        if not arts.get("total_count"):
            fail(f"Walang APK na nakita sa build. Tingnan sa {run['html_url']}")
        data = api("GET", arts["artifacts"][0]["archive_download_url"], raw=True)
        with zipfile.ZipFile(io.BytesIO(data)) as z:
            name = next(n for n in z.namelist() if n.endswith(".apk"))
            dest = os.path.join(out_dir, os.path.basename(name))
            with open(dest, "wb") as fh:
                fh.write(z.read(name))
        print(f"\n{G}TAPOS NA! Nandito ang APK:{N}\n  {G}{dest}{N}\n")
        print("Kopyahin ito sa tablet at i-install.\n")
    else:
        print(f"\n{R}PUMALYA ANG BUILD ({run['conclusion']}). Kinukuha ang error...{N}\n")
        try:
            data = api("GET", f"/repos/{user}/{repo}/actions/runs/{run['id']}/logs", raw=True)
            text = []
            with zipfile.ZipFile(io.BytesIO(data)) as z:
                for n in sorted(z.namelist()):
                    if n.endswith(".txt"):
                        text.append(z.read(n).decode("utf-8", "replace"))
            log = "\n".join(text)
            path = os.path.join(out_dir, "akari-face-build-error.txt")
            with open(path, "w") as fh:
                fh.write(log)
            lines = log.splitlines()
            shown = 0
            for i, line in enumerate(lines):
                if re.search(r"What went wrong|error:|FAILURE:", line) and shown < 6:
                    shown += 1
                    print(f"{Y}{line}{N}")
                    for extra in lines[i + 1:i + 9]:
                        print("   " + extra)
                    print()
            print(f"{C}Buong log: {path}{N}")
            print(f"{C}I-send ang file na iyan (o screenshot ng nasa itaas) kay Claude.{N}\n")
        except Exception:
            print(f"{Y}Hindi makuha ang log. Buksan: {run['html_url']}{N}\n")


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\nKinansela.")
