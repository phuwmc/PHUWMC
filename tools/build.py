"""Builds the standalone resource-pack-generator.html from src/generator.html."""
import pathlib
here = pathlib.Path(__file__).parent
body = (here / "src" / "generator.html").read_text(encoding="utf-8")
head = ('<!doctype html><html lang="en"><head><meta charset="utf-8">'
        '<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">'
        '</head><body>\n')
(here / "resource-pack-generator.html").write_text(head + body + "\n</body></html>\n", encoding="utf-8")
print("built resource-pack-generator.html")
