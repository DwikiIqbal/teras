def test_health_requires_token(client):
    assert client.get("/v1/health").status_code == 401


def test_health_rejects_wrong_token(client):
    r = client.get("/v1/health", headers={"Authorization": "Bearer nope"})
    assert r.status_code == 401


def test_health_ok(client, auth):
    r = client.get("/v1/health", headers=auth)
    assert r.status_code == 200 and r.json() == {"status": "ok", "version": "0.1.0"}
