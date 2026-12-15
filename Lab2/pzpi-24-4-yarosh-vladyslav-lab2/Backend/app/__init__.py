"""SmartNutrition backend application."""


def _load_env_file() -> None:
    """Load KEY=VALUE pairs from ../.env without extra dependencies; real env vars win."""
    import os
    from pathlib import Path
    path = Path(__file__).resolve().parent.parent / ".env"
    if not path.is_file():
        return
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.partition("=")
        value = value.strip().strip("\"'")
        if key.strip() and value:
            os.environ.setdefault(key.strip(), value)


_load_env_file()
