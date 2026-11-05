#!/usr/bin/env python3
"""Project/auth smoke through the public gateway."""
from smoke_client import request, scenario, login
import uuid

users, tokens, project, experiment = scenario()
engineer, reviewer = tokens["ML_ENGINEER"], tokens["REVIEWER"]
request("/api/v1/projects", expected=401)
me, _ = request("/api/v1/auth/me", token=engineer)
assert me["id"] == users["ML_ENGINEER"]["id"] and "passwordHash" not in me and "password" not in me
request("/api/v1/users", "POST", {"nickname": "forbidden", "password": "password123", "role": "SUPERVISOR"}, 403, engineer)
path = "/api/v1/projects/" + project["id"] + "/experiments"
request(path, "POST", {"name": "forbidden"}, 403, reviewer)
rows, headers = request(path + "?size=100", token=reviewer)
assert len(rows) == 1 and headers["X-Total-Count"] == "1"
nickname, password = "viewer_" + uuid.uuid4().hex, uuid.uuid4().hex
viewer, _ = request("/api/v1/users", "POST", {"nickname": nickname, "password": password, "role": "ML_ENGINEER"}, 201, tokens["SUPERVISOR"])
viewer_token = login(nickname, password)
project_path = "/api/v1/projects/" + project["id"]
request(project_path, expected=403, token=viewer_token)
request(project_path + "/members", "POST", {"userId": viewer["id"], "role": "VIEWER"}, 201, engineer)
request(project_path, token=viewer_token)
request(path, "POST", {"name": "forbidden-viewer"}, 403, viewer_token)
request(project_path + "/members/" + viewer["id"], "DELETE", expected=204, token=engineer)
request(project_path, expected=403, token=viewer_token)
request("/internal/projects/" + project["id"], expected=403, token=engineer)
for name in ("project", "tracking", "registry"):
    spec, _ = request("/v3/api-docs/" + name)
    assert "bearerAuth" in spec["components"]["securitySchemes"]
print("Project/JWT smoke passed")
