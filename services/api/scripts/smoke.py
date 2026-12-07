#!/usr/bin/env python3
"""End-to-end smoke test for a running WorkTrail API.

It exercises the whole "pair -> presign -> direct PUT -> list -> metadata ->
verify" path against any S3-compatible storage (MinIO, OSS, s3rver, ...).
Only Python's standard library is required.

Usage:
    python3 scripts/smoke.py --api http://localhost:8080 \
        --vault vault-smoke --pairing-code dev-pairing-code

Exit code 0 means every step passed.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
import urllib.error
import urllib.parse
import urllib.request


def http(method: str, url: str, body=None, token: str | None = None):
    data = None
    if body is not None:
        data = json.dumps(body, ensure_ascii=False, separators=(",", ":")).encode()
    request = urllib.request.Request(url, data=data, method=method)
    if body is not None:
        request.add_header("Content-Type", "application/json")
    if token:
        request.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(request) as response:
            raw = response.read()
            try:
                return response.status, json.loads(raw)
            except json.JSONDecodeError:
                return response.status, raw
    except urllib.error.HTTPError as error:
        raw = error.read()
        try:
            return error.code, json.loads(raw)
        except json.JSONDecodeError:
            return error.code, raw


def canonical(value) -> str:
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False)


def event_hash(event: dict) -> str:
    unsigned = {key: value for key, value in event.items() if key != "hash"}
    return hashlib.sha256(canonical(unsigned).encode()).hexdigest()


def check(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--api", default="http://localhost:8080")
    parser.add_argument("--vault", default="vault-smoke")
    parser.add_argument("--pairing-code", default="dev-pairing-code")
    parser.add_argument("--device-name", default="smoke")
    args = parser.parse_args()
    api = args.api.rstrip("/")

    status, pair = http(
        "POST",
        f"{api}/api/v1/pair",
        {"vaultId": args.vault, "deviceName": args.device_name, "pairingCode": args.pairing_code},
    )
    check(status == 200, f"pair failed: {status} {pair}")
    token = pair["token"]
    device_id = pair["deviceId"]

    event = {
        "eventId": "01J00000000000000000000001",
        "vaultId": args.vault,
        "deviceId": device_id,
        "seq": 1,
        "type": "NOTE_ADDED",
        "occurredAt": "2026-12-07T00:00:00.000Z",
        "recordedAt": "2026-12-07T00:00:00.000Z",
        "actor": "smoke test",
        "payload": {"title": "smoke test", "tags": ["a", "b"], "n": 1},
        "prevHash": "0" * 64,
    }
    event["hash"] = event_hash(event)
    key = f"vaults/{args.vault}/devices/{device_id}/events/{event['eventId']}.json"
    body = json.dumps(event, ensure_ascii=False, separators=(",", ":")).encode()

    status, presigned = http(
        "POST",
        f"{api}/api/v1/vaults/{args.vault}/presign",
        {"operation": "PUT", "key": key, "contentType": "application/json", "sizeBytes": len(body)},
        token,
    )
    check(status == 200, f"presign failed: {status} {presigned}")

    put = urllib.request.Request(presigned["url"], data=body, method="PUT")
    for name, value in presigned["headers"].items():
        put.add_header(name, value)
    with urllib.request.urlopen(put) as response:
        check(response.status == 200, f"PUT failed: {response.status}")

    query = urllib.parse.urlencode({"prefix": "devices/", "limit": 100})
    status, listing = http("GET", f"{api}/api/v1/vaults/{args.vault}/objects?{query}", token=token)
    check(status == 200, f"list failed: {status} {listing}")
    keys = [item["key"] for item in listing.get("items", [])]
    check(key in keys, f"uploaded key not listed: {key}; got {keys}")

    query = urllib.parse.urlencode({"key": key})
    status, metadata = http("GET", f"{api}/api/v1/vaults/{args.vault}/objects/metadata?{query}", token=token)
    check(status == 200, f"metadata failed: {status} {metadata}")
    check(metadata.get("size") == len(body), f"metadata size mismatch: {metadata}")

    status, result = http(
        "POST", f"{api}/api/v1/vaults/{args.vault}/events/verify", {"events": [event]}, token
    )
    check(status == 200 and result.get("valid") is True, f"chain verify failed: {status} {result}")

    tampered = json.loads(json.dumps(event))
    tampered["payload"]["n"] = 2
    status, result = http(
        "POST", f"{api}/api/v1/vaults/{args.vault}/events/verify", {"events": [tampered]}, token
    )
    check(status == 200 and result.get("valid") is False, f"tampered event was accepted: {status} {result}")

    status, presigned_get = http(
        "POST",
        f"{api}/api/v1/vaults/{args.vault}/presign",
        {"operation": "GET", "key": key},
        token,
    )
    check(status == 200, f"GET presign failed: {status} {presigned_get}")
    with urllib.request.urlopen(presigned_get["url"]) as response:
        fetched = response.read()
    check(fetched == body, "downloaded bytes differ from uploaded bytes")

    print(f"OK: {key}")
    print(f"OK: list/metadata/verify/GET all passed for vault {args.vault}")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exception:  # noqa: BLE001 - CLI entry point
        print(f"FAILED: {exception}", file=sys.stderr)
        sys.exit(1)
