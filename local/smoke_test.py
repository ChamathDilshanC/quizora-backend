"""
File: smoke_test.py
Purpose: Drives upload -> quiz -> attempt against a running local stack (docker compose + "local" profile).
Author: ChamathDilshanC | Created: 2026-12-09 | Last Modified: 2026-12-09

Usage: python local/smoke_test.py   (standard library only)
"""

import json
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

API = "http://localhost:8081"
AUTH = "http://localhost:8090/default/token"
NOTES = (
    b"Mitochondria produce most of the cell's ATP through cellular respiration.\n\n"
    b"Chloroplasts make glucose from light energy during photosynthesis.\n"
)


def call(method, url, token=None, body=None, headers=None):
    """Returns (status, headers, parsed JSON or None) without raising on 4xx/5xx."""
    request = urllib.request.Request(url, method=method, data=body, headers=dict(headers or {}))
    if token:
        request.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            status, received, raw = response.status, response.headers, response.read()
    except urllib.error.HTTPError as error:
        status, received, raw = error.code, error.headers, error.read()
    return status, received, json.loads(raw) if raw.startswith(b"{") else None


def api(method, path, token, payload=None, expected=200, headers=None):
    body = None if payload is None else json.dumps(payload).encode()
    extra = dict(headers or {})
    if body is not None:
        extra["Content-Type"] = "application/json"
    status, _, result = call(method, API + path, token, body, extra)
    assert status == expected, f"{method} {path}: expected {expected}, got {status} {result}"
    return result


def token_for(user):
    form = urllib.parse.urlencode(
        {"grant_type": "client_credentials", "client_id": user, "client_secret": "local"}
    ).encode()
    status, _, result = call("POST", AUTH, body=form, headers={"Content-Type": "application/x-www-form-urlencoded"})
    assert status == 200, f"token request failed: {status}"
    return result["access_token"]


def wait_for(path, token, read_status):
    for _ in range(60):
        result = api("GET", path, token)
        if read_status(result) in ("READY", "FAILED"):
            assert read_status(result) == "READY", result
            return result
        time.sleep(1)
    raise AssertionError(f"timed out waiting for {path}")


def main():
    run = uuid.uuid4().hex[:8]
    alice = token_for(f"alice-{run}")
    bob = token_for(f"bob-{run}")

    assert call("GET", API + "/actuator/health")[0] == 200
    assert call("GET", API + "/api/v1/documents")[0] == 401
    assert call("GET", API + "/api/v1/documents", "not-a-token")[0] == 401
    print("ok  health is public, API rejects missing and invalid tokens")

    ticket = api("POST", "/api/v1/documents/upload-url", alice,
                 {"fileName": "notes.txt", "contentType": "text/plain", "sizeBytes": len(NOTES)})
    status, _, _ = call("PUT", ticket["uploadUrl"], body=NOTES, headers={"Content-Type": "text/plain"})
    assert status == 200, f"upload failed: {status}"
    document = api("POST", "/api/v1/documents", alice, {"s3Key": ticket["s3Key"], "title": "Cells"}, 202)
    wait_for(f"/api/v1/documents/{document['id']}/status", alice, lambda r: r["status"])
    print("ok  uploaded through a presigned URL and ingested")

    quiz = api("POST", "/api/v1/quizzes", alice,
               {"documentId": document["id"], "questionCount": 3, "difficulty": "EASY"}, 202)
    detail = wait_for(f"/api/v1/quizzes/{quiz['id']}", alice, lambda r: r["quiz"]["status"])
    assert len(detail["questions"]) == 3
    assert all(set(q) == {"id", "position", "text", "options"} for q in detail["questions"])
    api("GET", f"/api/v1/quizzes/{quiz['id']}", bob, expected=404)
    print("ok  quiz generated; no answers exposed; other users get 404")

    answers = [{"questionId": q["id"], "selectedIndex": 0} for q in detail["questions"]]
    review = api("POST", f"/api/v1/quizzes/{quiz['id']}/attempts", alice, {"answers": answers}, 201,
                 {"Idempotency-Key": f"smoke-{run}"})
    expected_score = sum(1 for q in review["questions"] if q["correctIndex"] == 0)
    assert review["attempt"]["score"] == expected_score
    assert all(q["explanation"] and q["sourcePassage"] for q in review["questions"])
    assert api("GET", "/api/v1/attempts", alice)["total"] == 1
    print(f"ok  scored {review['attempt']['score']}/{review['attempt']['total']} on the server; history updated")
    print("SMOKE TEST PASSED")


if __name__ == "__main__":
    main()
