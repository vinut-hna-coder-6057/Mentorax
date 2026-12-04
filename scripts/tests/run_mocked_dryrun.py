"""Run the real CLI against a disposable in-process read-only preflight stub."""

import argparse
import json
import subprocess
import sys
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path


class PreflightStub(BaseHTTPRequestHandler):
    calls = []

    def log_message(self, _format, *_args):
        pass

    def do_POST(self):
        type(self).calls.append((self.command, self.path))
        if self.path != "/__local-test/preflight":
            self.send_error(404)
            return
        length = int(self.headers.get("Content-Length", "0"))
        request = json.loads(self.rfile.read(length))
        accounts = request.get("datasetAccounts", [])
        emails = [item["email"] for item in accounts]
        response = {
            "profile": "local-test",
            "host": "127.0.0.1",
            "port": 3309,
            "schema": "mentorax_test",
            "tlsActive": True,
            "flywayEnabled": True,
            "flywayVersion": "27",
            "appliedMigrations": 20,
            "pendingMigrations": 0,
            "totalDatabaseUsers": 0,
            "totalDatasetAccounts": len(accounts),
            "existingMatchingAccounts": [],
            "notYetRegisteredEmails": emails,
            "unexpectedExistingUsers": [],
            "duplicateDatasetEmails": [],
            "identityMismatchEmails": [],
        }
        encoded = json.dumps(response).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(encoded)))
        self.end_headers()
        self.wfile.write(encoded)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--script", type=Path, required=True)
    parser.add_argument("--dataset", type=Path, required=True)
    args = parser.parse_args()

    repository_root = args.script.resolve().parents[1]
    token_directory = repository_root / "local_test_data"
    token_directory.mkdir(parents=True, exist_ok=True)
    (token_directory / "mentorax-preflight-token.txt").write_text("T" * 48, encoding="utf-8")

    PreflightStub.calls = []
    server = HTTPServer(("127.0.0.1", 18080), PreflightStub)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        result = subprocess.run(
            [sys.executable, str(args.script), "--dataset", str(args.dataset), "--dry-run"],
            check=False,
            capture_output=True,
            text=True,
            timeout=30,
        )
    finally:
        server.shutdown()
        server.server_close()
        thread.join(timeout=2)

    if result.returncode != 0:
        # Output is sanitized by the CLI; avoid displaying any source dataset values here.
        sys.stderr.write("CLI dry-run failed with exit code %d.\n" % result.returncode)
        return result.returncode
    if PreflightStub.calls != [("POST", "/__local-test/preflight")]:
        sys.stderr.write("CLI made an unexpected HTTP request.\n")
        return 1
    required = (
        "Records found: 50",
        "Records validated: 50",
        "Database isolation: VERIFIED",
        "Signup requests: 0",
        "Database modifications: 0",
    )
    if any(marker not in result.stdout for marker in required):
        sys.stderr.write("CLI dry-run output was missing expected verification markers.\n")
        return 1
    print("MOCKED_CLI_DRY_RUN_PASS dataset_records=50 preflight_requests=1 signup_requests=0 database_writes=0")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
