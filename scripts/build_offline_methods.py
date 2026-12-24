"""Package the tested public demo unchanged, even without Java or a network."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[1]


def build():
    page = (ROOT / "frontend/public/judge.html").read_bytes()
    if any(marker in page for marker in (b"127.0.0.1", b"localhost", b"__WORKBENCH_JS__")):
        raise ValueError("Standalone review cannot depend on a local server")
    out = ROOT / "submission/使用说明"
    out.mkdir(parents=True, exist_ok=True)
    for name in ("研迹-独立交互体验.html", "研迹-离线交互体验.html"):
        (out / name).write_bytes(page)
    with ZipFile(out / "研迹-独立交互体验.zip", "w", ZIP_DEFLATED) as bundle:
        bundle.writestr("index.html", page)


if __name__ == "__main__":
    build()
