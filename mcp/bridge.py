#!/usr/bin/env python3
"""Local MCP stdio server. Connects to the Android app through adb forward."""
import json
import os
import socket
import sys

VERSION = "2025-11-25"
SUPPORTED = {VERSION, "2025-06-18", "2025-03-26", "2024-11-05"}
INFO = {"name": "produtividade-android", "version": "1.5.0"}
S = {"type": "string"}
B = {"type": "boolean"}
N = {"type": "integer", "minimum": 0}
K = {"type": "string", "enum": ["goal", "area", "project", "task", "list", "check", "reminder"]}
R = {"type": "string", "enum": ["none", "daily", "weekly", "monthly"]}
FIELDS = {"title": S, "notes": S, "due": S, "reminder_at": S, "alarm": B, "repeat": R}
def tool(name, description, props, required=(), read=False):
    return {"name": name, "description": description,
            "inputSchema": {"type": "object", "properties": props, "required": list(required), "additionalProperties": False},
            "annotations": {"readOnlyHint": read, "destructiveHint": False, "openWorldHint": False}}
TOOLS = [
    tool("status", "Consult local permission mode, timezone, time and alarm permissions.", {}, read=True),
    tool("list_items", "List goals, branches, tasks, checklists and reminders. Filter by kind, parent ID or title; paginate with next_offset. Empty parent ID selects roots.", {"kind": K, "parent_id": S, "query": S, "offset": N, "limit": {"type":"integer","minimum":1,"maximum":100}}, read=True),
    tool("get_item", "Read an item by ID.", {"id": S}, ["id"], True),
    tool("create_item", "Create a goal, branch (area/project), nested branch, task, checklist (list/check) or reminder. Use IDs from list_items for parent_id. due is YYYY-MM-DD; reminder_at is an ISO 8601 instant with timezone. Reminder requires reminder_at.", {"kind": K, "parent_id": S, **FIELDS}, ["kind","title"]),
    tool("edit_item", "Edit title, notes, due date or reminder. Omitted fields stay unchanged. Empty reminder_at removes task reminder. Changing a reminder requires a future timestamp.", {"id": S, **FIELDS}, ["id"]),
    tool("set_done", "Complete or reopen a task, checklist entry or reminder.", {"id": S, "done": B}, ["id","done"]),
    tool("move_item", "Move a task or branch within its current tree. Descendants follow. Cycles and invalid parents are rejected.", {"id": S, "parent_id": S}, ["id","parent_id"]),
]
BY_NAME = {t["name"]: t for t in TOOLS}
def local_call(name, args):
    token = os.environ.get("PRODUTIVIDADE_TOKEN", "")
    if len(token) != 64 or any(c not in "0123456789abcdef" for c in token):
        raise RuntimeError("Configure PRODUTIVIDADE_TOKEN with the current app session key.")
    with socket.create_connection(("127.0.0.1", 18765), timeout=12) as conn:
        conn.settimeout(15)
        payload = json.dumps({"token": token, "tool": name, "arguments": args}, ensure_ascii=False).encode("utf-8") + b"\n"
        if len(payload) >= 65536:
            raise ValueError("Request too large")
        conn.sendall(payload)
        with conn.makefile("rb") as reader:
            line = reader.readline(4_194_305)
        if not line or len(line) > 4_194_304:
            raise RuntimeError("Missing or oversized reply")
        return json.loads(line)
def rpc_error(id_, code, message):
    return {"jsonrpc":"2.0", "id":id_, "error":{"code":code,"message":message}}
def handle(req, call=local_call):
    if not isinstance(req, dict) or req.get("jsonrpc") != "2.0" or not isinstance(req.get("method"), str):
        return rpc_error(None, -32600, "Invalid request")
    if "id" not in req:
        return None
    id_ = req["id"]
    method = req["method"]
    params = req.get("params", {})
    if not isinstance(params, dict):
        return rpc_error(id_, -32602, "Invalid params")
    if method == "initialize":
        requested = params.get("protocolVersion")
        result = {"protocolVersion": requested if requested in SUPPORTED else VERSION, "capabilities":{"tools":{}}, "serverInfo":INFO, "instructions":"Requires an active local Android session; start read-only and enable editing on the phone if needed. No deletion."}
    elif method == "ping":
        result = {}
    elif method == "tools/list":
        result = {"tools": TOOLS}
    elif method == "tools/call":
        name = params.get("name")
        args = params.get("arguments", {})
        if not isinstance(name,str) or name not in BY_NAME or not isinstance(args,dict):
            return rpc_error(id_, -32602, "Unknown tool or invalid arguments")
        spec = BY_NAME[name]["inputSchema"]
        if any(k not in spec["properties"] for k in args) or any(k not in args for k in spec["required"]):
            return rpc_error(id_, -32602, "Invalid arguments")
        for k,v in args.items():
            rule=spec["properties"][k];kind=rule["type"]
            if (kind=="string" and not isinstance(v,str)) or (kind=="boolean" and type(v)!=bool) or (kind=="integer" and type(v)!=int):
                return rpc_error(id_,-32602,"Invalid argument type")
            if ("enum" in rule and v not in rule["enum"]) or ("minimum" in rule and v<rule["minimum"]) or ("maximum" in rule and v>rule["maximum"]):
                return rpc_error(id_,-32602,"Argument out of range")
        try:
            response = call(name,args)
        except (OSError,ValueError,RuntimeError):
            response = {"error":"Local connection unavailable. Check app session, token and adb forward; verify state before retrying a write."}
        result = {"content":[{"type":"text","text":json.dumps(response,ensure_ascii=False)}],"isError":"error" in response}
    else:
        return rpc_error(id_,-32601,"Method not found")
    return {"jsonrpc":"2.0","id":id_,"result":result}
def main():
    for line in sys.stdin:
        try:
            req=json.loads(line)
        except ValueError:
            reply=rpc_error(None,-32700,"Parse error")
        else:
            reply=handle(req)
        if reply is not None:
            print(json.dumps(reply,ensure_ascii=False),flush=True)
if __name__ == "__main__":
    main()
