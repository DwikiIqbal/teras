def test_mcp_rejects_missing_or_wrong_internal_secret(client):
    r = client.post("/internal/mcp", json={"jsonrpc": "2.0", "id": 1, "method": "tools/list"})
    assert r.status_code == 401
    r_bad = client.post(
        "/internal/mcp",
        headers={"X-Teras-Internal-Secret": "wrong"},
        json={"jsonrpc": "2.0", "id": 1, "method": "tools/list"},
    )
    assert r_bad.status_code == 401


def test_mcp_lists_and_calls_read_only_tools(client):
    headers = {"X-Teras-Internal-Secret": "test-internal-secret"}
    r = client.post(
        "/internal/mcp",
        headers=headers,
        json={"jsonrpc": "2.0", "id": 1, "method": "tools/list"},
    )
    assert r.status_code == 200
    names = {t["name"] for t in r.json()["result"]["tools"]}
    assert {
        "teras_get_recent_notifications",
        "teras_get_wallets_and_categories",
        "teras_get_server_health",
    } <= names
    assert not any("pay" in n or "transfer" in n for n in names)

    r_wallets = client.post(
        "/internal/mcp",
        headers=headers,
        json={
            "jsonrpc": "2.0",
            "id": 2,
            "method": "tools/call",
            "params": {"name": "teras_get_wallets_and_categories", "arguments": {}},
        },
    )
    assert r_wallets.status_code == 200
    assert "BRImo" in str(r_wallets.json()["result"])

    r_health = client.post(
        "/internal/mcp",
        headers=headers,
        json={
            "jsonrpc": "2.0",
            "id": 3,
            "method": "tools/call",
            "params": {"name": "teras_get_server_health", "arguments": {}},
        },
    )
    assert r_health.status_code == 200
    assert "disk_free_gb" in str(r_health.json()["result"])

    # MCP notification (no id) must succeed without -32601 error
    r_notif = client.post(
        "/internal/mcp",
        headers=headers,
        json={"jsonrpc": "2.0", "method": "notifications/initialized"},
    )
    assert r_notif.status_code in (200, 204)

    # Invalid limit returns JSON-RPC -32602 instead of 500
    r_bad = client.post(
        "/internal/mcp",
        headers=headers,
        json={
            "jsonrpc": "2.0",
            "id": 4,
            "method": "tools/call",
            "params": {"name": "teras_get_recent_notifications", "arguments": {"limit": "not-a-num"}},
        },
    )
    assert r_bad.status_code == 200
    assert r_bad.json()["error"]["code"] == -32602
