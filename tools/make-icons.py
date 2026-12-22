#!/usr/bin/env python3
"""从博客头像生成各密度启动图标（仓库里不存二进制图片，构建时生成）。

需要 Pillow：pip install pillow
"""
import io
import os
import urllib.request

from PIL import Image

AVATAR_URL = "https://blog.ruikekj.top/usr/uploads/2026/12/367362886.png"
SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}
RES_DIR = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res")


def main() -> None:
    req = urllib.request.Request(AVATAR_URL, headers={"User-Agent": "ruike-app-build"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        src = Image.open(io.BytesIO(resp.read())).convert("RGB")
    for folder, size in SIZES.items():
        out_dir = os.path.normpath(os.path.join(RES_DIR, folder))
        os.makedirs(out_dir, exist_ok=True)
        # WebP 体积约为 PNG 的七分之一，图标是 APK 体积大头
        src.resize((size, size), Image.LANCZOS).save(
            os.path.join(out_dir, "ic_launcher.webp"),
            "WEBP", quality=90, method=6)
        print(f"{folder}/ic_launcher.webp ({size}x{size})")


if __name__ == "__main__":
    main()
