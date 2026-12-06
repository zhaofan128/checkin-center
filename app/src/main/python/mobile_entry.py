"""On-device entry point used by the Android app via Chaquopy."""

from __future__ import annotations

import json
import os
import re
import threading
import traceback
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path


class LocalSecrets:
    """Capture rotated secrets so the app can write them back to GitHub."""

    def __init__(self) -> None:
        self.values: dict[str, str] = {}
        self._lock = threading.Lock()

    def can_write(self) -> bool:
        return True

    def set_secret(self, name: str, value: str) -> str | None:
        with self._lock:
            self.values[name] = value
        return None

    def get_secret_updated_at(self, name: str) -> str | None:
        return None


def _run_one(platform: str, base: Path, run_id: str, local_secrets: LocalSecrets) -> tuple[str, list[dict], dict]:
    from src.config.registry import build_default_registry
    from src.config.settings import Settings
    from src.core.http import HttpClient
    from src.core.logging import EventLogger
    from src.core.refresh import RefreshCoordinator
    from src.core.runner import Runner
    from src.core.secrets import SecretResolver
    from src.core.state import AccountStateStore

    safe = re.sub(r"[^A-Za-z0-9_-]+", "_", platform)
    history_dir = base / "history" / ("p_" + safe)
    state_dir = base / "state"
    history_dir.mkdir(parents=True, exist_ok=True)
    state_dir.mkdir(parents=True, exist_ok=True)

    settings = Settings(
        repo=None,
        gh_token=None,
        history_dir=history_dir,
        state_dir=state_dir,
        timeout_s=22,
    )
    secrets = SecretResolver(dict(os.environ), github=local_secrets)
    state = AccountStateStore(state_dir)
    logger = EventLogger(history_dir, run_id=run_id)
    registry = build_default_registry()
    runner = Runner(
        registry=registry,
        secrets=secrets,
        state=state,
        logger=logger,
        refresher=RefreshCoordinator(state, secrets, local_secrets),
        http=HttpClient(timeout_s=22),
        settings=settings,
    )
    report = runner.run(profile="manual", platforms={platform})

    events: list[dict] = []
    events_path = history_dir / "events.jsonl"
    if events_path.exists():
        for line in events_path.read_text(encoding="utf-8").splitlines():
            try:
                event = json.loads(line)
            except ValueError:
                continue
            if event.get("run_id") == run_id:
                events.append(event)
    return platform, events, report.counts


def run(config_json: str) -> str:
    try:
        config = json.loads(config_json or "{}")
        base = Path(str(config.get("files_dir") or "."))
        history_dir = base / "history"
        state_dir = base / "state"
        history_dir.mkdir(parents=True, exist_ok=True)
        state_dir.mkdir(parents=True, exist_ok=True)

        env = {str(k): str(v) for k, v in (config.get("env") or {}).items()}
        os.environ.update(env)
        os.environ["CHECKIN_HISTORY_DIR"] = str(history_dir)
        os.environ["CHECKIN_STATE_DIR"] = str(state_dir)
        os.environ["CHECKIN_GITHUB_REPO"] = ""
        os.environ["GITHUB_REPOSITORY"] = ""
        os.environ["GH_PAT"] = ""
        os.environ["GH_TOKEN"] = ""
        os.environ["GITHUB_TOKEN"] = ""

        from src.core.logging import new_run_id
        from src.core.locks import FileLock

        # Android 上单进程运行，不需要跨进程文件锁；避免个别设备 fcntl 不可用
        FileLock.acquire = lambda self: None  # type: ignore[method-assign]
        FileLock.release = lambda self: None  # type: ignore[method-assign]

        platforms = [str(item) for item in (config.get("platforms") or []) if item]
        run_id = new_run_id()
        local_secrets = LocalSecrets()

        if not platforms:
            from src.config.registry import build_default_registry

            platforms = [spec.platform for spec in build_default_registry().all_specs()]

        counts = {"success": 0, "already_checked": 0, "failed": 0, "skipped": 0, "unknown": 0}
        events: list[dict] = []
        errors: list[str] = []
        workers = max(1, min(8, len(platforms)))
        with ThreadPoolExecutor(max_workers=workers, thread_name_prefix="checkin") as pool:
            futures = {
                pool.submit(_run_one, platform, base, run_id, local_secrets): platform
                for platform in platforms
            }
            for future in as_completed(futures):
                platform = futures[future]
                try:
                    _, platform_events, platform_counts = future.result()
                    events.extend(platform_events)
                    for key, value in platform_counts.items():
                        counts[key] = counts.get(key, 0) + int(value)
                except Exception as exc:  # noqa: BLE001
                    errors.append(f"{platform}: {type(exc).__name__}: {exc}")

        events.sort(key=lambda item: str(item.get("timestamp") or ""))
        if events:
            with (history_dir / "events.jsonl").open("a", encoding="utf-8") as handle:
                for event in events:
                    handle.write(json.dumps(event, ensure_ascii=False) + "\n")

        return json.dumps(
            {
                "ok": True,
                "exit_code": 1 if counts.get("failed", 0) else 0,
                "summary": {
                    "run_id": run_id,
                    "counts": counts,
                    "platforms": len(platforms),
                },
                "events": events,
                "rotated": dict(local_secrets.values),
                "errors": errors,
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
