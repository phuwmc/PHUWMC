"""Builds the Rank Editor: index.html (opened from the Studio) from src.html, with the Minecraft
font and the plugin's own ranks.yml built in. Run from studio/: python3 rank-editor/build.py [artifact-out.html]"""
import base64, json, pathlib, sys
here = pathlib.Path(__file__).resolve().parent
studio = here.parent
src = (here / "src.html").read_text()
font = base64.b64encode((studio / "assets/fonts/Minecraft.otf").read_bytes()).decode()
fontb = base64.b64encode((studio / "assets/fonts/Minecraft-Bold.otf").read_bytes()).decode()
default = (studio.parent / "src/main/resources/ranks.yml").read_text()
page = (src.replace("@@FONT@@", font).replace("@@FONTB@@", fontb)
        .replace("@@DEFAULT@@", json.dumps(default).replace("<", "\\u003c")))
full = ('<!doctype html>\n<html lang="en">\n<head>\n<meta charset="utf-8">\n'
        '<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">\n'
        '<link rel="icon" href="../assets/logo.png">\n</head>\n<body>\n' + page + '\n</body>\n</html>\n')
(here / "index.html").write_text(full)
if len(sys.argv) > 1:
    pathlib.Path(sys.argv[1]).write_text(page)
print("ok", len(full))
