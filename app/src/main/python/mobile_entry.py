"""On-device entry point used by the Android app via Chaquopy."""

from __future__ import annotations

import contextlib
import io
import json
import os
import traceback
from pathlib import Path


def run(config_json: str) -> str:
    try:
        config = json.loads(config_json or "{}")
        base = Path(str(config.get("files_dir") or "."))
        (base / "history").mkdir(parents=True, exist_ok=True)
        (base / "state").mkdir(parents=True, exist_ok=True)

        env = {str(k): str(v) for k, v in (config.get("env") or {}).items()}
        os.environ.update(env)
        os.environ["CHECKIN_HISTORY_DIR"] = str(base / "history")
        os.environ["CHECKIN_STATE_DIR"] = str(base / "state")
        os.environ["CHECKIN_GITHUB_REPO"] = ""
        os.environ["GITHUB_REPOSITORY"] = ""
        os.environ["GH_PAT"] = ""
        os.environ["GH_TOKEN"] = ""
        os.environ["GITHUB_TOKEN"] = ""

        from src.main import main

        platforms = [str(item) for item in (config.get("platforms") or []) if item]
        argv = ["--profile", "manual"]
        for platform in platforms:
            argv.extend(["--platform", platform])

        buffer = io.StringIO()
        with contextlib.redirect_stdout(buffer):
            code = main(argv)
        stdout = buffer.getvalue().strip()

        summary: dict = {}
        for line in stdout.splitlines():
            try:
                summary = json.loads(line)
            except ValueError:
                continue

        run_id = str(summary.get("run_id") or "")
        events = []
        events_path = base / "history" / "events.jsonl"
        if events_path.exists() and run_id:
            for line in events_path.read_text(encoding="utf-8").splitlines():
                try:
                    event = json.loads(line)
                except ValueError:
                    continue
                if event.get("run_id") == run_id:
                    events.append(event)

        return json.dumps(
            {
                "ok": True,
                "exit_code": code,
                "summary": summary,
                "events": events,
                "stdout": stdout[-1500:],
            },
            ensure_ascii=False,
        )
    except Exception as exc:  # noqa: BLE001
        return json.dumps(
            {
                "ok": False,
                "error": type(exc).__name__ + ": " + str(exc),
                "trace": traceback.format_exc()[-1800:],
            },
            ensure_ascii=False,
        )
