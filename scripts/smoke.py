#!/usr/bin/env python3
"""Developer 1 stack smoke test; uses only the Python standard library."""
import json
import os
import time
import uuid
from urllib.request import Request, urlopen, build_opener, ProxyHandler, install_opener
from urllib.error import HTTPError, URLError

# Local smoke probes must not use the workstation HTTP proxy.
install_opener(build_opener(ProxyHandler({})))

GATEWAY = os.getenv("GATEWAY_URL", "http://localhost:8080")
TOKEN = None

def request(base, path, method="GET", body=None, expected=200):
    headers = {"Accept": "application/json"}
    if TOKEN:
        headers["Authorization"] = "Bearer " + TOKEN
    data = None
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    try:
        response = urlopen(Request(base + path, data=data, headers=headers, method=method), timeout=10)
    except HTTPError as error:
        response = error
    with response:
        payload = response.read()
        assert response.code == expected, (path, response.code, payload.decode())
        return (json.loads(payload) if payload else None), response.headers

# Infrastructure ports are deliberately not published. Wait for an actual routed login.
for attempt in range(60):
    try:
        result, _ = request(GATEWAY, "/api/v1/auth/login", "POST", {
            "nickname": os.environ["BOOTSTRAP_NICKNAME"], "password": os.environ["BOOTSTRAP_PASSWORD"]})
        TOKEN = result["accessToken"]
        break
    except (AssertionError, URLError):
        if attempt == 59:
            raise
        time.sleep(2)

for name in ("project", "tracking", "registry"):
    spec, _ = request(GATEWAY, "/v3/api-docs/" + name)
    assert "openapi" in spec
request(GATEWAY, "/internal/projects/" + str(uuid.uuid4()), expected=403)

suffix = uuid.uuid4().hex[:12]
user, _ = request(GATEWAY, "/api/v1/users", "POST",
                  {"nickname": "smoke_" + suffix, "password": "smoke-password-123", "role": "ML_ENGINEER"}, 201)
supervisor_token = TOKEN
login, _ = request(GATEWAY, "/api/v1/auth/login", "POST",
                   {"nickname": "smoke_" + suffix, "password": "smoke-password-123"})
TOKEN = login["accessToken"]
request(GATEWAY, "/api/v1/users", "POST",
        {"nickname": "forbidden_" + suffix, "password": "smoke-password-123", "role": "SUPERVISOR"}, 403)
profile, _ = request(GATEWAY, "/api/v1/auth/me")
assert profile["id"] == user["id"] and "passwordHash" not in profile and "password" not in profile
project, _ = request(GATEWAY, "/api/v1/projects", "POST",
                     {"name": "smoke-" + suffix}, 201)
path = "/api/v1/projects/" + project["id"] + "/experiments"
experiment, headers = request(GATEWAY, path, "POST", {"name": "baseline"}, 201)
assert headers["Location"].startswith(GATEWAY + path + "/"), headers["Location"]
rows, headers = request(GATEWAY, path + "?size=100")
assert len(rows) == 1 and headers["X-Total-Count"] == "1"
request(GATEWAY, path + "/" + experiment["id"], "DELETE", expected=204)
request(GATEWAY, path + "/" + experiment["id"], expected=404)
rows, headers = request(GATEWAY, path)
assert rows == [] and headers["X-Total-Count"] == "0"
request(GATEWAY, "/api/v1/projects/" + project["id"] + "/members/" + user["id"], "DELETE", expected=422)
TOKEN = None
request(GATEWAY, "/api/v1/projects", expected=401)
print("Developer 1 security smoke checks passed.")
