import json,urllib.request,os,sys
g=lambda u:urllib.request.urlopen(u).read()
v=next(x for x in json.loads(g("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))["versions"] if x["id"]=="26.3")
m=json.loads(g(v["url"]));os.makedirs("lib",exist_ok=True);open("lib/c.jar","wb").write(g(m["downloads"]["client"]["url"]))
for i,l in enumerate(m["libraries"]):
    a=l.get("downloads",{}).get("artifact")
    if a and "natives" not in a["path"]: open(f"lib/{i}.jar","wb").write(g(a["url"]))
