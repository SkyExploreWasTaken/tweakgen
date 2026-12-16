#!/usr/bin/env python3
"""
Zero-dependency stdio MCP (Model Context Protocol) bridge for TweakGen.
Wraps the TweakGen HTTP REST API as MCP tools for Claude Code / Antigravity CLI.

Environment variables:
  TWEAKGEN_URL   (default: http://127.0.0.1:29483)
  TWEAKGEN_TOKEN (optional Bearer token)
"""
import json
import os
import sys
import urllib.error
import urllib.request

BASE_URL = os.environ.get("TWEAKGEN_URL", "http://127.0.0.1:29483").rstrip("/")
TOKEN = os.environ.get("TWEAKGEN_TOKEN", "")


def http_call(method: str, path: str, body=None, timeout: int = 65):
    headers = {"Accept": "application/json"}
    if TOKEN:
        headers["Authorization"] = f"Bearer {TOKEN}"
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode("utf-8")
    req = urllib.request.Request(f"{BASE_URL}{path}", data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, json.loads(raw) if raw.strip() else None
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        try:
            return e.code, json.loads(raw)
        except Exception:
            return e.code, {"error": raw}
    except Exception as e:
        return 0, {"error": str(e)}


TOOLS = [
    {
        "name": "tweakgen_health",
        "description": "Check TweakGen server health, mode, and active tweak count.",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "tweakgen_next_request",
        "description": "Long-poll for the next QUEUED in-game tweak request.",
        "inputSchema": {
            "type": "object",
            "properties": {"wait": {"type": "integer", "description": "Wait seconds (0-60)", "default": 30}},
        },
    },
    {
        "name": "tweakgen_claim_request",
        "description": "Claim a queued request (marks IN_PROGRESS and notifies player).",
        "inputSchema": {
            "type": "object",
            "properties": {"id": {"type": "string"}},
            "required": ["id"],
        },
    },
    {
        "name": "tweakgen_reject_request",
        "description": "Reject a request with a reason (e.g. in AI_DECIDES mode).",
        "inputSchema": {
            "type": "object",
            "properties": {"id": {"type": "string"}, "reason": {"type": "string"}},
            "required": ["id", "reason"],
        },
    },
    {
        "name": "tweakgen_submit_tweak",
        "description": "Compile, security-scan, and hot-load a Java 21 tweak onto the live server.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "id": {"type": "string"},
                "requestId": {"type": "string"},
                "name": {"type": "string"},
                "description": {"type": "string"},
                "mainClass": {"type": "string"},
                "author": {"type": "string"},
                "files": {"type": "object", "additionalProperties": {"type": "string"}},
            },
            "required": ["id", "mainClass", "files"],
        },
    },
    {
        "name": "tweakgen_list_tweaks",
        "description": "List all installed tweaks and their metadata.",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "tweakgen_rollback_tweak",
        "description": "Roll back a tweak to its previous compiled version.",
        "inputSchema": {
            "type": "object",
            "properties": {"id": {"type": "string"}},
            "required": ["id"],
        },
    },
    {
        "name": "tweakgen_server_logs",
        "description": "Fetch recent TweakGen & tweak log lines.",
        "inputSchema": {
            "type": "object",
            "properties": {"lines": {"type": "integer", "default": 50}},
        },
    },
    {
        "name": "tweakgen_server_info",
        "description": "Get Minecraft version, worlds, online players, and loaded plugins.",
        "inputSchema": {"type": "object", "properties": {}},
    },
]


def call_tool(name: str, args: dict):
    if name == "tweakgen_health":
        return http_call("GET", "/api/health")
    if name == "tweakgen_next_request":
        wait = int(args.get("wait", 30))
        return http_call("GET", f"/api/requests/next?wait={wait}")
    if name == "tweakgen_claim_request":
        return http_call("POST", f"/api/requests/{args['id']}/claim")
    if name == "tweakgen_reject_request":
        return http_call("POST", f"/api/requests/{args['id']}/reject", {"reason": args["reason"]})
    if name == "tweakgen_submit_tweak":
        return http_call("POST", "/api/tweaks", args)
    if name == "tweakgen_list_tweaks":
        return http_call("GET", "/api/tweaks")
    if name == "tweakgen_rollback_tweak":
        return http_call("POST", f"/api/tweaks/{args['id']}/rollback")
    if name == "tweakgen_server_logs":
        lines = int(args.get("lines", 50))
        return http_call("GET", f"/api/server/logs?lines={lines}")
    if name == "tweakgen_server_info":
        return http_call("GET", "/api/server/info")
    return 404, {"error": f"Unknown tool: {name}"}


def main():
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        msg = json.loads(line)
        req_id = msg.get("id")
        method = msg.get("method")
        if method == "initialize":
            res = {
                "protocolVersion": "2024-11-05",
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "tweakgen-mcp", "version": "1.0.0"},
            }
        elif method == "notifications/initialized":
            continue
        elif method == "tools/list":
            res = {"tools": TOOLS}
        elif method == "tools/call":
            params = msg.get("params", {})
            status, payload = call_tool(params.get("name", ""), params.get("arguments", {}))
            res = {"content": [{"type": "text", "text": json.dumps({"status": status, "data": payload}, indent=2)}]}
        else:
            if req_id is None:
                continue
            sys.stdout.write(json.dumps({"jsonrpc": "2.0", "id": req_id, "error": {"code": -32601, "message": "Method not found"}}) + "\n")
            sys.stdout.flush()
            continue

        if req_id is not None:
            sys.stdout.write(json.dumps({"jsonrpc": "2.0", "id": req_id, "result": res}) + "\n")
            sys.stdout.flush()


if __name__ == "__main__":
    main()
