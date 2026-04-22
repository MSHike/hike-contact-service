#!/usr/bin/env python3
"""
Smoke-test every hike-contact-service HTTP endpoint.

For each endpoint we make a real request, assert on the status code, and write
the full request + response (including JSON body) to a log file. Tests are
chained where it makes sense — e.g. the sync-token returned by POST /sync is
fed into GET /updates.

Prerequisites:
    - Service running on localhost:8080
        (see scripts/up_local.py + `mvn spring-boot:run`)
    - `pip install requests`

Usage:
    python3 scripts/test_apis.py
    python3 scripts/test_apis.py --base http://localhost:8080 \\
                                 --domain local.hike.com \\
                                 --user-id 100 \\
                                 --log out/api_test.log
"""
import argparse
import hashlib
import json
import sys
import time
from datetime import datetime
from pathlib import Path

try:
    import requests
except ImportError:
    sys.exit("Install requests first:  pip install requests")

# Anchor paths on the script file, not CWD — otherwise running from inside
# scripts/ vs repo root creates two different `out/` directories.
ROOT = Path(__file__).resolve().parent.parent
DEFAULT_LOG = ROOT / "out" / "api_test_results.log"

# ANSI colors
G = "\033[32m"; R = "\033[31m"; Y = "\033[33m"; B = "\033[34m"; D = "\033[2m"; N = "\033[0m"


def sha256(s: str) -> str:
    """Deterministic phone-hash used throughout the suite."""
    return hashlib.sha256(s.encode()).hexdigest()


def truncate(s: str, n: int = 2000) -> str:
    return s if len(s) <= n else s[:n] + f"... <{len(s) - n} more bytes truncated>"


class ApiTester:
    def __init__(self, base: str, domain: str, user_id: int, log_path: Path):
        self.base = base.rstrip("/")
        self.headers = {
            "Content-Type": "application/json",
            "X-Api-Domain": domain,
            "X-User-Id": str(user_id),
        }
        self.log_path = log_path
        self.log_path.parent.mkdir(parents=True, exist_ok=True)
        self.log = self.log_path.open("w")
        self.results = []    # list of (name, ok, status_code, duration_ms)
        self.last_sync_token = None

    # ---------- logging ----------
    def _log(self, text: str):
        self.log.write(text + "\n")
        self.log.flush()

    def _log_header(self):
        self._log(f"# hike-contact-service API smoke test")
        self._log(f"# started : {datetime.now().isoformat()}")
        self._log(f"# base    : {self.base}")
        self._log(f"# headers : {self.headers}")
        self._log("#" + "─" * 79)

    def _log_footer(self, passed, failed):
        self._log("#" + "─" * 79)
        self._log(f"# finished: {datetime.now().isoformat()}")
        self._log(f"# passed  : {passed}")
        self._log(f"# failed  : {failed}")

    # ---------- the actual request runner ----------
    def call(self, name, method, path, *,
             body=None, params=None, override_headers=None, expect=200,
             extract_token=False):
        url = f"{self.base}{path}"
        hdrs = dict(self.headers)
        if override_headers is not None:
            hdrs = override_headers

        print(f"{B}▶ {name:<26}{N} {method:<6} {path}")

        self._log("")
        self._log("=" * 80)
        self._log(f"[{datetime.now().isoformat()}] {name}")
        self._log(f"  → {method} {url}")
        if params:
            self._log(f"    params: {params}")
        if hdrs:
            self._log(f"    headers: {json.dumps(hdrs)}")
        if body is not None:
            self._log(f"    body: {truncate(json.dumps(body))}")

        start = time.time()
        try:
            resp = requests.request(
                method, url,
                headers=hdrs,
                params=params,
                json=body,
                timeout=15,
            )
        except Exception as e:
            dur = int((time.time() - start) * 1000)
            self._log(f"  ← ERROR after {dur}ms: {e}")
            print(f"  {R}ERROR{N} {e}")
            self.results.append((name, False, 0, dur))
            return None

        dur = int((time.time() - start) * 1000)

        # capture sync token if the response carries one
        resp_json = None
        try:
            resp_json = resp.json()
        except ValueError:
            pass

        body_out = (
            json.dumps(resp_json, indent=2, default=str)
            if resp_json is not None
            else (resp.text or "(empty)")
        )

        self._log(f"  ← {resp.status_code} {resp.reason}  ({dur}ms)")
        self._log(f"    response:\n{truncate(body_out, 4000)}")

        expected_list = expect if isinstance(expect, (list, tuple)) else [expect]
        ok = resp.status_code in expected_list

        icon = f"{G}PASS{N}" if ok else f"{R}FAIL{N}"
        extra = "" if ok else f" {D}(expected {expect}){N}"
        print(f"  {icon} {resp.status_code} {D}in {dur}ms{N}{extra}")

        if extract_token and isinstance(resp_json, dict) and resp_json.get("syncToken"):
            self.last_sync_token = resp_json["syncToken"]

        self.results.append((name, ok, resp.status_code, dur))
        return resp_json

    def close(self):
        self.log.close()

    def summary(self):
        passed = sum(1 for _, ok, *_ in self.results if ok)
        failed = len(self.results) - passed
        return passed, failed


def main():
    ap = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    ap.add_argument("--base",    default="http://localhost:8080", help="service base URL")
    ap.add_argument("--domain",  default="local.hike.com",        help="tenant api domain")
    ap.add_argument("--user-id", type=int, default=100,           help="caller's X-User-Id")
    ap.add_argument("--log",     default=str(DEFAULT_LOG),         help="log file path")
    args = ap.parse_args()

    t = ApiTester(args.base, args.domain, args.user_id, Path(args.log))
    t._log_header()

    # Generate deterministic phone hashes once (same hash across runs → idempotent)
    phones = {f"p{i}": sha256(f"+91999000{i:04d}") for i in range(8)}

    print(f"\n{Y}═══ Health / docs ═══{N}")
    t.call("health",
           "GET", "/actuator/health",
           override_headers={}, expect=[200, 503])

    t.call("openapi_docs",
           "GET", "/v3/api-docs",
           override_headers={}, expect=200)

    print(f"\n{Y}═══ Bulk sync (creates some matches + unmatched) ═══{N}")
    t.call("sync_initial",
           "POST", "/v1/contacts/sync",
           body={"contacts": [
               {"hashedPhone": phones["p0"], "name": "Alice"},
               {"hashedPhone": phones["p1"], "name": "Bob"},
               {"hashedPhone": phones["p2"], "name": "Charlie"},
           ]},
           expect=200,
           extract_token=True)

    print(f"\n{Y}═══ Core CRUD ═══{N}")
    t.call("get_my_contacts",
           "GET", "/v1/contacts",
           params={"page": 0, "size": 50}, expect=200)

    add_resp = t.call("add_single_contact",
                      "POST", "/v1/contacts",
                      body={"hashedPhone": phones["p3"], "name": "Dave"},
                      expect=201)

    # If the add happened to resolve to a real user, try removing it.
    added_uid = (add_resp or {}).get("contactUserId") if isinstance(add_resp, dict) else None
    t.call("remove_single_contact",
           "DELETE", "/v1/contacts",
           params={"contactUserId": added_uid or 999999},
           # 204 if resolved + existed, 404 otherwise (both are legitimate outcomes)
           expect=[204, 404])

    print(f"\n{Y}═══ Discovery / resolution ═══{N}")
    t.call("resolve_phones",
           "POST", "/v1/contacts/resolve",
           body={"hashedPhones": [phones["p0"], phones["p1"], phones["p5"]]},
           expect=200)

    t.call("discover",
           "GET", "/v1/contacts/discover",
           expect=200)

    t.call("reverse_lookup",
           "GET", "/v1/contacts/reverse",
           params={"page": 0, "size": 50}, expect=200)

    print(f"\n{Y}═══ Incremental sync ═══{N}")
    # Prefer the token we grabbed from sync_initial; fall back to epoch.
    since = t.last_sync_token or "MA=="
    t.call("updates_since_sync",
           "GET", "/v1/contacts/updates",
           params={"since": since}, expect=200)

    print(f"\n{Y}═══ Upload (sync path, below async threshold) ═══{N}")
    t.call("upload_small",
           "POST", "/v1/contacts/upload",
           body={"contacts": [
               {"hashedPhone": phones["p6"], "name": "Eve"},
               {"hashedPhone": phones["p7"], "name": "Frank"},
           ]},
           expect=[200, 202])

    print(f"\n{Y}═══ Destructive — run last ═══{N}")
    t.call("delete_all_contacts",
           "DELETE", "/v1/contacts/sync",
           expect=204)

    t.call("admin_cache_invalidate",
           "POST", f"/admin/cache/invalidate/{args.domain}",
           expect=204)

    print(f"\n{Y}═══ Validation / error-path checks ═══{N}")
    t.call("missing_x_user_id_header",
           "GET", "/v1/contacts",
           override_headers={"X-Api-Domain": args.domain}, expect=400)

    t.call("missing_x_api_domain_header",
           "GET", "/v1/contacts",
           override_headers={"X-User-Id": str(args.user_id)}, expect=400)

    t.call("empty_sync_payload",
           "POST", "/v1/contacts/sync",
           body={"contacts": []}, expect=400)

    t.call("malformed_json",
           "POST", "/v1/contacts",
           body={"hashedPhone": "", "name": "bad"}, expect=400)

    passed, failed = t.summary()
    t._log_footer(passed, failed)
    t.close()

    print()
    print("─" * 80)
    print(f"  Results: {G}{passed} passed{N}, "
          f"{R if failed else D}{failed} failed{N}")
    print(f"  Log:     {t.log_path.resolve()}")
    print("─" * 80)

    # Short in-terminal summary table
    print()
    for name, ok, status, dur in t.results:
        icon = f"{G}✓{N}" if ok else f"{R}✗{N}"
        print(f"  {icon}  {status or '---':<4}  {dur:>5}ms  {name}")

    sys.exit(0 if failed == 0 else 1)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(f"\n{R}Interrupted.{N}")
